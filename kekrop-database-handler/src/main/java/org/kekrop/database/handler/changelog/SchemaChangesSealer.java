package org.kekrop.database.handler.changelog;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.engine.ReleaseActionContext;
import org.yaml.snakeyaml.Yaml;

/**
 * The actual sealing logic {@link SchemaChangesSealAction} dispatches to: for
 * every {@code kekrop/schema-changes/<database name>/} directory found under a project's own resources
 * tree, turns {@code current.yaml} into {@code v<version>.yaml}.
 * <p>
 * <p>Shared parser and oracle: {@code DATABASE-HANDLER-SEAL-2}.
 * <p>
 * <p>The current model: {@code DATABASE-HANDLER-SEAL-3}.
 * <p>
 * <p>Refusals and write order: {@code DATABASE-HANDLER-SEAL-5}, {@code DATABASE-HANDLER-SEAL-6}.
 */
final class SchemaChangesSealer {

    private static final String SNAPSHOT_SUFFIX = "-SNAPSHOT";
    private static final String SCHEMA_CHANGES_DIRECTORY_NAME = "kekrop/schema-changes";
    private static final String CURRENT_FILE_NAME = "current.yaml";
    private static final String EMPTY_CURRENT_YAML = "[]\n";

    private SchemaChangesSealer() {}

