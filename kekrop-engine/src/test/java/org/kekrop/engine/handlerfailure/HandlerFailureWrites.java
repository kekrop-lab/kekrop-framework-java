package org.kekrop.engine.handlerfailure;

import java.nio.charset.StandardCharsets;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;

/**
 * The writes a failing fixture handler registers before it throws: one resource, one build artifact and one
 * brand-new class. A run that aborts on the handler failure must leave all three unwritten.
 */
public final class HandlerFailureWrites {

    @NotNull
    public static final String RESOURCE_PATH = "META-INF/kekrop/handler-failure-resource.txt";

    @NotNull public static final String ARTIFACT_PATH = "diagnostics/handler-failure-artifact.txt";

    @NotNull
    public static final String CREATED_QNAME = "org.kekrop.engine.handlerfailure.NeverWritten";

    private HandlerFailureWrites() {}

    static void register(@NotNull Context ctx) {
        byte[] content = "must never be written".getBytes(StandardCharsets.UTF_8);
        ctx.registerResource(RESOURCE_PATH, content);
        ctx.registerBuildArtifact(ARTIFACT_PATH, content);
        ctx.createClass(CREATED_QNAME);
    }
}
