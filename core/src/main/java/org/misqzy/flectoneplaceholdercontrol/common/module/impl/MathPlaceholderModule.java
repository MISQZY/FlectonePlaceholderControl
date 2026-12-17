package org.misqzy.flectoneplaceholdercontrol.common.module.impl;

import com.google.inject.Inject;
import com.google.inject.Provider;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import org.misqzy.flectoneplaceholdercontrol.common.config.ConfigView;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderInputUtil;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModuleController;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.Set;

/**
 * Pure-Java safe arithmetic expression evaluator:
 * <ul>
 *   <li>{@code %fpc_math_<expression>%} (uses default precision)</li>
 *   <li>{@code %fpc_math_<decimals>_<expression>%} (explicit precision {@code 0..8}, e.g. {@code math_0_...})</li>
 * </ul>
 * Supports {@code + - * / % ^}, parentheses, scientific notation ({@code 1.5e6}),
 * unary negation, functions ({@code round}, {@code floor}, {@code ceil}, {@code abs},
 * {@code sqrt}, {@code min}, {@code max}, {@code pow}, {@code mod}), and nested
 * {@code {...}} bracket PAPI placeholders.
 */
@Singleton
@RequiredArgsConstructor(onConstructor_ = @Inject)
public final class MathPlaceholderModule implements PlaceholderModule {

    private static final String PREFIX = "math_";
    private static final int MAX_EXPR_LENGTH = 512;
    private static final int MAX_RECURSION_DEPTH = 64;

    private record Config(int defaultPrecision, boolean trimTrailingZeros, String invalidOutput) {}

    private final Provider<PlaceholderModuleController> controllerProvider;

    private volatile Config config = new Config(2, true, "0");

    @Override public String id() { return "math"; }
    @Override public String descriptionKey() { return "module.description.math"; }
    @Override public Set<String> keyPrefixes() { return Set.of(PREFIX); }
    @Override public Set<String> documentedPlaceholders() { return Set.of("math_<expression>", "math_<decimals>_<expression>"); }

    @Override
    public void configure(ConfigView cfg) {
        this.config = new Config(
                Math.max(0, Math.min(8, cfg.getInt("default-precision", 2))),
                cfg.getBoolean("trim-trailing-zeros", true),
                cfg.getString("invalid-output", "0")
        );
    }

    @Override
    public String resolve(String key, PlaceholderContext context) {
        if (!key.startsWith(PREFIX)) return null;
        Config cfg = this.config;
        String source = (context.rawParams() != null && context.rawParams().equalsIgnoreCase(key)) ? context.rawParams() : key;
        String raw = source.substring(PREFIX.length());
        if (raw.isBlank()) return null;

        int precision = cfg.defaultPrecision();
        String expr = raw;

        int sep = raw.indexOf('_');
        if (sep == 1 && raw.charAt(0) >= '0' && raw.charAt(0) <= '8' && raw.length() > 2) {
            precision = raw.charAt(0) - '0';
            expr = raw.substring(2);
        }

        String expanded = PlaceholderInputUtil.resolveNestedInput(controllerProvider.get(), context, expr);
        if (expanded == null || expanded.length() > MAX_EXPR_LENGTH) return cfg.invalidOutput();
        try {
            double result = new Parser(expanded).parse();
            if (!Double.isFinite(result)) return cfg.invalidOutput();
            BigDecimal bd = BigDecimal.valueOf(result).setScale(precision, RoundingMode.HALF_UP);
            if (bd.compareTo(BigDecimal.ZERO) == 0) {
                bd = BigDecimal.ZERO.setScale(cfg.trimTrailingZeros() ? 0 : precision, RoundingMode.HALF_UP);
            } else if (cfg.trimTrailingZeros()) {
                bd = bd.stripTrailingZeros();
            }
            return bd.toPlainString();
        } catch (RuntimeException e) {
            return cfg.invalidOutput();
        }
    }

    /** Small recursive-descent math parser with bounded depth and zero script-engine overhead. */
    private static final class Parser {
        private final String input;
        private int pos = -1;
        private int ch;
        private int depth;

        private int argContextDepth;

        Parser(String input) {
            this.input = input;
            nextChar();
        }

        double parse() {
            double x = parseExpression();
            skipWhitespace();
            if (pos < input.length()) throw new IllegalArgumentException("Unexpected char: " + (char) ch);
            return x;
        }

        private void nextChar() {
            ch = (++pos < input.length()) ? input.charAt(pos) : -1;
        }

        private void skipWhitespace() {
            while (ch >= 0 && Character.isWhitespace(ch)) nextChar();
        }

        private boolean eat(int charToEat) {
            skipWhitespace();
            if (ch == charToEat) {
                nextChar();
                return true;
            }
            return false;
        }