    /**
     * Seals every database's own pending {@code current.yaml} into a new {@code v<version>.yaml} release.
     *
     * @param context this release action's own inputs, never {@code null}
     * @throws KekropDatabaseException refusing (nothing written) when {@link
     *                                 ReleaseActionContext#projectVersion()} is a {@code -SNAPSHOT}, when
     *                                 any database's own target release file already exists, or when {@link
     *                                 ForgottenEntryOracle#evaluate} finds a destructive difference for any
     *                                 database; also thrown (nothing written, same as a refusal) when a
     *                                 database's own schema-changes tree fails validation, or its
     *                                 current-model artifact is missing/unreadable/malformed
     */
    static void seal(@NotNull ReleaseActionContext context) {
        String version = context.projectVersion();
        if (version.endsWith(SNAPSHOT_SUFFIX)) {
            throw new KekropDatabaseException(
                    "kekrop:seal-schema-changes refuses to seal a -SNAPSHOT version ('"
                            + version
                            + "') — set a release version (e.g. via a release-preparation step) before "
                            + "sealing; nothing written");
        }

        Path resourcesDir = context.resourcesDir();
        List<ChangeLogYamlDatabase> databases =
                SchemaChangeLogGenerator.parseAndValidateAll(
                        ChangeLogSource.ofDirectory(resourcesDir));
        if (databases.isEmpty()) {
            return;
        }

        String releaseId = "v" + version;
        String releaseFileName = releaseId + ".yaml";
        Path schemaChangesRoot = resourcesDir.resolve(nativePath(SCHEMA_CHANGES_DIRECTORY_NAME));

        // Phase 1: every target file must be genuinely absent — collected across ALL databases
        // before
        // anything else is even read, so a refusal here never depends on read order.
        Map<String, Path> targetFiles = new LinkedHashMap<>();
        List<String> alreadyExistsProblems = new ArrayList<>();
        for (ChangeLogYamlDatabase database : databases) {
            Path targetFile = schemaChangesRoot.resolve(database.name()).resolve(releaseFileName);
            if (Files.exists(targetFile)) {
                alreadyExistsProblems.add(
                        "database '"
                                + database.name()
                                + "': target release file '"
                                + targetFile
                                + "' already exists");
            } else {
                targetFiles.put(database.name(), targetFile);
            }
        }
        if (!alreadyExistsProblems.isEmpty()) {
            throw new KekropDatabaseException(refusalMessage(releaseId, alreadyExistsProblems));
        }

        // Phase 2: read each database's current model and re-run the check against it — refuses
        // (nothing written) on a red database, or a missing/unreadable/malformed current-model
        // artifact.
        Map<String, Map<String, SnapshotTable>> currentModels = new LinkedHashMap<>();
        for (ChangeLogYamlDatabase database : databases) {
            Map<String, SnapshotTable> currentModel =
                    readCurrentModel(context.projectBaseDir(), database.name());
            currentModels.put(database.name(), currentModel);
            ForgottenEntryOracle.evaluate(database, currentModel);
        }

        // Phase 3: compute every database's own new release content — still nothing written yet.
        Map<String, byte[]> releaseContents = new LinkedHashMap<>();
        for (ChangeLogYamlDatabase database : databases) {
            Path dbDir = schemaChangesRoot.resolve(database.name());
            releaseContents.put(
                    database.name(),
                    buildReleaseFileContent(
                            database,
                            readRawCurrentEntries(dbDir),
                            currentModels.get(database.name())));
        }

        // Phase 4: only now, write — one release file plus one emptied current.yaml per database.
        for (ChangeLogYamlDatabase database : databases) {
            Path dbDir = schemaChangesRoot.resolve(database.name());
            try {
                Files.createDirectories(dbDir);
                Files.write(targetFiles.get(database.name()), releaseContents.get(database.name()));
                Files.writeString(
                        dbDir.resolve(CURRENT_FILE_NAME),
                        EMPTY_CURRENT_YAML,
                        StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new KekropDatabaseException(
                        "kekrop:seal-schema-changes failed while writing the sealed "
                                + "release for database '"
                                + database.name()
                                + "' at '"
                                + dbDir
                                + "' — the schema-changes "
                                + "tree may now be left partially written across databases; inspect it by hand before "
                                + "retrying",
                        e);
            }
        }
    }

    @NotNull
    private static String refusalMessage(
            @NotNull String releaseId, @NotNull List<String> problems) {
        return "kekrop:seal-schema-changes refuses to seal "
                + releaseId
                + " — nothing written:\n  - "
                + String.join("\n  - ", problems);
    }

    /**
     * Builds one database's own new {@code v<version>.yaml} content: {@code after} = {@link
     * ChangeLogYamlDatabase#heads} (every release this database's tree does not already name as a
     * parent), {@code entries} = {@code current.yaml}'s own RAW parsed entries (verbatim — never
     * reconstructed from the domain {@link ChangeLogYamlEntry} objects, so the sealed file's content is
     * byte-for-byte what {@code current.yaml} declared), {@code snapshot} = {@code currentModel} rendered
     * via {@link SchemaChangeLogParser#renderSnapshotYaml} — the-checked current model IS "the WHOLE
     * schema once this release's own entries have applied" the moment {@link ForgottenEntryOracle#evaluate}
     * has already confirmed there is no unexplained destructive difference between the two. {@code
     * checksum} is computed the identical way {@link SchemaChangeLogParser} itself verifies one on read
     * (over the canonical {@code after}/{@code entries}/{@code snapshot} subtree), so a freshly-sealed file
     * passes that same verification the very next time anything parses it.
     */
    private static byte @NotNull [] buildReleaseFileContent(
            @NotNull ChangeLogYamlDatabase database,
            @NotNull List<?> rawCurrentEntries,
            @NotNull Map<String, SnapshotTable> currentModel) {
        List<String> after = database.heads();
        Map<String, Object> snapshotNode = SchemaChangeLogParser.renderSnapshotYaml(currentModel);

        Map<String, Object> canonicalPayload = new LinkedHashMap<>();
        canonicalPayload.put("after", after);
        canonicalPayload.put("entries", rawCurrentEntries);
        canonicalPayload.put("snapshot", snapshotNode);
        String checksum = CanonicalJson.sha256Hex(CanonicalJson.canonicalize(canonicalPayload));

        Map<String, Object> fileNode = new LinkedHashMap<>();
        fileNode.put("after", after);
        fileNode.put("checksum", checksum);
        fileNode.put("snapshot", snapshotNode);
        fileNode.put("entries", rawCurrentEntries);
        return new Yaml().dump(fileNode).getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Reads {@code target/kekrop/schema-changes/<database name>/current-model.yaml} — the STRUCTURED
     * current-model artifact {@link ForgottenEntryOracle} writes on every build ({@link
     * ForgottenEntryOracle#SNAPSHOT_DIRECTORY}/{@link ForgottenEntryOracle#STRUCTURED_SNAPSHOT_FILE_NAME},
     * this class's own documented "standard {@code target/} layout" assumption, see this class's own
     * Javadoc) — and parses it back via {@link SchemaChangeLogParser#parseSnapshot}, the SAME reader that
     * shape's own writer ({@link SchemaChangeLogParser#renderSnapshotYaml}) is paired with.
     *
     * @throws KekropDatabaseException naming the expected path and the fix when the artifact is absent (no
     *                                 prior build reached it yet), or naming the read/parse failure when it
     *                                 exists but cannot be read or does not parse as the expected shape
     */
    @NotNull
    private static Map<String, SnapshotTable> readCurrentModel(
            @NotNull Path projectBaseDir, @NotNull String databaseName) {
        Path artifact =
                projectBaseDir
                        .resolve("target")
                        .resolve("kekrop")
                        .resolve(ForgottenEntryOracle.SNAPSHOT_DIRECTORY)
                        .resolve(databaseName)
                        .resolve(ForgottenEntryOracle.STRUCTURED_SNAPSHOT_FILE_NAME);
        if (!Files.isRegularFile(artifact)) {
            throw new KekropDatabaseException(
                    "kekrop:seal-schema-changes could not find the current-model "
                            + "snapshot for database '"
                            + databaseName
                            + "' at '"
                            + artifact
                            + "' — run a build that "
                            + "reaches at least 'process-classes' (an ordinary 'mvn compile' suffices) before sealing, "
                            + "so the current model is available; nothing written");
        }

        byte[] bytes;
        try {
            bytes = Files.readAllBytes(artifact);
        } catch (IOException e) {
            throw new KekropDatabaseException(
                    "kekrop:seal-schema-changes failed to read the current-model "
                            + "snapshot for database '"
                            + databaseName
                            + "' at '"
                            + artifact
                            + "'",
                    e);
        }

        Object raw = new Yaml().load(new String(bytes, StandardCharsets.UTF_8));
        if (raw == null) {
            return Map.of();
        }
        if (!(raw instanceof Map<?, ?> node)) {
            throw new KekropDatabaseException(
                    "kekrop:seal-schema-changes: the current-model snapshot for "
                            + "database '"
                            + databaseName
                            + "' at '"
                            + artifact
                            + "' is not a YAML mapping — it may be "
                            + "corrupted; a clean build regenerates it");
        }

        List<String> violations = new ArrayList<>();
        Map<String, SnapshotTable> model =
                SchemaChangeLogParser.parseSnapshot(
                        node, "current-model snapshot '" + artifact + "'", violations);
        if (!violations.isEmpty()) {
            throw new KekropDatabaseException(
                    "kekrop:seal-schema-changes: the current-model snapshot for "
                            + "database '"
                            + databaseName
                            + "' at '"
                            + artifact
                            + "' is malformed:\n  - "
                            + String.join("\n  - ", violations));
        }
        return model;
    }

    /**
     * Reads {@code current.yaml}'s own top-level list, RAW (never through the domain {@link
     * ChangeLogYamlEntry} parse) — the exact value this class's own {@link #buildReleaseFileContent} embeds
     * verbatim as the sealed release's {@code entries:} field. An absent file is "no pending entries" —
     * {@code List.of()} — mirroring {@link SchemaChangeLogParser}'s own identical treatment.
     */
    @NotNull
    private static List<?> readRawCurrentEntries(@NotNull Path dbDir) {
        Path currentYaml = dbDir.resolve(CURRENT_FILE_NAME);
        if (!Files.isRegularFile(currentYaml)) {
            return List.of();
        }
        byte[] bytes;
        try {
            bytes = Files.readAllBytes(currentYaml);
        } catch (IOException e) {
            throw new KekropDatabaseException(
                    "kekrop:seal-schema-changes failed to read '" + currentYaml + "'", e);
        }
        Object raw = new Yaml().load(new String(bytes, StandardCharsets.UTF_8));
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list)) {
            // SchemaChangeLogGenerator#parseAndValidateAll (already run before this method is ever
            // reached)
            // would already have refused a current.yaml that is not a list — unreachable in
            // practice, kept
            // as a defensive fail-fast rather than trusting that invariant silently.
            throw new KekropDatabaseException(
                    "kekrop:seal-schema-changes: '"
                            + currentYaml
                            + "' must be a YAML list of entries");
        }
        return list;
    }

    @NotNull
    @SuppressWarnings("SameParameterValue")
    private static String nativePath(@NotNull String path) {
        return path.replace('/', java.io.File.separatorChar);
    }
}
