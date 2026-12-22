package org.kekrop.engine;

import java.io.IOException;
import java.nio.file.Path;
import org.jetbrains.annotations.NotNull;

/**
 * The one way a run writes a file: what a later run needs is put on disk first (the generated-output
 * manifest, then the caller's {@link WriteListener}), and the file is then replaced in one step.
 */
final class OutputWriter {

    private final ClassWorld world;

    private final WriteListener listener;

    private final FileReplacement replacement;

    OutputWriter(
            @NotNull Path classesDir, @NotNull ClassWorld world, @NotNull WriteListener listener) {
        this.world = world;
        this.listener = listener;
        this.replacement =
                new FileReplacement(
                        classesDir.resolveSibling(GeneratedOutputManifest.MANIFEST_DIRECTORY_NAME));
    }

    void write(@NotNull Path file, byte @NotNull [] content) throws IOException {
        world.recordAheadOfWrite(file, content);
        listener.beforeWrite(file, content);
        replacement.replace(file, content);
    }
}
