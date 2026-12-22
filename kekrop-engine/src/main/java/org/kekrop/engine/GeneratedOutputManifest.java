package org.kekrop.engine;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiConsumer;
import org.jetbrains.annotations.NotNull;

/**
 * Persists, across separate {@link KekropEngine#run(EngineInput)} invocations over the same
 * {@code classesDir}, the paths (relative to {@code classesDir}, {@code /}-separated) that THIS engine
 * itself produced via {@link Context#createClass(String)} or {@link Context#registerResource(String, byte[])}
 * in some earlier run, each paired with the SHA-256 of the bytes THIS engine itself last wrote there.
 * <p>
 * <b>The problem this closes .</b> {@link ClassWorld#createClass(String)}
 * and {@link ClassWorld#registerResource(String, byte[])} both refuse ANY pre-existing file at their own
 * write target, unconditionally — the right call against a real compiler-emitted class or an unrelated
 * build-output file, but wrong the moment {@code classesDir} already carries a FROM-SCRATCH file this same
 * engine wrote in an EARLIER run over the same working directory (a second {@code mvn verify} with no
 * intervening {@code clean}). Such a file has no compiler-original bytes for {@code kekrop-maven-plugin}'s
 * own {@code PristineStore} to restore — it is a brand-new artifact, never a rewritten one — so it
 * is "left outside the mechanism entirely" (that class's own javadoc) and still sits on disk, unrestored,
 * the next time the engine runs. {@link ClassWorld} consults this manifest, read once at construction,
 * before ever rejecting such a collision: a colliding path THIS manifest names is recognized as the
 * engine's own prior output — <b>only when the file's CURRENT on-disk bytes still hash to the recorded
 * value</b> (see the next paragraph) — and is let through (overwritten at end-of-run write-back exactly
 * like any other changed entry); a colliding path it does not name, or one whose current bytes no longer
 * match, still fails exactly as before. The manifest only ever WIDENS what is recognized as "ours"; it
 * never narrows either method's protection of a genuinely foreign file.
 * <p>
 * <b>Trust boundary: a recorded path is recognized ONLY while its on-disk bytes still match the hash this
 * engine itself last wrote there — the
 * identical guarantee {@code PristineStore}'s own {@code restore()} already applies to a REWRITTEN file.</b>
 * Path membership alone is not enough: once a path is recorded, ANYTHING could later occupy it — a user
 * declaring their own class under a name that happens to collide with a handler-derived one
 * ({@code <Entity>KekropAccess}, {@code ChangeLog_<db>}, …), or a resource copied from {@code src/main/resources} at the same
 * relative path — and letting such a foreign file through unconditionally, merely because its PATH was once
 * engine-owned, would silently overwrite it with no warning, exactly the "still refusing to overwrite a
 * user-owned file" guarantee. So {@link ClassWorld} recomputes the CURRENT file's
 * SHA-256 at collision time and compares it against the value recorded here; only a match is treated as
 * "still genuinely our own, untouched since we wrote it" — a mismatch (or no recorded value at all) is a
 * foreign file and fails the build exactly like any other foreign file.
 * <p>
 * <b>Written ahead of the outputs (ENGINE-MANIFEST-4).</b> Before an output is written its path and the
 * hash of the new bytes are appended, beside the hashes already recorded, so a run stopped at any point
 * leaves no output of its own that the next run refuses. A successful run compacts the file.
 * <p>
 * <b>Accumulates, never forgets, within one working directory.</b> Every successful run persists the
 * UNION of what it read at start plus every path it created/registered itself this run — never a diff, and
 * never a path dropped merely because THIS run's handler set happened not to reproduce it — so a path
 * already recognized as engine-owned stays recognized across every future run in the same working
 * directory, not merely the immediately preceding one (its recorded hash is refreshed to whatever this
 * engine most recently wrote there; an entry for a path THIS run did not touch carries forward unchanged).
 * Accepted trade-off, recorded here rather than hidden: a path a handler stops producing forever is still
 * remembered as engine-owned indefinitely, in this same working directory, until a real {@code clean}
 * removes this file alongside {@code classesDir} itself — but ONLY for as long as nothing else overwrites
 * it in the meantime, since the very next collision check re-verifies the hash before trusting it again.
 * <p>
 * Stored as one {@code <relative-path> <sha-256-hex>} pair per line (space-separated; the hash is a fixed
 * 64 lower-case hex characters with no spaces of its own, so splitting on the LAST space in a line
 * recovers a path that itself contains one), UTF-8, sorted by path for a deterministic diff between runs.
 * Any read failure (an absent, corrupted or unreadable file, or a malformed line) is treated exactly like
 * "no manifest yet" — this mechanism only ever widens what a run tolerates, so a bookkeeping read failure
 * degrades to the ORIGINAL, always-reject collision behavior rather than failing a build over its own
 * bookkeeping. A write failure, by contrast, fails the run (see {@link #writeAll}) — the same posture
 * {@link KekropEngine}'s own write-back already takes for every other end-of-run disk write. A
 * replacement of the whole file is ATOMIC (ENGINE-MANIFEST-10; see {@link #writeAll}); a line appended ahead of
 * a write and cut off by a kill is not read.
 * <p>
 * <b>The manifest file's own location ({@link #manifestFileFor}) is tagged by {@code classesDir}'s own
 * identity, not merely its parent.</b> A sibling directory named plainly (e.g. {@code classesDir.resolveSibling
 * ("kekrop")}, the shape {@code kekrop-maven-plugin}'s own {@code PristineStore} uses for its OWN, separately
 * and explicitly supplied {@code buildDirectory}) is exactly right when {@code classesDir} is a real Maven
 * module's {@code target/classes} — each module owns a distinct {@code target/}, so no two modules could ever
 * share it. But this engine is also invoked directly (its own unit/integration tests, and any future
 * non-Maven embedding) over a {@code classesDir} that is NOT nested under a per-build-unique parent — a bare
 * temporary directory, for instance, whose PARENT is the whole test run's shared temp root. A plain, unqualified
 * sibling name would then collide across every unrelated {@code classesDir} sharing that same parent, silently
 * cross-contaminating one run's manifest with another's. Suffixing the file name with a SHA-256 tag of
 * {@code classesDir}'s own normalized absolute path closes this regardless of what the parent happens to be
 * shared with — deterministic across the two runs the whole mechanism exists for (the same {@code classesDir}
 * on both), yet distinct for any two DIFFERENT {@code classesDir} values, however their parents relate.
 */
