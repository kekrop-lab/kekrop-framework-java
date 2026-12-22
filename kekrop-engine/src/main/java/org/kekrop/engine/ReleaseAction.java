package org.kekrop.engine;

import org.jetbrains.annotations.NotNull;

/**
 * The feature-agnostic release-action extension point — a handler-contributed
 * step run once, deliberately, at a consumer's own release step, never as part of an ordinary build.
 * <p>
 * Placed beside {@link Handler}/{@link Context} on purpose: this engine has no opinion about what a
 * release action does (exactly as it has none about what a {@link Handler} does), but the interface a
 * feature author implements against belongs where every other handler-facing contract already lives, not
 * in {@code kekrop-maven-plugin} — the SPI/consumer split that already separates {@link Handler} from
 * {@code KekropMojo}.
 * <p>
 * <b>Discovery mirrors {@link Handler}'s own — {@link java.util.ServiceLoader}, over the plugin's own
 * dependencies (never the user project's classpath), via {@link ReleaseActionLoader}.</b> A feature's
 * heavy, build-time-only module (e.g. {@code kekrop-database-handler}) contributes one implementation the
 * identical way it already contributes a {@link Handler} — an {@code @AutoService}-generated
 * {@code META-INF/services} entry — so a consumer's single dependency on the light {@code kekrop-<feature>}
 * pulls in both without declaring either explicitly.
 * <p>
 * <b>Unrelated to a {@link KekropEngine} run.</b> A release action never runs inside
 * {@link KekropEngine#run(EngineInput)} and never receives a {@link Context}: it is invoked once, by
 * {@code kekrop-maven-plugin}'s own {@code seal-schema-changes}-style goal, deliberately never bound to a
 * lifecycle phase (a build must not rewrite the source tree) — see that goal's own Javadoc
 * (facts {@code MAVEN-PLUGIN-RELEASE-1} to {@code MAVEN-PLUGIN-RELEASE-7}) for the exact
 * invocation contract.
 */
public interface ReleaseAction {

    /**
     * Performs this action's own release-time work.
     * <p>
     * A refusal (an invalid precondition — e.g. a target artifact already present, an unreleasable
     * version) is signalled by throwing, and nothing durable may have been written before it
     * (ENGINE-RELEASE-2). No checked exception is declared — mirroring {@link Handler#handle(Context)},
     * every failure this SPI raises is unchecked.
     *
     * @param context the release-time inputs this action receives, never {@code null}
     * @throws RuntimeException any unchecked exception, thrown to refuse the release; it carries the reason
     */
    void run(@NotNull ReleaseActionContext context);
}
