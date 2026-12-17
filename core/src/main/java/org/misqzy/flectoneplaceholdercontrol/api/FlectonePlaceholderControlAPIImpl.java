package org.misqzy.flectoneplaceholdercontrol.api;

import lombok.RequiredArgsConstructor;
import org.misqzy.flectoneplaceholdercontrol.api.extension.ExtensionInfo;
import org.misqzy.flectoneplaceholdercontrol.common.di.FlectonePlaceholderCore;
import org.misqzy.flectoneplaceholdercontrol.common.integration.IntegrationStatus;
import org.misqzy.flectoneplaceholdercontrol.common.module.ModuleMetrics;
import org.misqzy.flectoneplaceholdercontrol.common.module.ModuleStatus;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderContext;
import org.misqzy.flectoneplaceholdercontrol.common.module.PlaceholderModule;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Default {@link FlectonePlaceholderControlAPI} implementation backed by {@link FlectonePlaceholderCore}. */
@RequiredArgsConstructor
public final class FlectonePlaceholderControlAPIImpl implements FlectonePlaceholderControlAPI {

    private final FlectonePlaceholderCore core;

    @Override
    public boolean registerModule(PlaceholderModule module) {
        return core.moduleController().registerModule(module);
    }

    @Override
    public boolean unregisterModule(String moduleId) {
        return core.moduleController().unregisterExternalModule(moduleId);
    }

    @Override
    public boolean isModuleEnabled(String moduleId) {
        return core.moduleController().isModuleEnabled(moduleId);
    }

    @Override
    public ModuleStatus moduleStatus(String moduleId) {
        return core.moduleController().statusOf(moduleId);
    }

    @Override
    public Map<String, ModuleStatus> moduleStatuses() {
        return core.moduleController().statuses();
    }

    @Override
    public boolean isIntegrationActive(String integrationId) {
        return core.integrationRegistry().isActive(integrationId, core.integrations());
    }

    @Override
    public IntegrationStatus integrationStatus(String integrationId) {
        return core.integrationRegistry().statusOf(integrationId);
    }

    @Override
    public Map<String, IntegrationStatus> integrationStatuses() {
        return core.integrationRegistry().statuses();
    }

    @Override
    public List<ExtensionInfo> extensions() {
        return core.extensionManager().extensions();
    }

    @Override
    public Map<String, ModuleMetrics.Snapshot> moduleMetrics() {
        return core.moduleController().metrics();
    }

    @Override
    public String placeholderIdentifier() {
        return core.config().placeholderIdentifier();
    }

    @Override
    public String resolve(String key, PlaceholderContext context) {
        return core.moduleController().resolve(key, context);
    }

    @Override
    public String resolveRelational(String key, PlaceholderContext context) {
        return core.moduleController().resolveRelational(key, context);
    }

    @Override
    public String parseNested(PlaceholderContext context, String input) {
        return core.moduleController().parseNested(context, input);
    }

    @Override
    public void invalidatePlayer(UUID playerUuid) {
        core.moduleController().invalidatePlayer(playerUuid);
    }

    @Override
    public void invalidateModule(String moduleId) {
        core.moduleController().invalidateModule(moduleId);
    }

    @Override
    public void invalidateAllCaches() {
        core.moduleController().invalidateAllCaches();
    }

    @Override
    public String getGlobalVariable(String key) {
        return core.variableStore().getGlobal(key);
    }

    @Override
    public void setGlobalVariable(String key, String value, long ttlMillis) {
        core.variableStore().setGlobal(key, value, ttlMillis);
        core.moduleController().invalidateModule("variables");
    }

    @Override
    public boolean deleteGlobalVariable(String key) {
        boolean removed = core.variableStore().deleteGlobal(key);
        if (removed) {
            core.moduleController().invalidateModule("variables");
        }
        return removed;
    }

    @Override
    public String getPlayerVariable(UUID playerUuid, String key) {
        return core.variableStore().getPlayer(playerUuid, key);
    }

    @Override
    public void setPlayerVariable(UUID playerUuid, String key, String value, long ttlMillis) {
        core.variableStore().setPlayer(playerUuid, key, value, ttlMillis);
        if (playerUuid != null) {
            core.moduleController().invalidatePlayer(playerUuid);
            core.moduleController().invalidateModule("variables");
        }
    }

    @Override
    public boolean deletePlayerVariable(UUID playerUuid, String key) {
        boolean removed = core.variableStore().deletePlayer(playerUuid, key);
        if (removed && playerUuid != null) {
            core.moduleController().invalidatePlayer(playerUuid);
            core.moduleController().invalidateModule("variables");
        }
        return removed;
    }
}