final class GeneratedOutputManifest {

    /**
     * The manifest's sibling folder name, mirroring {@code PristineStore}'s own {@code target/kekrop}
     * shape. Package-private (not {@code private}): {@link Context#registerBuildArtifact(String, byte[])}
     * writes its OWN, non-packaged build artifacts into this SAME
     * sibling directory — never a second, competing bookkeeping directory — so {@link ClassWorld} needs
     * this exact name to resolve that directory identically, rather than duplicating the literal string.
     */
    static final String MANIFEST_DIRECTORY_NAME = "kekrop";

    private static final String SHA_256_ALGORITHM = "SHA-256";

    private GeneratedOutputManifest() {
        // Stateless utility; not instantiable.
    }

    /**
     * Resolves the manifest file for a given {@code classesDir} — a sibling of {@code classesDir} (never
     * inside it, so this bookkeeping can never be swept into a packaged jar), named uniquely to
     * {@code classesDir}'s own identity (see the class javadoc for why a plain, unqualified name is not
     * enough).
     *
     * @param classesDir the compiled-output folder this manifest tracks {@code createClass}/
     *                   {@code registerResource} successes against, never {@code null}
     * @return the manifest file path, never {@code null}; the file itself need not exist yet
     */
    @NotNull
    static Path manifestFileFor(@NotNull Path classesDir) {
        String tag =
                sha256Hex(
                                classesDir
                                        .toAbsolutePath()
                                        .normalize()
                                        .toString()
                                        .getBytes(StandardCharsets.UTF_8))
                        .substring(0, 16);
        return classesDir
                .resolveSibling(MANIFEST_DIRECTORY_NAME)
                .resolve("generated-outputs-" + tag + ".txt");
    }

    /**
     * Reads the manifest at {@code manifestFile}, the last recorded hash of each path.
     *
     * @return the recorded relative-path &rarr; SHA-256-hex map, or an empty map when the file does not
     *         exist yet (first run over this working directory) or cannot be read/parsed (defensive: see
     *         the class javadoc — a bookkeeping read failure never fails a build, it only means nothing is
     *         recognized yet)
     */
    @NotNull
    static Map<String, String> read(@NotNull Path manifestFile) {
        Map<String, String> last = new LinkedHashMap<>();
        readLines(manifestFile, last::put);
        return Map.copyOf(last);
    }

