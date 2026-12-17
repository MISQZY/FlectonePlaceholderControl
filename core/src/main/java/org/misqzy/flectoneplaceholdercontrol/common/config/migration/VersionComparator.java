package org.misqzy.flectoneplaceholdercontrol.common.config.migration;

/**
 * Compares dotted-numeric semver strings segment-by-segment numerically
 * ({@code "0.1.10" > "0.1.2"}), handling optional leading {@code v} prefixes,
 * build metadata ({@code +...}), and pre-release suffixes ({@code 0.2.0 > 0.2.0-rc1}).
 */
public final class VersionComparator {

    private VersionComparator() {}

    public static int compare(String a, String b) {
        ParsedVersion va = parse(a);
        ParsedVersion vb = parse(b);

        int length = Math.max(va.core.length, vb.core.length);
        for (int i = 0; i < length; i++) {
            long segmentA = i < va.core.length ? va.core[i] : 0L;
            long segmentB = i < vb.core.length ? vb.core[i] : 0L;
            int cmp = Long.compare(segmentA, segmentB);
            if (cmp != 0) return cmp;
        }

        if (va.preRelease == null && vb.preRelease == null) return 0;
        if (va.preRelease == null) return 1;
        if (vb.preRelease == null) return -1;
        return comparePreRelease(va.preRelease, vb.preRelease);
    }

    /** Returns {@code true} if {@code raw} is a valid semver string (e.g. {@code 1.2.3}, {@code v1.2.3-rc1+build}). */
    public static boolean isVersionLike(String raw) {
        if (raw == null) return false;
        String trimmed = stripLeadingV(raw.trim());
        if (trimmed.isEmpty()) return false;

        int plus = trimmed.indexOf('+');
        if (plus >= 0) {
            String meta = trimmed.substring(plus + 1);
            if (meta.isEmpty() || !isValidMetaOrPreRelease(meta)) return false;
            trimmed = trimmed.substring(0, plus);
        }

        int dash = trimmed.indexOf('-');
        if (dash >= 0) {
            String pre = trimmed.substring(dash + 1);
            if (pre.isEmpty() || !isValidMetaOrPreRelease(pre)) return false;
            trimmed = trimmed.substring(0, dash);
        }

        if (trimmed.isEmpty()) return false;
        String[] parts = trimmed.split("\\.", -1);
        for (String part : parts) {
            if (part.isEmpty()) return false;
            for (int i = 0; i < part.length(); i++) {
                char c = part.charAt(i);
                if (c < '0' || c > '9') return false;
            }
        }
        return true;
    }

    private record ParsedVersion(long[] core, String preRelease) {}

    private static ParsedVersion parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return new ParsedVersion(new long[]{0L}, null);
        }
        String trimmed = stripLeadingV(raw.trim());
        int plus = trimmed.indexOf('+');
        if (plus >= 0) trimmed = trimmed.substring(0, plus);

        String preRelease = null;
        int dash = trimmed.indexOf('-');
        if (dash >= 0) {
            preRelease = trimmed.substring(dash + 1).trim();
            if (preRelease.isEmpty()) preRelease = "";
            trimmed = trimmed.substring(0, dash);
        }

        String[] parts = trimmed.split("\\.", -1);
        long[] nums = new long[parts.length];
        for (int i = 0; i < parts.length; i++) {
            nums[i] = parseSegment(parts[i]);
        }
        return new ParsedVersion(nums, preRelease);
    }

    private static int comparePreRelease(String a, String b) {
        String[] partsA = a.split("\\.", -1);
        String[] partsB = b.split("\\.", -1);
        int len = Math.max(partsA.length, partsB.length);
        for (int i = 0; i < len; i++) {
            if (i >= partsA.length) return -1;
            if (i >= partsB.length) return 1;
            int cmp = compareIdentifier(partsA[i], partsB[i]);
            if (cmp != 0) return cmp;
        }
        return 0;
    }

    private static int compareIdentifier(String a, String b) {
        boolean numA = isAllDigits(a);
        boolean numB = isAllDigits(b);
        if (numA && numB) {
            return compareUnsignedDecimal(a, b);
        }
        if (numA) return -1;
        if (numB) return 1;

        // Natural alphanumeric comparison so "rc2" < "rc10".
        int ia = 0, ib = 0;
        while (ia < a.length() && ib < b.length()) {
            boolean da = isDigit(a.charAt(ia));
            boolean db = isDigit(b.charAt(ib));
            if (da && db) {
                int endA = ia;
                while (endA < a.length() && isDigit(a.charAt(endA))) endA++;
                int endB = ib;
                while (endB < b.length() && isDigit(b.charAt(endB))) endB++;
                int cmp = compareUnsignedDecimal(a.substring(ia, endA), b.substring(ib, endB));
                if (cmp != 0) return cmp;
                ia = endA;
                ib = endB;
            } else {
                char ca = Character.toLowerCase(a.charAt(ia));
                char cb = Character.toLowerCase(b.charAt(ib));
                if (ca != cb) return Character.compare(ca, cb);
                ia++;
                ib++;
            }
        }
        return Integer.compare(a.length() - ia, b.length() - ib);
    }

    private static int compareUnsignedDecimal(String a, String b) {
        String na = stripLeadingZeros(a);
        String nb = stripLeadingZeros(b);
        if (na.length() != nb.length()) {
            return Integer.compare(na.length(), nb.length());
        }
        return na.compareTo(nb);
    }

    private static String stripLeadingZeros(String s) {
        int i = 0;
        while (i < s.length() - 1 && s.charAt(i) == '0') i++;
        return s.substring(i);
    }

    private static boolean isAllDigits(String s) {
        if (s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) {
            if (!isDigit(s.charAt(i))) return false;
        }
        return true;
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static boolean isValidMetaOrPreRelease(String s) {
        String[] parts = s.split("\\.", -1);
        for (String part : parts) {
            if (part.isEmpty()) return false;
            for (int i = 0; i < part.length(); i++) {
                char c = part.charAt(i);
                boolean ok = (c >= '0' && c <= '9')
                        || (c >= 'a' && c <= 'z')
                        || (c >= 'A' && c <= 'Z')
                        || c == '-';
                if (!ok) return false;
            }
        }
        return true;
    }

    private static String stripLeadingV(String s) {
        if (s.length() > 1 && (s.charAt(0) == 'v' || s.charAt(0) == 'V') && Character.isDigit(s.charAt(1))) {
            return s.substring(1);
        }
        return s;
    }

    private static long parseSegment(String segment) {
        String trimmed = segment.trim();
        if (trimmed.isEmpty()) return 0L;
        try {
            return Long.parseLong(trimmed);
        } catch (NumberFormatException e) {
            return 0L;
        }
    }
}
