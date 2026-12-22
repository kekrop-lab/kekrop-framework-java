package org.kekrop.engine;

import java.io.IOException;
import java.nio.file.Path;
import org.jetbrains.annotations.NotNull;

/**
 * Told about each file the engine is about to write (a changed or created class, a class whose nest is
 * completed, a registered resource, a build artifact), before the write. A caller that has to recover
 * from a run stopped part-way records here what it will need.
 */
@FunctionalInterface
public interface WriteListener {

    /**
     * Called before {@code file} is written. A failure fails the run and {@code file} is not written.
     *
     * @param file    the file about to be written
     * @param content the bytes about to be written there; must not be modified
     * @throws IOException if what has to be recorded cannot be recorded
     */
    void beforeWrite(@NotNull Path file, byte @NotNull [] content) throws IOException;
}
