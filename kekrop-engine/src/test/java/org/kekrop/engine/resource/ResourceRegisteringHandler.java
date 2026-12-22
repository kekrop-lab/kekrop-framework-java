package org.kekrop.engine.resource;

import java.lang.annotation.Annotation;
import java.nio.charset.StandardCharsets;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.FeatureA;

/**
 * The registering handler for the end-to-end write-back oracle: it owns {@link FeatureA} (so it
 * fires on the <i>handled</i> trigger class, {@code EditedAlpha}) but, instead of editing that class or
 * creating a new one, registers a brand-new, non-class build-output resource through the public
 * {@link Context#registerResource(String, byte[])} surface — the driving case (an
 * OpenAPI/AsyncAPI document, here stood in for by a plain text fixture).
 * <p>
 * Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class ResourceRegisteringHandler implements Handler {

    /** The resource path this handler registers, relative to {@code classesDir}. */
    @NotNull public static final String RESOURCE_PATH = "META-INF/kekrop/generated-resource.txt";

    /** The content this handler registers; the oracle asserts it lands on disk verbatim. */
    public static final byte @NotNull [] CONTENT =
            "hello from the resource handler".getBytes(StandardCharsets.UTF_8);

    public ResourceRegisteringHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return FeatureA.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        // Register the resource; neither editClass() nor createClass() is ever called, so the
        // trigger
        // class itself stays byte-for-byte untouched — this handler's only effect on the run is the
        // registered resource.
        ctx.registerResource(RESOURCE_PATH, CONTENT);
    }
}