    /**
     * Reads the manifest at {@code manifestFile}, every recorded hash of each path: an unfinished run
     * leaves a line per hash it was about to write beside the one the path held before.
     *
     * @return the recorded relative-path &rarr; hashes map, empty as {@link #read} is
     */
    @NotNull
    static Map<String, Set<String>> readAll(@NotNull Path manifestFile) {
        Map<String, Set<String>> all = new LinkedHashMap<>();
        readLines(
                manifestFile,
                (path, hash) -> all.computeIfAbsent(path, key -> new LinkedHashSet<>()).add(hash));
        return all;
    }

    private static void readLines(
            @NotNull Path manifestFile, @NotNull BiConsumer<String, String> entry) {
        if (!Files.isRegularFile(manifestFile)) {
            return;
        }
        byte[] content;
        try {
            content = Files.readAllBytes(manifestFile);
        } catch (IOException e) {
            return;
        }
        // What follows the last line end broke off; it goes before decoding, since a cut may split
        // a character.
        int length = content.length;
        while (length > 0 && content[length - 1] != '\n') {
            length--;
        }
        String[] lines = new String(content, 0, length, StandardCharsets.UTF_8).split("\n");
        for (String line : lines) {
            String trimmed = line.trim();
            int separator = trimmed.lastIndexOf(' ');
            // A malformed line (no space at all, so no hash to split off) is silently skipped
            // rather than failing the whole read — the same defensive posture as an unreadable file
            // entirely.
            if (separator <= 0 || separator == trimmed.length() - 1) {
                continue;
            }
            entry.accept(trimmed.substring(0, separator), trimmed.substring(separator + 1));
        }
    }

    /**
     * Replaces the manifest with one line per entry, as {@link #writeAll} does.
     *
     * @throws IOException if the manifest cannot be written
     */
    static void write(@NotNull Path manifestFile, @NotNull Map<String, String> entries)
            throws IOException {
        Map<String, Set<String>> all = new LinkedHashMap<>();
        entries.forEach((path, hash) -> all.put(path, Set.of(hash)));
        writeAll(manifestFile, all);
    }

    /**
     * Replaces the manifest, one {@code <path> <hash>} line per path and hash, sorted by path for a
     * deterministic diff between runs. The replacement is atomic (ENGINE-MANIFEST-10): a process killed
     * during it leaves the former manifest or the complete new one. Creates the parent directory on demand.
     *
     * @throws IOException if the manifest cannot be written
     */
    static void writeAll(@NotNull Path manifestFile, @NotNull Map<String, Set<String>> entries)
            throws IOException {
        StringBuilder content = new StringBuilder();
        new TreeMap<>(entries)
                .forEach((path, hashes) ->
                        hashes.forEach(hash ->
                                content.append(path).append(' ').append(hash).append('\n')));
        new FileReplacement(manifestFile.toAbsolutePath().getParent())
                .replace(manifestFile, content.toString().getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Adds one line to the manifest without rewriting it.
     *
     * @throws IOException if the manifest cannot be written
     */
    static void append(@NotNull Path manifestFile, @NotNull String path, @NotNull String hash)
            throws IOException {
        try (FileChannel channel =
                FileChannel.open(
                        manifestFile,
                        StandardOpenOption.CREATE,
                        StandardOpenOption.READ,
                        StandardOpenOption.WRITE)) {
            long end = channel.size();
            ByteBuffer last = ByteBuffer.allocate(1);
            boolean broken = end > 0 && channel.read(last, end - 1) == 1 && last.get(0) != '\n';
            ByteBuffer line =
                    ByteBuffer.wrap(
                            ((broken ? "\n" : "") + path + ' ' + hash + '\n')
                                    .getBytes(StandardCharsets.UTF_8));
            while (line.hasRemaining()) {
                end += channel.write(line, end);
            }
        }
    }

    /**
     * The lower-case hex SHA-256 digest of {@code file}'s full current contents — the value compared
     * against a manifest entry's recorded hash to decide whether an on-disk collision is still genuinely
     * this engine's own untouched output (see the class javadoc's "Trust boundary" paragraph).
     *
     * @throws IOException if {@code file} cannot be read
     */
    @NotNull
    static String sha256(@NotNull Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            return sha256Hex(in.readAllBytes());
        }
    }

    @NotNull
    static String sha256Hex(byte @NotNull [] bytes) {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance(SHA_256_ALGORITHM);
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 is one of the algorithms every JDK implementation is required to provide
            // (Java
            // Cryptography Architecture Standard Algorithm Names); this branch is unreachable in
            // practice.
            throw new IllegalStateException(
                    "SHA-256 MessageDigest is not available on this JVM", e);
        }
        return HexFormat.of().formatHex(digest.digest(bytes));
    }
}
