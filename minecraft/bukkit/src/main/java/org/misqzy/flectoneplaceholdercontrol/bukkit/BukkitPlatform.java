package org.misqzy.flectoneplaceholdercontrol.bukkit;

import lombok.RequiredArgsConstructor;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.plugin.java.JavaPlugin;
import org.misqzy.flectoneplaceholdercontrol.common.platform.Platform;
import org.misqzy.flectoneplaceholdercontrol.common.platform.Scheduler;

import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;

@RequiredArgsConstructor
public final class BukkitPlatform implements Platform {

    private static final Method PAPER_GET_TPS = resolveMethod("getTPS");
    private static final Method PAPER_GET_MSPT = resolveMethod("getAverageTickTime");

    private final JavaPlugin plugin;
    private final Scheduler scheduler;
    private final AtomicBoolean tpsUnsupported = new AtomicBoolean(false);
    private final AtomicBoolean msptUnsupported = new AtomicBoolean(false);

    @Override
    public String name() {
        return "Bukkit";
    }

    @Override
    public File dataFolder() {
        return plugin.getDataFolder();
    }

    @Override
    public Logger logger() {
        return plugin.getLogger();
    }

    @Override
    public Scheduler scheduler() {
        return scheduler;
    }

    @Override
    public boolean isPluginEnabled(String pluginName) {
        try {
            return Bukkit.getPluginManager().isPluginEnabled(pluginName);
        } catch (RuntimeException e) {
            return false;
        }
    }

    @Override
    public int onlinePlayers() {
        return Bukkit.getOnlinePlayers().size();
    }

    @Override
    public int maxPlayers() {
        return Bukkit.getMaxPlayers();
    }

    @Override
    public double tps() {
        return readTpsAt(0);
    }

    @Override
    public double tps5m() {
        return readTpsAt(1);
    }

    @Override
    public double tps15m() {
        return readTpsAt(2);
    }

    @Override
    public double mspt() {
        if (PAPER_GET_MSPT != null && !msptUnsupported.get()) {
            try {
                Object val = PAPER_GET_MSPT.invoke(Bukkit.getServer());
                if (val instanceof Number n) {
                    return n.doubleValue();
                }
            } catch (InvocationTargetException e) {
                if (e.getCause() instanceof UnsupportedOperationException) {
                    msptUnsupported.set(true);
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // Fall back to -1.0
            }
        }
        return -1.0;
    }

    @Override
    public int worldOnlinePlayers(String worldName) {
        if (worldName == null || worldName.isBlank()) return -1;
        try {
            World world = Bukkit.getWorld(worldName);
            return world != null ? world.getPlayers().size() : -1;
        } catch (RuntimeException e) {
            return -1;
        }
    }

    private double readTpsAt(int index) {
        if (PAPER_GET_TPS != null && !tpsUnsupported.get()) {
            try {
                double[] tps = (double[]) PAPER_GET_TPS.invoke(Bukkit.getServer());
                if (tps != null && tps.length > index) {
                    return tps[index];
                }
            } catch (InvocationTargetException e) {
                if (e.getCause() instanceof UnsupportedOperationException) {
                    // Folia does not support global Server#getTPS(); avoid repeated reflection exceptions.
                    tpsUnsupported.set(true);
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // Fall back to 20.0
            }
        }
        return 20.0;
    }

    private static Method resolveMethod(String name) {
        try {
            return Server.class.getMethod(name);
        } catch (NoSuchMethodException e) {
            return null;
        }
    }
}
