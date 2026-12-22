package org.kekrop.engine;

import java.io.IOException;
import java.io.Serial;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystemException;
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;

/**
 * Replaces files in one step, so that a run stopped at any point leaves the former bytes or the complete
 * new ones: the content is staged and moved over the target with
 * {@link StandardCopyOption#ATOMIC_MOVE}.
 * <p>
 * A file is staged in the staging folder. Where that folder and the target are on different file systems
 * (a mounted or relocated output folder) it is staged beside the target; this is found out once per
 * folder. What a killed process leaves of such a file is removed by {@link #removeLeftovers}.
 * <p>
 * There is no fallback to a non-atomic write. A symbolic link as the target is followed. A move the
 * platform refuses for a moment (Windows: the target is held open) is retried for about two seconds.
 * <p>
 * Not thread-safe.
 */
public final class FileReplacement {

    private static final long RETRY_MILLIS = 2_000;

    private static final long FIRST_PAUSE_MILLIS = 5;

    private static final long LONGEST_PAUSE_MILLIS = 250;

    /** Same as the longest chain Linux follows. */
    private static final int MAX_LINKS = 40;

    private static final String STAGED_PREFIX = ".kekrop-staged-";

    private static final String STAGED_SUFFIX = ".tmp";

    /** Only a name of exactly this shape is surely a staged file of ours. */
    private static final Pattern STAGED_NAME =
            Pattern.compile(Pattern.quote(STAGED_PREFIX) + "[0-9a-f]{16}\\" + STAGED_SUFFIX);

    private static final OpenOption[] NEW_FILE = {
        StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE
    };

    /** The one-step move, replaced by tests to refuse it. */
    @FunctionalInterface
    interface Mover {
        void move(@NotNull Path source, @NotNull Path target) throws IOException;
    }

    private final Path stagingDirectory;

    private final Mover mover;

    /** The folders whose files have to be staged beside them. */
    private final Set<Path> stagedBeside = new HashSet<>();

    /**
     * Creates a replacement staging in {@code stagingDirectory} wherever that is possible.
     *
     * @param stagingDirectory a folder outside the output directory
     */
    public FileReplacement(@NotNull Path stagingDirectory) {
        this(
                stagingDirectory,
                (source, target) ->
                        Files.move(
                                source,
                                target,
                                StandardCopyOption.ATOMIC_MOVE,
                                StandardCopyOption.REPLACE_EXISTING));
    }

    FileReplacement(@NotNull Path stagingDirectory, @NotNull Mover mover) {
        this.stagingDirectory = stagingDirectory;
        this.mover = mover;
    }

