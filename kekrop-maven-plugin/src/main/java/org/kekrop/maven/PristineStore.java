package org.kekrop.maven;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.FileReplacement;

/**
 * Maven-agnostic seam that makes {@code kekrop:generate} (and {@code generate-test}) idempotent across repeated runs in the same
 * working directory, without an intervening {@code clean}.
 * <p>
 * <b>The problem.</b> A handler rewrites a class in place (e.g. adds a member). A second run in the
 * same working directory sees {@code target/classes} already carrying the FIRST run's output, not the
 * compiler's original bytes — so a handler that is not itself idempotent either fails loudly (a
 * reserved-name collision against a member it generated itself) or, worse, silently miscompounds (e.g.
 * wraps an already-wrapped body a second time).
 * <p>
 * <b>The fix.</b> Next to the compiled output this store keeps a copy of every class file this plugin
 * ever rewrote, exactly as the compiler produced it, and restores that copy before each run. After
 * restoring, {@code target/classes} is always equivalent to a build right after {@code clean} — no
 * "already processed, skip it" heuristic is needed, and no build ever fails because of a partial
 * recompilation.
 * <p>
 * Layout, both under {@code target/kekrop} (removed by {@code mvn clean}, never under
 * {@code target/classes}, so nothing this store writes can reach the packaged jar):
 * <ul>
 *   <li>{@code target/kekrop/pristine/<relative class path>} — the pre-generation bytes of each
 *       rewritten class;</li>
 *   <li>{@code target/kekrop/pristine-index.properties} — for every rewritten class, the SHA-256 hash of
 *       the bytes a run writes into {@code target/classes}, plus a format-version marker.</li>
 * </ul>
 * <p>
 * <b>A run that stops part-way.</b> Before the engine writes a class file, {@link #beforeWrite} appends
 * the hash of the new bytes to the index ({@code written.<hash>=<path>}), and every file this store or
 * the engine replaces is replaced in one step. So a class file always holds the compiler's original (it
 * equals the pristine copy), bytes the index names (this plugin's output) or something compiled since.
 * <p>
 * A single run around this store is two calls bracketing the engine call, plus {@link #beforeWrite} from
 * the engine's {@link org.kekrop.engine.WriteListener}:
 * {@link #beforeGenerate} (restore + snapshot) runs immediately before it, {@link #afterGenerate}
 * (record + prune) runs immediately after — {@link KekropGenerationPipeline} wires the engine call between
 * them for both {@code generate} and {@code generate-test}.
 */
public final class PristineStore {

    /** Class-file extension this store scans for and manages; everything else under the output tree is ignored. */
    private static final String CLASS_SUFFIX = ".class";

    /**
     * The index's format-version key. Never collides with a class-file key: every real key ends in
     * {@link #CLASS_SUFFIX}, this one never does.
     */
    private static final String FORMAT_VERSION_KEY = "format.version";

    /** Current on-disk shape of the index. Bump this whenever that shape changes incompatibly. */
    private static final String FORMAT_VERSION = "2";

    /** The former shape: class rows only, no rows appended during a run. Still restored from. */
    private static final String FORMAT_VERSION_1 = "1";

    /** The key prefix of a row appended ahead of a write: the hash follows, the class path is the value. */
    private static final String WRITTEN_PREFIX = "written.";

    private static final String SHA_256_ALGORITHM = "SHA-256";

    /** The engine's bookkeeping folder beside the output directory (ENGINE-MANIFEST-5). */
    private static final String ENGINE_MANIFEST_DIRECTORY = "kekrop";

    private PristineStore() {
        // Stateless utility; not instantiable.
    }

