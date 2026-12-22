package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@DisplayName("a file replaced in one step")
class FileReplacementTest {

    private static final String STAGED_NAME = "\\.kekrop-staged-[0-9a-f]{16}\\.tmp";

    // Pins ENGINE-RUN-15.
    @Test
    @DisplayName("on another file system than the staging folder, the file is staged beside itself")
    void stagesBesideTheTargetAcrossFileSystems(@TempDir Path dir) throws IOException {
        Path classes = Files.createDirectories(dir.resolve("classes"));
        Path staging = dir.resolve("kekrop");
        List<String> moves = new ArrayList<>();
        FileReplacement replacement =
                new FileReplacement(staging, acrossFileSystems(staging, moves));

        replacement.replace(classes.resolve("A.class"), new byte[] {1});
        replacement.replace(classes.resolve("B.class"), new byte[] {2});

        assertThat(classes.resolve("A.class")).hasBinaryContent(new byte[] {1});
        assertThat(classes.resolve("B.class")).hasBinaryContent(new byte[] {2});
        assertThat(moves)
                .as("one refused move for the folder, then only moves from beside the target")
                .containsExactly("kekrop", "classes", "classes");
        try (Stream<Path> files = Files.list(classes)) {
            assertThat(files.map(file -> file.getFileName().toString()))
                    .containsExactlyInAnyOrder("A.class", "B.class");
        }
        assertThat(staging).doesNotExist();
    }

    @Test
    @DisplayName("the name of a file staged beside its target is one the next run can tell is ours")
    void theStagedNameIsRecognizable(@TempDir Path dir) throws IOException {
        Path classes = Files.createDirectories(dir.resolve("classes"));
        List<String> names = new ArrayList<>();
        FileReplacement replacement =
                new FileReplacement(
                        dir.resolve("kekrop"),
                        (source, target) -> {
                            names.add(source.getFileName().toString());
                            if (!source.getParent().equals(target.getParent())) {
                                throw crossDevice(source, target);
                            }
                            move(source, target);
                        });

        replacement.replace(classes.resolve("A.class"), new byte[] {1});

        assertThat(names).hasSize(2).allMatch(name -> name.matches(STAGED_NAME));
    }

    @Test
    @DisplayName("a file system that cannot move in one step is named as the cause")
    void namesTheRealCauseOfARefusedMove(@TempDir Path dir) {
        Path target = dir.resolve("classes/A.class");
        FileReplacement replacement =
                new FileReplacement(
                        dir.resolve("kekrop"),
                        (source, destination) -> {
                            throw crossDevice(source, destination);
                        });

        assertThatThrownBy(() -> replacement.replace(target, new byte[] {1}))
                .isInstanceOf(IOException.class)
                .hasMessageContaining(target.toString())
                .hasMessageContaining("cannot move a file into place in one step")
                .hasMessageNotContaining("read-only")
                .hasMessageNotContaining("another process");
        assertThat(target).doesNotExist();
    }

    @Test
    @DisplayName("a target held for more than a second is still replaced")
    void retriesAHeldTarget(@TempDir Path dir) throws IOException {
        Path target = dir.resolve("A.class");
        long released = System.nanoTime() + 1_200_000_000L;
        FileReplacement replacement =
                new FileReplacement(
                        dir.resolve("kekrop"),
                        (source, destination) -> {
                            if (System.nanoTime() < released) {
                                throw new FileSystemException(destination.toString(), null, "held");
                            }
                            move(source, destination);
                        });

        replacement.replace(target, new byte[] {1});

        assertThat(target).hasBinaryContent(new byte[] {1});
    }

