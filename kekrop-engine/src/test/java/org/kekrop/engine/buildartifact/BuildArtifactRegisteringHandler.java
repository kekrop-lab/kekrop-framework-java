package org.kekrop.engine.buildartifact;

import java.lang.annotation.Annotation;
import java.nio.charset.StandardCharsets;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.FeatureA;

/**
 * The registering handler for the end-to-end write-back oracle: it owns
 * {@link FeatureA} (so it fires on the <i>handled</i> trigger class, {@code EditedAlpha}) but, instead of
 * editing that class or creating a new one, registers a build-time-only, non-packaged artifact through the
 * public {@link Context#registerBuildArtifact(String, byte[])} surface — the driving case this capability
 * exists for ({@code ForgottenEntryOracle}'s own current-model snapshot, here stood in for by a plain text
 * fixture).
 * <p>
 * Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class BuildArtifactRegisteringHandler implements Handler {

    /** The artifact path this handler registers, relative to the {@code kekrop} sibling build directory. */
    @NotNull public static final String ARTIFACT_PATH = "diagnostics/generated-artifact.txt";

    /** The content this handler registers; the oracle asserts it lands on disk verbatim. */
    public static final byte @NotNull [] CONTENT =
            "hello from the build-artifact handler".getBytes(StandardCharsets.UTF_8);

    public BuildArtifactRegisteringHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return FeatureA.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        // Register the build artifact; neither editClass() nor createClass() is ever called, so the
        // trigger class itself stays byte-for-byte untouched — this handler's only effect on the
        // run is
        // the registered build artifact.
        ctx.registerBuildArtifact(ARTIFACT_PATH, CONTENT);
    }
}