    /**
     * Steps 1 (restore) and 2 (snapshot) of the mechanism — run once, immediately before the engine call.
     * <p>
     * <b>Restore.</b> For every index entry whose class file still exists in {@code outputDirectory}: if
     * the file's current hash is one of those recorded for it, it is this plugin's own untouched
     * output from a previous run — it is overwritten with the pristine copy. Any other hash means the
     * file is the compiler's original or was replaced since: the pristine copy is dropped, and the file is
     * treated as fresh. An entry whose class file no longer exists is dropped the
     * same way. An entry whose pristine copy is missing, when the class file DOES still match the
     * expected "our own untouched output" fingerprint, is a corrupted state this store cannot repair.
     * <p>
     * <b>The engine's own output (ENGINE-MANIFEST-2).</b> A class the engine itself generated is not the
     * compiler's output and never enters this mechanism. The engine's generated-output manifest (the
     * {@code kekrop/generated-outputs-<tag>.txt} file beside {@code outputDirectory}, ENGINE-MANIFEST-5) is
     * the source of truth: a file whose path the manifest names AND whose current hash equals the recorded
     * one is provably the engine's earlier output, is left out of the snapshot, and an index entry left for
     * it by an older plugin version is dropped together with its pristine copy. A manifest that is missing
     * or unreadable reads as empty (ENGINE-MANIFEST-6), which degrades to the original behaviour. One state
     * cannot be repaired: an index entry whose recorded hash is the manifest's own for that path, while the
     * file is neither the engine's output nor those recorded bytes but equals the stale pristine copy an
     * older plugin version restored. The file cannot be proven to be the engine's and may be the user's, so
     * it is never overwritten and the run fails with a message naming {@code mvn clean}.
     * <p>
     * <b>Snapshot.</b> After restoring, every other {@code .class} file now under {@code outputDirectory} —
     * i.e. exactly what the compiler produced, since restore just brought it back to that state — is
     * hashed and copied into {@code pristineDirectory}, keyed by its path relative to
     * {@code outputDirectory}. This is a full, unconditional copy of the module's own compiled classes:
     * {@link #afterGenerate} prunes back whichever of these turn out unchanged by the run.
     *
     * @param outputDirectory   the compiled-output root ({@code target/classes}), never {@code null}
     * @param pristineDirectory the pristine-copy store ({@code target/kekrop/pristine}), never
     *                          {@code null}; created on demand
     * @param indexFile         the index of previously rewritten classes
     *                          ({@code target/kekrop/pristine-index.properties}), never {@code null}; may
     *                          not yet exist (first run in this working directory)
     * @return the pre-generation SHA-256 hash (hex) of every {@code .class} file now under
     *         {@code outputDirectory}, keyed by its path relative to {@code outputDirectory} (always
     *         {@code /}-separated, regardless of platform); never {@code null}, possibly empty. Pass this
     *         map, unchanged, to the matching {@link #afterGenerate} call.
     * @throws PristineStoreException if the index names a class this plugin has not touched since (its
     *                                 hash still matches the recorded post-generation hash) but the
     *                                 matching pristine copy is missing, or if the index and the
     *                                 engine's manifest disagree beyond repair (the state described
     *                                 under "The engine's own output"); the message names
     *                                 {@code mvn clean} as the way out in the second case
     * @throws IOException             on any failure reading, writing, hashing or copying the class files,
     *                                 the pristine copies or the index
     */
    @NotNull
    public static Map<String, String> beforeGenerate(
            @NotNull Path outputDirectory, @NotNull Path pristineDirectory, @NotNull Path indexFile)
            throws IOException {
        // Before anything reads the output directory: what a killed run left of a staged file.
        FileReplacement.removeLeftovers(outputDirectory);
        Map<String, Set<String>> engineOutputs = readEngineManifest(outputDirectory);
        FileReplacement staging = stagingFor(indexFile);
        restore(outputDirectory, pristineDirectory, readIndex(indexFile), engineOutputs, staging);
        Map<String, String> hashes =
                snapshot(outputDirectory, pristineDirectory, engineOutputs, staging);
        // Every class is the compiler's again and copied, so nothing recorded is needed any more.
        if (Files.isRegularFile(indexFile)) {
            writeIndex(indexFile, Map.of());
        }
        return hashes;
    }