    /**
     * Removes what a killed process left of a file staged beside its target anywhere under
     * {@code outputDirectory}. Only names this class gives are removed.
     *
     * @param outputDirectory the folder to clear; may be absent
     * @throws IOException if such a file cannot be removed
     */
    public static void removeLeftovers(@NotNull Path outputDirectory) throws IOException {
        if (!Files.isDirectory(outputDirectory)) {
            return;
        }
        Files.walkFileTree(
                outputDirectory,
                EnumSet.of(FileVisitOption.FOLLOW_LINKS),
                Integer.MAX_VALUE,
                new SimpleFileVisitor<>() {
                    @Override
                    public @NotNull FileVisitResult visitFile(
                            @NotNull Path file, @NotNull BasicFileAttributes attributes)
                            throws IOException {
                        if (STAGED_NAME.matcher(file.getFileName().toString()).matches()) {
                            Files.deleteIfExists(file);
                        }
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public @NotNull FileVisitResult visitFileFailed(
                            @NotNull Path file, @NotNull IOException failure) {
                        // A link loop or an unreadable entry: whoever needs it reports it.
                        return FileVisitResult.CONTINUE;
                    }
                });
    }

    /**
     * Makes {@code target} hold {@code content}, creating its parent folder when missing. An existing
     * target keeps its POSIX permissions. A staging folder this call had to create is removed again when
     * empty.
     *
     * @param target  the file to create or replace
     * @param content its new content
     * @throws IOException if the content cannot be staged, or cannot be moved over the target in one step
     *                     (the message then names the target and the cause); the target is unchanged
     */
    public void replace(@NotNull Path target, byte @NotNull [] content) throws IOException {
        Path file = followLinks(target);
        Path folder = file.toAbsolutePath().getParent();
        try {
            if (!stagedBeside.contains(folder)) {
                try {
                    stageAndMove(file, content, stagingDirectory);
                    return;
                } catch (AtomicMoveNotSupportedException e) {
                    stagedBeside.add(folder);
                }
            }
            stageAndMove(file, content, folder);
        } catch (RefusedMoveException e) {
            throw e.named(file);
        } catch (AtomicMoveNotSupportedException e) {
            throw new RefusedMoveException(e).named(file);
        }
    }

    private void stageAndMove(@NotNull Path target, byte @NotNull [] content, @NotNull Path staging)
            throws IOException {
        // Nothing is looked up ahead: a run writes thousands of files, and each call costs.
        Path staged =
                staging.resolve(
                        STAGED_PREFIX
                                + HexFormat.of().toHexDigits(ThreadLocalRandom.current().nextLong())
                                + STAGED_SUFFIX);
        boolean createdStaging = false;
        boolean moved = false;
        try {
            try {
                Files.write(staged, content, NEW_FILE);
            } catch (NoSuchFileException e) {
                createdStaging = !Files.isDirectory(staging);
                Files.createDirectories(staging);
                Files.write(staged, content, NEW_FILE);
            }
            keepPermissions(target, staged);
            try {
                move(staged, target);
            } catch (NoSuchFileException e) {
                Path parent = target.getParent();
                if (parent == null) {
                    throw e;
                }
                Files.createDirectories(parent);
                move(staged, target);
            }
            moved = true;
        } finally {
            if (!moved) {
                Files.deleteIfExists(staged);
            }
            if (createdStaging) {
                removeIfEmpty(staging);
            }
        }
    }

    @NotNull
    private static Path followLinks(@NotNull Path target) throws IOException {
        Path file = target;
        for (int links = 0; links <= MAX_LINKS; links++) {
            if (!Files.isSymbolicLink(file)) {
                return file;
            }
            file = file.resolveSibling(Files.readSymbolicLink(file));
        }
        throw new FileSystemException(target.toString(), null, "too many levels of symbolic links");
    }

    private static void keepPermissions(@NotNull Path target, @NotNull Path staged)
            throws IOException {
        if (target.getFileSystem().supportedFileAttributeViews().contains("posix")
                && Files.isRegularFile(target)) {
            Files.setPosixFilePermissions(
                    staged,
                    PosixFilePermissions.fromString(
                            PosixFilePermissions.toString(Files.getPosixFilePermissions(target))));
        }
    }

    /**
     * Moves, retrying what may pass.
     *
     * @throws NoSuchFileException             if the target's folder is missing
     * @throws AtomicMoveNotSupportedException if the two paths are on different file systems, or the file
     *                                         system cannot move in one step
     * @throws RefusedMoveException            if the move stays refused
     */
    // The sleep is the bounded back-off between two attempts; nothing signals that the holder let
    // go.
    @SuppressWarnings("BusyWait")
    private void move(@NotNull Path staged, @NotNull Path target) throws IOException {
        long deadline = System.nanoTime() + RETRY_MILLIS * 1_000_000;
        long pause = FIRST_PAUSE_MILLIS;
        while (true) {
            long left;
            try {
                mover.move(staged, target);
                return;
            } catch (NoSuchFileException | AtomicMoveNotSupportedException e) {
                throw e;
            } catch (FileSystemException e) {
                left = (deadline - System.nanoTime()) / 1_000_000;
                if (left <= 0 || !mayPass(e, target)) {
                    throw new RefusedMoveException(e);
                }
            }
            try {
                Thread.sleep(Math.min(pause, left));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("interrupted while replacing " + target, e);
            }
            pause = Math.min(pause * 2, LONGEST_PAUSE_MILLIS);
        }
    }

    /** Whether the refusal may be another process holding the target for a moment. */
    private static boolean mayPass(@NotNull FileSystemException failure, @NotNull Path target) {
        if (Files.isDirectory(target)) {
            return false;
        }
        // A read-only target stays read-only.
        return !(failure instanceof AccessDeniedException) || Files.isWritable(target);
    }

    private static void removeIfEmpty(@NotNull Path directory) {
        try {
            Files.delete(directory);
        } catch (IOException e) {
            // Not empty, or already gone: nothing of this call is left in it.
        }
    }

    /** A move that was refused for good; {@link #named} says why. */
    private static final class RefusedMoveException extends IOException {

        @Serial private static final long serialVersionUID = 1L;

        RefusedMoveException(@NotNull FileSystemException refusal) {
            super(refusal);
        }

        @NotNull
        IOException named(@NotNull Path target) {
            Throwable refusal = getCause();
            String cause;
            if (refusal instanceof AtomicMoveNotSupportedException) {
                cause = "the file system cannot move a file into place in one step";
            } else if (Files.isDirectory(target)) {
                cause = "it is a directory";
            } else if (Files.exists(target) && !Files.isWritable(target)) {
                cause = "it is read-only";
            } else {
                cause = "the move was refused, is it open in another process?";
            }
            return new IOException(
                    "cannot replace " + target + " in one step (" + cause + "): " + refusal,
                    refusal);
        }
    }
}
