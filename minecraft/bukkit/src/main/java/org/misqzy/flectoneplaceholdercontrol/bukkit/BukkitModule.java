package org.misqzy.flectoneplaceholdercontrol.bukkit;

import com.google.inject.AbstractModule;
import com.google.inject.multibindings.Multibinder;
import lombok.RequiredArgsConstructor;
import org.misqzy.flectoneplaceholdercontrol.bukkit.integration.BukkitNestedPlaceholderParser;
import org.misqzy.flectoneplaceholdercontrol.bukkit.integration.external.LuckPermsIntegration;
import org.misqzy.flectoneplaceholdercontrol.bukkit.integration.external.MiniPlaceholdersIntegration;
import org.misqzy.flectoneplaceholdercontrol.bukkit.integration.external.VaultIntegration;
import org.misqzy.flectoneplaceholdercontrol.common.integration.ExternalIntegration;
import org.misqzy.flectoneplaceholdercontrol.common.integration.FlectonePulseBridge;
import org.misqzy.flectoneplaceholdercontrol.common.integration.LuckPermsBridge;
import org.misqzy.flectoneplaceholdercontrol.common.integration.MiniPlaceholdersBridge;
import org.misqzy.flectoneplaceholdercontrol.common.integration.VaultBridge;
import org.misqzy.flectoneplaceholdercontrol.common.module.NestedPlaceholderParser;
import org.misqzy.flectoneplaceholdercontrol.common.platform.PlayerLookup;
import org.misqzy.flectoneplaceholdercontrol.common.platform.Scheduler;

/**
 * Bukkit-specific Guice bindings supplied to {@code FlectonePlaceholderCore.bootstrap}.
 */
@RequiredArgsConstructor
public final class BukkitModule extends AbstractModule {

    private final Scheduler scheduler;
    private final PlayerLookup playerLookup;
    private final FlectonePulseBridge flectonePulseBridge;

    @Override
    protected void configure() {
        bind(Scheduler.class).toInstance(scheduler);
        bind(PlayerLookup.class).toInstance(playerLookup);
        bind(FlectonePulseBridge.class).toInstance(flectonePulseBridge);
        bind(NestedPlaceholderParser.class).to(BukkitNestedPlaceholderParser.class);

        // Bind concrete @Singleton integrations both as bridges and into ExternalIntegration Multibinder.
        bind(LuckPermsBridge.class).to(LuckPermsIntegration.class);
        bind(VaultBridge.class).to(VaultIntegration.class);
        bind(MiniPlaceholdersBridge.class).to(MiniPlaceholdersIntegration.class);

        Multibinder<ExternalIntegration> external = Multibinder.newSetBinder(binder(), ExternalIntegration.class);
        external.addBinding().to(LuckPermsIntegration.class);
        external.addBinding().to(VaultIntegration.class);
        external.addBinding().to(MiniPlaceholdersIntegration.class);
    }
}
