package org.kekrop.database.handler.changelog;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.engine.Context;

/**
 * The read-only resource abstraction {@link SchemaChangeLogParser} reads a database's own
 * {@code kekrop/schema-changes/<database name>/} tree through — the SAME two
 * operations {@link Context#readResource(String)}/{@link Context#listResourceNames(String)} already
 * expose, generalized so the identical parser serves TWO genuinely different callers without forking it:
 * {@code TableHandler#runComplete}'s build-time read (relative to {@code classesDir}, via a live
 * {@link Context}) and the sealing action's own release-time read (relative to the project's
 * SOURCE {@code src/main/resources} tree, a plain filesystem directory — the sealing action runs outside
 * any {@link org.kekrop.engine.KekropEngine} run and receives no {@link Context} at all).
 * <p>
 * Both {@link #ofContext(Context)} and {@link #ofDirectory(Path)} preserve the identical "absence is data,
 * never an exception" contract {@link Context#readResource(String)}/{@link Context#listResourceNames(String)}
 * already document: a missing path answers {@code null}/an empty list, never a thrown exception; a genuine
 * I/O failure reading/listing something that DOES exist is still a failure the caller sees (as an
 * {@link org.kekrop.engine.EngineException} from the {@link Context} adapter, an {@link UncheckedIOException}
 * from the filesystem one).
 */
interface ChangeLogSource {

    /**
     * Reads one resource's raw bytes, or {@code null} if nothing exists at {@code path} (including a
     * directory).
     */
    byte @Nullable [] read(@NotNull String path);

    /**
     * Lists the sorted, bare names directly under {@code path}, or an empty list if {@code path} does not
     * resolve to an existing directory.
     */
    @NotNull
    List<@NotNull String> list(@NotNull String path);

    /**
     * Adapts a live {@link Context} — the build-time reading mode, relative to {@code classesDir}.
     *
     * @param ctx the current run's mediator, never {@code null}
     * @return a {@link ChangeLogSource} delegating to {@code ctx}'s own resource methods, never {@code null}
     */
    @NotNull
    static ChangeLogSource ofContext(@NotNull Context ctx) {
        return new ChangeLogSource() {
            @Override
            public byte @Nullable [] read(@NotNull String path) {
                return ctx.readResource(path);
            }

            @NotNull
            @Override
            public List<@NotNull String> list(@NotNull String path) {
                return ctx.listResourceNames(path);
            }
        };
    }

    /**
     * Adapts a plain filesystem directory — the release-time reading mode, relative to the project's own
     * SOURCE resources tree ({@code src/main/resources}), never {@code classesDir}.
     *
     * @param root the directory every {@code path} passed to {@link #read}/{@link #list} resolves against,
     *             never {@code null}
     * @return a {@link ChangeLogSource} reading directly off the filesystem, never {@code null}
     */
    @NotNull
    static ChangeLogSource ofDirectory(@NotNull Path root) {
        return new ChangeLogSource() {
            @Override
            public byte @Nullable [] read(@NotNull String path) {
                Path resolved = root.resolve(toNativePath(path));
                if (!Files.isRegularFile(resolved)) {
                    return null;
                }
                try {
                    return Files.readAllBytes(resolved);
                } catch (IOException e) {
                    throw new UncheckedIOException("failed to read '" + resolved + "'", e);
                }
            }

            @NotNull
            @Override
            public List<@NotNull String> list(@NotNull String path) {
                Path resolved = root.resolve(toNativePath(path));
                if (!Files.isDirectory(resolved)) {
                    return List.of();
                }
                try (Stream<Path> children = Files.list(resolved)) {
                    List<String> names = new ArrayList<>();
                    children.forEach(child -> names.add(child.getFileName().toString()));
                    Collections.sort(names);
                    return names;
                } catch (IOException e) {
                    throw new UncheckedIOException("failed to list '" + resolved + "'", e);
                }
            }
        };
    }

    /**
     * Converts a {@code /}-separated logical path (the {@link Context} resource-path convention, always
     * used by callers of this interface) into a platform-native relative path.
     */
    private static String toNativePath(@NotNull String path) {
        return path.replace('/', java.io.File.separatorChar);
    }
}