    /**
     * Records, before {@code file} is written during the engine run, the hash of the bytes about to be
     * written there, so that a later run can tell them from compiler output even if this run stops at any
     * point. Only a class of the snapshot that is about to change is recorded.
     *
     * @param outputDirectory     the compiled-output root, never {@code null}
     * @param indexFile           the index file to append to, never {@code null}
     * @param preGenerationHashes the map returned by the matching {@link #beforeGenerate} call, never
     *                            {@code null}
     * @param file                the file about to be written, never {@code null}
     * @param content             the bytes about to be written there, never {@code null}
     * @throws IOException if the index cannot be written
     */
    // The array is deliberately unannotated, see fact MAVEN-PLUGIN-QDOX-1.
    static void beforeWrite(
            @NotNull Path outputDirectory,
            @NotNull Path indexFile,
            @NotNull Map<String, String> preGenerationHashes,
            @NotNull Path file,
            byte[] content)
            throws IOException {
        if (!file.startsWith(outputDirectory)) {
            return;
        }
        String relativePath = relativize(outputDirectory, file);
        String preHash = preGenerationHashes.get(relativePath);
        if (preHash == null) {
            return;
        }
        String hash = sha256(content);
        if (hash.equals(preHash)) {
            return;
        }
        if (!Files.isRegularFile(indexFile)) {
            writeIndex(indexFile, Map.of());
        }
        // One whole line per row: a row cut off by a kill has no line end and is not read.
        Files.writeString(
                indexFile,
                WRITTEN_PREFIX + hash + "=" + escape(relativePath) + "\n",
                StandardCharsets.US_ASCII,
                StandardOpenOption.APPEND);
    }

    /**
     * Steps 3 (record) and 4 (prune) of the mechanism — run once, immediately after the engine call.
     * <p>
     * Re-hashes every {@code .class} file now under {@code outputDirectory}. For a file whose hash
     * changed since {@code preGenerationHashes} was taken, this run's rewrite is real: the pristine copy
     * {@link #beforeGenerate} already made is kept as-is, and the file's new (post-generation) hash is
     * recorded in the index so the {@code beforeGenerate} of the NEXT run can recognize and restore it.
     * For a file whose hash did not change, this run never touched it: its pristine copy is deleted
     * (nothing needs protecting) and it carries no index entry. A file with no pre-generation hash at all
     * (created new during this run rather than merely rewritten, e.g. a companion class a handler creates
     * through {@code Context#createClass}) has no compiler-original snapshot to protect it with either, so it is left outside the mechanism
     * entirely: never indexed, never restored.
     *
     * @param outputDirectory     the compiled-output root, never {@code null}
     * @param pristineDirectory   the pristine-copy store, never {@code null}
     * @param indexFile           the index file to (re)write, never {@code null}
     * @param preGenerationHashes the map returned by the matching {@link #beforeGenerate} call, never
     *                            {@code null}
     * @throws IOException on any failure reading, writing, hashing or deleting the class files, the
     *                     pristine copies or the index
     */
    public static void afterGenerate(
            @NotNull Path outputDirectory,
            @NotNull Path pristineDirectory,
            @NotNull Path indexFile,
            @NotNull Map<String, String> preGenerationHashes)
            throws IOException {
        Map<String, String> newIndex = new LinkedHashMap<>();
        List<Path> unused = new ArrayList<>();
        for (Path classFile : listClassFiles(outputDirectory)) {
            String relativePath = relativize(outputDirectory, classFile);
            String preHash = preGenerationHashes.get(relativePath);
            if (preHash == null) {
                // No pre-generation snapshot for this file: nothing to compare against, nothing to
                // protect it with. See the javadoc above.
                continue;
            }
            String postHash = sha256(classFile);
            Path pristineFile = pristineDirectory.resolve(relativePath);
            if (preHash.equals(postHash)) {
                // Unchanged by this run: the temporary pristine copy made by beforeGenerate is not
                // needed.
                unused.add(pristineFile);
            } else {
                // Changed by this run: keep the pristine copy already on disk, record the new
                // fingerprint.
                newIndex.put(relativePath, postHash);
            }
        }
        writeIndex(indexFile, newIndex);
        // Only now: until the index is replaced, a row may still name one of these copies.
        for (Path pristineFile : unused) {
            deleteCopy(pristineFile);
        }
    }