    @Test
    @DisplayName("a target that stays held fails after about two seconds, naming it")
    void givesUpOnAHeldTarget(@TempDir Path dir) throws IOException {
        Path target = Files.writeString(dir.resolve("A.class"), "former", StandardCharsets.UTF_8);
        FileReplacement replacement =
                new FileReplacement(
                        dir.resolve("kekrop"),
                        (source, destination) -> {
                            throw new FileSystemException(destination.toString(), null, "held");
                        });
        long start = System.nanoTime();

        assertThatThrownBy(() -> replacement.replace(target, new byte[] {1}))
                .hasMessageContaining(target.toString())
                .hasMessageContaining("held");

        assertThat((System.nanoTime() - start) / 1_000_000).isBetween(1_900L, 10_000L);
        assertThat(target).hasContent("former");
    }

    @Test
    @DisplayName("a target another handle holds open for a moment is replaced")
    @SuppressWarnings("try") // the other thread closes the handle early, on purpose
    void replacesATargetHeldOpenForAMoment(@TempDir Path dir) throws Exception {
        Path target = Files.writeString(dir.resolve("A.class"), "former", StandardCharsets.UTF_8);
        try (RandomAccessFile holder = new RandomAccessFile(target.toFile(), "r")) {
            Thread release =
                    new Thread(() -> {
                        try {
                            Thread.sleep(1_100);
                            holder.close();
                        } catch (IOException | InterruptedException e) {
                            throw new IllegalStateException(e);
                        }
                    });
            release.start();
            try {
                new FileReplacement(dir.resolve("kekrop")).replace(target, new byte[] {1});
            } finally {
                release.join();
            }
        }

        assertThat(target).hasBinaryContent(new byte[] {1});
    }

    // Pins ENGINE-RUN-15.
    @Test
    @DisplayName("a symbolic link is followed, not replaced by a file")
    void followsASymbolicLink(@TempDir Path dir) throws IOException {
        Path real = Files.writeString(dir.resolve("real"), "former", StandardCharsets.UTF_8);
        Path link = dir.resolve("classes/A.class");
        Files.createDirectories(link.getParent());
        boolean linked = true;
        try {
            Files.createSymbolicLink(link, Path.of("..", "real"));
        } catch (IOException | UnsupportedOperationException e) {
            linked = false;
        }
        assumeTrue(linked, "this platform does not let the test create a symbolic link");

        new FileReplacement(dir.resolve("kekrop")).replace(link, new byte[] {1});

        assertThat(link).isSymbolicLink();
        assertThat(real).hasBinaryContent(new byte[] {1});
    }

    // Pins MAVEN-PLUGIN-PRISTINE-4.
    @Test
    @DisplayName("what a killed run left of a staged file is removed, and nothing else")
    void removesOnlyItsOwnLeftovers(@TempDir Path dir) throws IOException {
        Path packageFolder = Files.createDirectories(dir.resolve("a/b"));
        Path left = Files.createFile(packageFolder.resolve(".kekrop-staged-0123456789abcdef.tmp"));
        List<Path> others =
                List.of(
                        Files.createFile(packageFolder.resolve(".kekrop-staged-0123.tmp")),
                        Files.createFile(
                                packageFolder.resolve("kekrop-staged-0123456789abcdef.tmp")),
                        Files.createFile(packageFolder.resolve("A.tmp")),
                        Files.createFile(packageFolder.resolve("A.class")));

        FileReplacement.removeLeftovers(dir);

        assertThat(left).doesNotExist();
        assertThat(others).allSatisfy(file -> assertThat(file).exists());
        FileReplacement.removeLeftovers(dir.resolve("absent"));
    }

    private static @NotNull FileReplacement.Mover acrossFileSystems(
            @NotNull Path staging, @NotNull List<String> moves) {
        return (source, target) -> {
            moves.add(source.getParent().getFileName().toString());
            if (source.getParent().equals(staging)) {
                throw crossDevice(source, target);
            }
            move(source, target);
        };
    }

    private static @NotNull AtomicMoveNotSupportedException crossDevice(
            @NotNull Path source, @NotNull Path target) {
        return new AtomicMoveNotSupportedException(
                source.toString(), target.toString(), "Invalid cross-device link");
    }

    private static void move(@NotNull Path source, @NotNull Path target) throws IOException {
        Files.move(
                source,
                target,
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING);
    }
}
