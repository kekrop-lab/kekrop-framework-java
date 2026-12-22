package org.kekrop.it.loader.app;

import org.jetbrains.annotations.NotNull;
import org.kekrop.monitor.config.KekropMonitorConfig;

/**
 * Builds the {@link KekropMonitorConfig} this sandbox puts into the {@link
 * org.kekrop.lifecycle.KekropModuleRegistry} — one shared place so every
 * {@code *IT} in this module opens the service port the identical, deliberate way. Mirrors {@link
 * LoaderAppDatabaseConfigs}'s own role for {@code KekropDatabaseConfig}.
 */
final class LoaderAppMonitorConfigs {

    private LoaderAppMonitorConfigs() {
    }

    /**
     * {@code monitor.port = 0} (ephemeral) — the Task's own scope decision: this rig never opens the
     * default {@code 8081}, so parallel forks/jobs on the same host never collide on it. The bound port
     * is read back afterward through {@link org.kekrop.monitor.KekropMonitorModule#boundPort()}.
     */
    static @NotNull KekropMonitorConfig ephemeral() {
        return new KekropMonitorConfig(true, 0, KekropMonitorConfig.DEFAULT_CHECK_TIMEOUT_SECONDS);
    }
}