    /**
     * Restores every class this plugin's own untouched output can be recognized for, and drops every
     * index entry that no longer applies (see {@link #beforeGenerate}'s javadoc for the full decision
     * table).
     */
    private static void restore(
            @NotNull Path outputDirectory,
            @NotNull Path pristineDirectory,
            @NotNull Map<String, Set<String>> index,
            @NotNull Map<String, Set<String>> engineOutputs,
            @NotNull FileReplacement staging)
            throws IOException {
        for (Map.Entry<String, Set<String>> entry : index.entrySet()) {
            String relativePath = entry.getKey();
            Set<String> recordedHashes = entry.getValue();
            Path classFile = outputDirectory.resolve(relativePath);
            Path pristineFile = pristineDirectory.resolve(relativePath);
            Set<String> manifestHashes = engineOutputs.get(relativePath);
            if (manifestHashes != null && Files.isRegularFile(classFile)) {
                if (manifestHashes.contains(sha256(classFile))) {
                    // A tree an older plugin version broke: it took the engine's own class for the
                    // compiler's and indexed it. The file is provably the engine's output, so the
                    // stale pristine copy must never be restored over it.
                    deleteCopy(pristineFile);
                    continue;
                }
                // Only one state is inconsistent beyond repair: the index row itself records the
                // engine's own output as a "rewrite" (the old plugin's signature) while the file is
                // neither the engine's output nor the recorded post-generation bytes, but exactly
                // the stale pristine bytes an older plugin version restored before the engine
                // refused them. It cannot be proven to be the engine's and may be the user's, so it
                // is neither overwritten nor excused. Every other row is self-consistent (the path
                // became a real source class a handler rewrote, or the compiler replaced the file)
                // and goes the ordinary way below.
                String current = sha256(classFile);
                if (!Collections.disjoint(recordedHashes, manifestHashes)
                        && !recordedHashes.contains(current)
                        && Files.isRegularFile(pristineFile)
                        && current.equals(sha256(pristineFile))) {
                    throw new PristineStoreException(
                            "Kekrop cannot prove that '"
                                    + classFile
                                    + "' is its own generated output: the pristine index names it, the "
                                    + "engine's generated-output manifest names it too, but its bytes are "
                                    + "the stale pristine copy an older plugin version restored. The "
                                    + "target/kekrop state is inconsistent. Run 'mvn clean' and rebuild.");
                }
            }
            if (!Files.isRegularFile(classFile)) {
                // The class no longer exists (removed source, renamed class, ...): drop the
                // pristine copy it protected, silently.
                deleteCopy(pristineFile);
                continue;
            }
            if (recordedHashes.contains(sha256(classFile))) {
                // Our own untouched output from a previous run: restore the pre-generation bytes.
                if (!Files.isRegularFile(pristineFile)) {
                    throw new PristineStoreException(
                            "Kekrop's pristine copy of '"
                                    + relativePath
                                    + "' is missing at '"
                                    + pristineFile
                                    + "', but '"
                                    + classFile
                                    + "' still carries this "
                                    + "plugin's own untouched output from a previous run (its hash matches "
                                    + "the recorded post-generation hash) - the target/kekrop state is "
                                    + "corrupted and cannot be safely repaired. Run 'mvn clean' and "
                                    + "rebuild.");
                }
                staging.replace(classFile, Files.readAllBytes(pristineFile));
            } else {
                // The compiler's original, or something that replaced it since: nothing to restore.
                deleteCopy(pristineFile);
            }
        }
    }