        private double parseExpression() {
            if (++depth > MAX_RECURSION_DEPTH) throw new IllegalArgumentException("Expression too deeply nested");
            try {
                double x = parseTerm();
                while (true) {
                    if (eat('+')) x += parseTerm();
                    else if (eat('-')) x -= parseTerm();
                    else return x;
                }
            } finally {
                depth--;
            }
        }

        private double parseTerm() {
            double x = parseFactor();
            while (true) {
                if (eat('*')) x *= parseFactor();
                else if (eat('/')) {
                    double d = parseFactor();
                    if (d == 0.0) throw new ArithmeticException("Division by zero");
                    x /= d;
                } else if (eat('%')) {
                    double d = parseFactor();
                    if (d == 0.0) throw new ArithmeticException("Modulo by zero");
                    x %= d;
                } else return x;
            }
        }

        private double parseFactor() {
            if (++depth > MAX_RECURSION_DEPTH) throw new IllegalArgumentException("Expression too deeply nested");
            try {
                if (eat('+')) return parseFactor();
                if (eat('-')) return -parseFactor();

                skipWhitespace();
                double x;
                int startPos = pos;
                if (eat('(')) {
                    x = parseExpression();
                    if (!eat(')')) throw new IllegalArgumentException("Missing ')'");
                } else if ((ch >= '0' && ch <= '9') || ch == '.') {
                    StringBuilder numBuf = new StringBuilder(16);
                    while ((ch >= '0' && ch <= '9') || ch == '.'
                            || (ch == ',' && argContextDepth == 0 && isThousandsComma(pos))) {
                        if (ch != ',') numBuf.append((char) ch);
                        nextChar();
                    }
                    // Support scientific notation (e.g. 1.5E7, 1.0e-4) from external numeric placeholders.
                    if (ch == 'e' || ch == 'E') {
                        int expStart = pos;
                        int bufLen = numBuf.length();
                        numBuf.append((char) ch);
                        nextChar();
                        if (ch == '+' || ch == '-') {
                            numBuf.append((char) ch);
                            nextChar();
                        }
                        int digitStart = pos;
                        while (ch >= '0' && ch <= '9') {
                            numBuf.append((char) ch);
                            nextChar();
                        }
                        if (pos == digitStart) {
                            // Roll back if 'e'/'E' was not followed by exponent digits
                            pos = expStart;
                            ch = input.charAt(pos);
                            numBuf.setLength(bufLen);
                        }
                    }
                    x = Double.parseDouble(numBuf.toString());
                } else if ((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')) {
                    while ((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')) nextChar();
                    String fn = input.substring(startPos, pos).toLowerCase(Locale.ROOT);
                    if (!eat('(')) throw new IllegalArgumentException("Expected '(' after " + fn);
                    argContextDepth++;
                    double arg1;
                    try {
                        arg1 = parseExpression();
                    } finally {
                        argContextDepth--;
                    }
                    if (eat(',')) {
                        double arg2 = parseExpression();
                        if (!eat(')')) throw new IllegalArgumentException("Missing ')'");
                        x = switch (fn) {
                            case "min" -> Math.min(arg1, arg2);
                            case "max" -> Math.max(arg1, arg2);
                            case "pow" -> Math.pow(arg1, arg2);
                            case "mod" -> {
                                if (arg2 == 0.0) throw new ArithmeticException("Modulo by zero");
                                yield arg1 % arg2;
                            }
                            default -> throw new IllegalArgumentException("Unknown function: " + fn);
                        };
                    } else {
                        if (!eat(')')) throw new IllegalArgumentException("Missing ')'");
                        x = switch (fn) {
                            case "round" -> Double.isFinite(arg1) ? (double) Math.round(arg1) : Double.NaN;
                            case "floor" -> Math.floor(arg1);
                            case "ceil" -> Math.ceil(arg1);
                            case "abs" -> Math.abs(arg1);
                            case "sqrt" -> Math.sqrt(arg1);
                            default -> throw new IllegalArgumentException("Unknown function: " + fn);
                        };
                    }
                } else {
                    throw new IllegalArgumentException("Unexpected char: " + (char) ch);
                }

                if (eat('^')) x = Math.pow(x, parseFactor());
                return x;
            } finally {
                depth--;
            }
        }

        private boolean isThousandsComma(int commaPos) {
            if (commaPos + 3 >= input.length()) return false;
            return isDigit(input.charAt(commaPos + 1))
                    && isDigit(input.charAt(commaPos + 2))
                    && isDigit(input.charAt(commaPos + 3))
                    && (commaPos + 4 >= input.length() || !isDigit(input.charAt(commaPos + 4)));
        }

        private static boolean isDigit(char c) {
            return c >= '0' && c <= '9';
        }
    }
}
