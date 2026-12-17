package org.misqzy.flectoneplaceholdercontrol.common.di;

import com.google.inject.AbstractModule;
import com.google.inject.Provides;
import com.google.inject.multibindings.Multibinder;
import lombok.RequiredArgsConstructor;
import org.misqzy.flectoneplaceholdercontrol.common.config.CommandsConfig;
import org.misqzy.flectoneplaceholdercontrol.common.config.CoreConfig;
import org.misqzy.flectoneplaceholdercontrol.common.config.IntegrationsConfig;
import org.misqzy.flectoneplaceholdercontrol.common.config.PlaceholdersConfig;
import org.misqzy.flectoneplaceholdercontrol.common.integration.ExternalIntegration;
import org.misqzy.flectoneplaceholdercontrol.common.integration.IntegrationRegistry;
import org.misqzy.flectoneplaceholdercontrol.common.lang.Messages;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModuleController;
import org.misqzy.flectoneplaceholdercontrol.common.module.VariableStore;
import org.misqzy.flectoneplaceholdercontrol.common.module.impl.AnimationRandomPlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.module.impl.ColoredStatsPlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.module.impl.ConditionalPlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.module.impl.FlectonePulsePlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.module.impl.FormatPlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.module.impl.FpModerationPlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.module.impl.FpPlaytimePlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.module.impl.FpSocialPlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.module.impl.FpStatusPlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.module.impl.LookupPlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.module.impl.LuckPermsPlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.module.impl.MathPlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.module.impl.MiniPlaceholdersPlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.module.impl.PipelinePlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.module.impl.PlayerPlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.module.impl.PlayerStatsPlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.module.impl.ProgressBarPlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.module.impl.ProxyAliasPlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.module.impl.ServerPlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.module.impl.StaticPlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.module.impl.TimeCountdownPlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.module.impl.VariablesPlaceholderModule;
import org.misqzy.flectoneplaceholdercontrol.common.module.impl.VaultPlaceholderModule;

import java.util.function.Supplier;

/**
 * Shared Guice bindings for platform-agnostic services, placeholder modules,
 * and integration registries.
 */
@RequiredArgsConstructor
public final class CoreModule extends AbstractModule {

    private final Supplier<CoreConfig> configSupplier;
    private final Supplier<PlaceholdersConfig> placeholdersConfigSupplier;
    private final Supplier<IntegrationsConfig> integrationsConfigSupplier;
    private final Supplier<CommandsConfig> commandsConfigSupplier;
    private final Supplier<Messages> messagesSupplier;

    @Override
    protected void configure() {
        Multibinder.newSetBinder(binder(), ExternalIntegration.class);

        Multibinder<PlaceholderModule> placeholderModules = Multibinder.newSetBinder(binder(), PlaceholderModule.class);
        // Core & utility modules
        placeholderModules.addBinding().to(StaticPlaceholderModule.class);
        placeholderModules.addBinding().to(ConditionalPlaceholderModule.class);
        placeholderModules.addBinding().to(ProxyAliasPlaceholderModule.class);
        placeholderModules.addBinding().to(PipelinePlaceholderModule.class);
        placeholderModules.addBinding().to(LookupPlaceholderModule.class);
        placeholderModules.addBinding().to(VariablesPlaceholderModule.class);
        placeholderModules.addBinding().to(FormatPlaceholderModule.class);
        placeholderModules.addBinding().to(ProgressBarPlaceholderModule.class);
        placeholderModules.addBinding().to(MathPlaceholderModule.class);
        placeholderModules.addBinding().to(TimeCountdownPlaceholderModule.class);
        placeholderModules.addBinding().to(ColoredStatsPlaceholderModule.class);
        placeholderModules.addBinding().to(PlayerPlaceholderModule.class);
        placeholderModules.addBinding().to(PlayerStatsPlaceholderModule.class);
        placeholderModules.addBinding().to(ServerPlaceholderModule.class);
        placeholderModules.addBinding().to(AnimationRandomPlaceholderModule.class);
        // FlectonePulse modules
        placeholderModules.addBinding().to(FlectonePulsePlaceholderModule.class);
        placeholderModules.addBinding().to(FpModerationPlaceholderModule.class);
        placeholderModules.addBinding().to(FpSocialPlaceholderModule.class);
        placeholderModules.addBinding().to(FpPlaytimePlaceholderModule.class);
        placeholderModules.addBinding().to(FpStatusPlaceholderModule.class);
        // Optional third-party integration modules
        placeholderModules.addBinding().to(LuckPermsPlaceholderModule.class);
        placeholderModules.addBinding().to(VaultPlaceholderModule.class);
        placeholderModules.addBinding().to(MiniPlaceholdersPlaceholderModule.class);

        bind(VariableStore.class);
        bind(IntegrationRegistry.class);
        bind(PlaceholderModuleController.class);
    }

    @Provides CoreConfig provideCoreConfig() { return configSupplier.get(); }
    @Provides PlaceholdersConfig providePlaceholdersConfig() { return placeholdersConfigSupplier.get(); }
    @Provides IntegrationsConfig provideIntegrationsConfig() { return integrationsConfigSupplier.get(); }
    @Provides CommandsConfig provideCommandsConfig() { return commandsConfigSupplier.get(); }
    @Provides Messages provideMessages() { return messagesSupplier.get(); }
}