    /**
     * Hashes and copies every {@code .class} file currently under {@code outputDirectory} into
     * {@code pristineDirectory}, returning the hashes keyed the same way.
     */
    @NotNull
    private static Map<String, String> snapshot(
            @NotNull Path outputDirectory,
            @NotNull Path pristineDirectory,
            @NotNull Map<String, Set<String>> engineOutputs,
            @NotNull FileReplacement staging)
            throws IOException {
        Map<String, String> hashes = new LinkedHashMap<>();
        for (Path classFile : listClassFiles(outputDirectory)) {
            String relativePath = relativize(outputDirectory, classFile);
            byte[] content = Files.readAllBytes(classFile);
            String hash = sha256(content);
            if (engineOutputs.getOrDefault(relativePath, Set.of()).contains(hash)) {
                // The engine's own earlier output, not the compiler's: it has no compiler-original
                // state to protect. A path the manifest still names but that now holds different
                // bytes (a real source class took the name) is an ordinary compiled class.
                continue;
            }
            hashes.put(relativePath, hash);
            Path pristineFile = pristineDirectory.resolve(relativePath);
            makeWritable(pristineFile);
            // A copy the restore just read from already holds these bytes. Written as new content,
            // so the copy never takes over a read-only flag of the class file.
            if (!holds(pristineFile, content)) {
                staging.replace(pristineFile, content);
            }
        }
        return Map.copyOf(hashes);
    }

    /**
     * Reads the engine's generated-output manifest for {@code outputDirectory} (path to SHA-256 hexes), or
     * an empty map when it is missing or unreadable (ENGINE-MANIFEST-6). The engine's manifest class is
     * package-private to another module, so this reads the documented on-disk shape: the file is
     * {@code kekrop/generated-outputs-<tag>.txt} beside {@code outputDirectory}, the tag being the first
     * 16 hex digits of the SHA-256 of its normalized absolute path (ENGINE-MANIFEST-13), one
     * {@code <path> <hash>} line per entry, split on the last space (ENGINE-MANIFEST-5).
     */
    @NotNull
    private static Map<String, Set<String>> readEngineManifest(@NotNull Path outputDirectory) {
        String tag =
                HexFormat.of()
                        .formatHex(
                                newDigest()
                                        .digest(
                                                outputDirectory
                                                        .toAbsolutePath()
                                                        .normalize()
                                                        .toString()
                                                        .getBytes(StandardCharsets.UTF_8)))
                        .substring(0, 16);
        Path manifestFile =
                outputDirectory
                        .resolveSibling(ENGINE_MANIFEST_DIRECTORY)
                        .resolve("generated-outputs-" + tag + ".txt");
        if (!Files.isRegularFile(manifestFile)) {
            return Map.of();
        }
        try {
            Map<String, Set<String>> entries = new LinkedHashMap<>();
            byte[] content = Files.readAllBytes(manifestFile);
            // As the engine reads it: what follows the last line end broke off, perhaps inside a
            // character.
            int length = content.length;
            while (length > 0 && content[length - 1] != '\n') {
                length--;
            }
            for (String line : new String(content, 0, length, StandardCharsets.UTF_8).split("\n")) {
                String trimmed = line.trim();
                int separator = trimmed.lastIndexOf(' ');
                if (separator <= 0 || separator == trimmed.length() - 1) {
                    continue;
                }
                entries.computeIfAbsent(
                                trimmed.substring(0, separator), key -> new LinkedHashSet<>())
                        .add(trimmed.substring(separator + 1));
            }
            return entries;
        } catch (IOException e) {
            // Bookkeeping only ever widens what a run tolerates: unreadable reads as empty.
            return Map.of();
        }
    }

