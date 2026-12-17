package org.misqzy.flectoneplaceholdercontrol.bukkit;

import lombok.RequiredArgsConstructor;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Biome;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.misqzy.flectoneplaceholdercontrol.common.platform.PlatformPlayer;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Locale;
import java.util.UUID;

@RequiredArgsConstructor
public final class BukkitPlayerAdapter implements PlatformPlayer {

    private static final Attribute MAX_HEALTH_ATTRIBUTE = resolveMaxHealthAttribute();
    private static final Method BIOME_GET_KEY = resolveBiomeKeyMethod();

    private final Player player;

    public Player bukkit() {
        return player;
    }

    @Override public UUID uuid() { return player.getUniqueId(); }
    @Override public String name() { return player.getName(); }
    @SuppressWarnings("deprecation")
    @Override
    public String displayName() {
        String display = player.getDisplayName();
        return display != null && !display.isEmpty() ? display : player.getName();
    }
    @Override public String locale() { return player.getLocale(); }
    @Override public boolean isOnline() { return player.isOnline(); }
    @Override public boolean hasPermission(String permission) { return player.hasPermission(permission); }
    @Override public String worldName() { return player.getWorld() != null ? player.getWorld().getName() : ""; }
    @Override public String gameMode() { return player.getGameMode() != null ? player.getGameMode().name() : ""; }
    @Override public double health() { return player.getHealth(); }

    @Override
    public double maxHealth() {
        if (MAX_HEALTH_ATTRIBUTE == null) return 20.0;
        try {
            AttributeInstance attr = player.getAttribute(MAX_HEALTH_ATTRIBUTE);
            return attr != null ? attr.getValue() : 20.0;
        } catch (RuntimeException | LinkageError e) {
            return 20.0;
        }
    }

    @Override public int foodLevel() { return player.getFoodLevel(); }
    @Override public int xpLevel() { return player.getLevel(); }
    @Override public int ping() { return player.getPing(); }
    @Override public int blockX() { return player.getLocation().getBlockX(); }
    @Override public int blockY() { return player.getLocation().getBlockY(); }
    @Override public int blockZ() { return player.getLocation().getBlockZ(); }
    @Override public double x() { return player.getLocation().getX(); }
    @Override public double y() { return player.getLocation().getY(); }
    @Override public double z() { return player.getLocation().getZ(); }
    @Override public float yaw() { return player.getLocation().getYaw(); }

    @Override
    public String biome() {
        // Never touch world/chunk blocks off the primary server thread (prevents Paper AsyncCatcher & Folia violations).
        if (!Bukkit.isPrimaryThread()) return "";
        try {
            Biome biome = player.getLocation().getBlock().getBiome();
            if (biome == null) return "";
            if (BIOME_GET_KEY != null) {
                Object key = BIOME_GET_KEY.invoke(biome);
                if (key instanceof NamespacedKey nk) return nk.getKey();
            }
            return biome.toString().toLowerCase(Locale.ROOT);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return "";
        }
    }

    @Override
    public String itemInHand() {
        ItemStack item = player.getInventory().getItemInMainHand();
        return item != null ? item.getType().name() : "AIR";
    }

    private static Attribute resolveMaxHealthAttribute() {
        try {
            Attribute byKey = Registry.ATTRIBUTE.get(NamespacedKey.minecraft("max_health"));
            if (byKey != null) return byKey;
            Attribute legacyKey = Registry.ATTRIBUTE.get(NamespacedKey.minecraft("generic.max_health"));
            if (legacyKey != null) return legacyKey;
        } catch (RuntimeException | LinkageError ignored) {
            // Fall back to static field lookup
        }
        for (String fieldName : new String[]{"MAX_HEALTH", "GENERIC_MAX_HEALTH"}) {
            try {
                Field f = Attribute.class.getField(fieldName);
                Object v = f.get(null);
                if (v instanceof Attribute a) return a;
            } catch (ReflectiveOperationException | LinkageError ignored) {
                // Try next
            }
        }
        return null;
    }

    private static Method resolveBiomeKeyMethod() {
        for (String methodName : new String[]{"getKeyOrNull", "getKey", "getKeyOrThrow"}) {
            try {
                return Biome.class.getMethod(methodName);
            } catch (NoSuchMethodException | LinkageError ignored) {
                // Try next
            }
        }
        return null;
    }
}