    /**
     * Lists every {@code .class} file under {@code root}, in a deterministic order. Returns an empty list
     * when {@code root} does not exist (nothing has been compiled yet).
     */
    @NotNull
    private static List<Path> listClassFiles(@NotNull Path root) throws IOException {
        if (!Files.isDirectory(root)) {
            return List.of();
        }
        try (Stream<Path> walk = Files.walk(root)) {
            return walk.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(CLASS_SUFFIX))
                    .sorted(Comparator.comparing(Path::toString))
                    .toList();
        }
    }

    /** {@code file}'s path relative to {@code root}, always {@code /}-separated regardless of platform. */
    @NotNull
    private static String relativize(@NotNull Path root, @NotNull Path file) {
        return root.relativize(file).toString().replace(java.io.File.separatorChar, '/');
    }

    /** The lower-case hex SHA-256 digest of {@code file}'s full contents. Package-private: reused by the test. */
    @NotNull
    static String sha256(@NotNull Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            return sha256(in.readAllBytes());
        }
    }

    @NotNull
    private static String sha256(byte[] content) {
        return HexFormat.of().formatHex(newDigest().digest(content));
    }

    /** Where replaced files are staged: beside the index, under {@code target/kekrop}. */
    @NotNull
    private static FileReplacement stagingFor(@NotNull Path indexFile) {
        return new FileReplacement(indexFile.toAbsolutePath().getParent());
    }

    private static boolean holds(@NotNull Path file, byte[] content) throws IOException {
        return Files.isRegularFile(file) && Arrays.equals(content, Files.readAllBytes(file));
    }

    // A flag that cannot be cleared shows at the write or delete that follows, with its cause.
    @SuppressWarnings("ResultOfMethodCallIgnored")
    private static void makeWritable(@NotNull Path pristineFile) {
        // An older plugin version copied a class file's read-only flag along; the copy is ours.
        if (Files.isRegularFile(pristineFile) && !Files.isWritable(pristineFile)) {
            pristineFile.toFile().setWritable(true);
        }
    }

    private static void deleteCopy(@NotNull Path pristineFile) throws IOException {
        makeWritable(pristineFile);
        Files.deleteIfExists(pristineFile);
    }

    @NotNull
    private static MessageDigest newDigest() {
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
        return digest;
    }

    /**
     * Reads the index: per class path, every hash this plugin recorded as its own output. An empty map if
     * {@code indexFile} does not exist yet (first run) or carries no known format-version marker (treated
     * as a clean slate, never a failure: the next run simply re-snapshots everything as fresh).
     */
    @NotNull
    private static Map<String, Set<String>> readIndex(@NotNull Path indexFile) throws IOException {
        if (!Files.isRegularFile(indexFile)) {
            return Map.of();
        }
        byte[] content = Files.readAllBytes(indexFile);
        // What follows the last line end is a row a killed run did not finish, so its write never
        // started.
        int length = content.length;
        while (length > 0 && content[length - 1] != '\n') {
            length--;
        }
        Properties properties = new Properties();
        properties.load(new ByteArrayInputStream(content, 0, length));
        String version = properties.getProperty(FORMAT_VERSION_KEY);
        if (!FORMAT_VERSION.equals(version) && !FORMAT_VERSION_1.equals(version)) {
            return Map.of();
        }
        Map<String, Set<String>> index = new LinkedHashMap<>();
        for (String key : properties.stringPropertyNames()) {
            if (FORMAT_VERSION_KEY.equals(key)) {
                continue;
            }
            boolean appended = key.startsWith(WRITTEN_PREFIX) && !key.endsWith(CLASS_SUFFIX);
            String path = appended ? properties.getProperty(key) : key;
            String hash =
                    appended ? key.substring(WRITTEN_PREFIX.length()) : properties.getProperty(key);
            index.computeIfAbsent(path, k -> new LinkedHashSet<>()).add(hash);
        }
        return index;
    }

    /** A properties value in the ASCII form {@link Properties#load(InputStream)} reads. */
    @NotNull
    private static String escape(@NotNull String value) {
        StringBuilder escaped = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\\') {
                escaped.append("\\\\");
            } else if (c < 0x20 || c > 0x7e || (c == ' ' && i == 0)) {
                escaped.append("\\u").append(HexFormat.of().toHexDigits(c));
            } else {
                escaped.append(c);
            }
        }
        return escaped.toString();
    }

    /** Replaces {@code indexFile} with {@code index}, stamped with the current {@link #FORMAT_VERSION}. */
    private static void writeIndex(@NotNull Path indexFile, @NotNull Map<String, String> index)
            throws IOException {
        Properties properties = new Properties();
        properties.setProperty(FORMAT_VERSION_KEY, FORMAT_VERSION);
        for (Map.Entry<String, String> entry : index.entrySet()) {
            properties.setProperty(entry.getKey(), entry.getValue());
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        properties.store(
                out,
                "Kekrop pristine-copy index - managed by the plugin; delete via "
                        + "'mvn clean', do not edit by hand.");
        stagingFor(indexFile).replace(indexFile, out.toByteArray());
    }
}
