package org.kekrop.database.handler.changelog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.engine.ReleaseAction;
import org.kekrop.engine.ReleaseActionContext;
import org.yaml.snakeyaml.Yaml;

/**
 * The unit oracle for {@link SchemaChangesSealer#seal}, driven against a REAL
 * filesystem tree (never {@link FakeContext}): {@link SchemaChangesSealer} reads/writes the project's own
 * source resources tree via {@link ChangeLogSource#ofDirectory} and the release-time build artifact under
 * {@code target/kekrop/...} directly, since a release action runs outside any live
 * {@code org.kekrop.engine.KekropEngine} run and receives no {@code Context} at all — the identical
 * "real filesystem, real Yaml dump" fixture idiom {@code SchemaChangeLogGeneratorTest}/
 * {@code ForgottenEntryOracleTest} already established for {@link FakeContext} carries over here, one layer
 * down, against real files under a JUnit {@code @TempDir}.
 */
@DisplayName("SchemaChangesSealer.seal: current.yaml -> v<version>.yaml")
class SchemaChangesSealerTest {

    private static final Yaml YAML = new Yaml();

    // --- Sealing fixtures: straight line, merged heads, empty current.yaml ----------------

    // Pins DATABASE-HANDLER-SEAL-4.
    @Test
    @DisplayName(
            "a straight-line history (one prior head) seals: after=[v1], the additive current model is "
                    + "embedded as the snapshot, entries carried verbatim, current.yaml emptied")
    void straightLineSeals(@NotNull @TempDir Path projectDir) throws IOException {
        String db = "straightline";
        Path resourcesDir = sourceResourcesDir(projectDir);
        writeRelease(
                dbDir(resourcesDir, db),
                "v1.yaml",
                List.of(),
                List.of(),
                snapshot("kekrop_user", "id"));
        writeCurrent(
                dbDir(resourcesDir, db),
                List.of(
                        entry(
                                "add-score",
                                "add-column",
                                fields(
                                        "table",
                                        "kekrop_user",
                                        "column",
                                        fields("name", "score", "type", "LONG", "notNull", true),
                                        "fill",
                                        fields("constant", 0)))));
        // Additive-only current model (a new NOT NULL column with a fill, matching the pending
        // entry above)
        // — green under ForgottenEntryOracle#evaluate regardless of the entry, so this fixture
        // isolates what
        // THIS class is responsible for (heads/entries/snapshot/emptying), not's own diff rules.
        Map<String, SnapshotTable> currentModel =
                Map.of(
                        "kekrop_user",
                        table(
                                new ColumnShape("id", ColumnType.STRING, 255, -1, -1, false),
                                new ColumnShape("score", ColumnType.LONG, -1, -1, -1, true)));
        writeCurrentModelArtifact(projectDir, db, currentModel);

        SchemaChangesSealer.seal(new ReleaseActionContext(projectDir, resourcesDir, "1.0.0"));

        Path sealedFile = dbDir(resourcesDir, db).resolve("v1.0.0.yaml");
        assertThat(sealedFile).exists();
        Map<?, ?> sealed = readYamlMap(sealedFile);
        assertThat(stringList(sealed, "after")).containsExactly("v1");
        assertThat((List<?>) sealed.get("entries")).hasSize(1);
        assertThat(dbDir(resourcesDir, db).resolve("current.yaml"))
                .content(StandardCharsets.UTF_8)
                .isEqualTo("[]\n");
        // The whole resulting tree still parses and validates cleanly, and its own head is now
        // v1.0.0 —
        // an end-to-end proof the checksum/shape this class wrote is exactly as valid as a
        // hand-sealed one.
        List<ChangeLogYamlDatabase> reparsed =
                SchemaChangeLogGenerator.parseAndValidateAll(
                        ChangeLogSource.ofDirectory(resourcesDir));
        assertThat(reparsed).hasSize(1);
        assertThat(reparsed.getFirst().heads()).containsExactly("v1.0.0");
    }

    // Pins DATABASE-HANDLER-SEAL-4.
    @Test
    @DisplayName("two independent prior heads seal into one release naming BOTH as 'after', sorted")
    void mergedHeadsSeal(@NotNull @TempDir Path projectDir) throws IOException {
        String db = "merged";
        Path resourcesDir = sourceResourcesDir(projectDir);
        // Two releases, neither naming the other —'s own "two heads" shape.
        writeRelease(
                dbDir(resourcesDir, db),
                "v2.yaml",
                List.of(),
                List.of(),
                snapshot("kekrop_user", "id"));
        writeRelease(
                dbDir(resourcesDir, db),
                "v1a.yaml",
                List.of(),
                List.of(),
                snapshot("kekrop_user", "id"));
        writeCurrent(dbDir(resourcesDir, db), List.of());
        Map<String, SnapshotTable> currentModel =
                Map.of(
                        "kekrop_user",
                        table(new ColumnShape("id", ColumnType.STRING, 255, -1, -1, false)));
        writeCurrentModelArtifact(projectDir, db, currentModel);

        SchemaChangesSealer.seal(new ReleaseActionContext(projectDir, resourcesDir, "2.0.0"));

        Map<?, ?> sealed = readYamlMap(dbDir(resourcesDir, db).resolve("v2.0.0.yaml"));
        // heads() sorts lexicographically — v1a before v2.
        assertThat(stringList(sealed, "after")).containsExactly("v1a", "v2");
    }

    // Pins DATABASE-HANDLER-SEAL-4.
    @Test
    @DisplayName(
            "a database with no sealed release yet still seals an empty current.yaml — after=[], "
                    + "the resulting release IS the database's first DAG node")
    void emptyCurrentYamlWithNoPriorReleaseStillSeals(@NotNull @TempDir Path projectDir)
            throws IOException {
        String db = "fresh";
        Path resourcesDir = sourceResourcesDir(projectDir);
        writeCurrent(dbDir(resourcesDir, db), List.of());
        writeCurrentModelArtifact(projectDir, db, Map.of());

        SchemaChangesSealer.seal(new ReleaseActionContext(projectDir, resourcesDir, "0.1.0"));

        Path sealedFile = dbDir(resourcesDir, db).resolve("v0.1.0.yaml");
        assertThat(sealedFile).exists();
        Map<?, ?> sealed = readYamlMap(sealedFile);
        assertThat((List<?>) sealed.get("after")).isEmpty();
        assertThat((List<?>) sealed.get("entries")).isEmpty();
        assertThat(dbDir(resourcesDir, db).resolve("current.yaml"))
                .content(StandardCharsets.UTF_8)
                .isEqualTo("[]\n");
    }

    // Pins DATABASE-HANDLER-SEAL-2.
    @Test
    @DisplayName(
            "several independent databases under schema-changes/ all seal together in "
                    + "ONE call — not merely tolerated pairwise (already exercised by the all-or-nothing refusal "
                    + "fixture below), each gets its OWN correct v<version>.yaml and its OWN current.yaml emptied")
    void severalDatabasesSealTogetherInOneCall(@NotNull @TempDir Path projectDir)
            throws IOException {
        Path resourcesDir = sourceResourcesDir(projectDir);
        // Three databases, deliberately different shapes: one fresh (no prior release), one with a
        // single
        // straight-line prior release, one with two merged heads — the same three shapes as the
        // dedicated single-database tests above, now asserted to seal correctly SIDE BY SIDE.
        writeCurrent(dbDir(resourcesDir, "alpha"), List.of());
        writeCurrentModelArtifact(projectDir, "alpha", Map.of());

        writeRelease(
                dbDir(resourcesDir, "beta"),
                "v1.yaml",
                List.of(),
                List.of(),
                snapshot("kekrop_user", "id"));
        writeCurrent(dbDir(resourcesDir, "beta"), List.of());
        writeCurrentModelArtifact(
                projectDir,
                "beta",
                Map.of(
                        "kekrop_user",
                        table(new ColumnShape("id", ColumnType.STRING, 255, -1, -1, false))));

        writeRelease(
                dbDir(resourcesDir, "gamma"),
                "v2.yaml",
                List.of(),
                List.of(),
                snapshot("kekrop_order", "id"));
        writeRelease(
                dbDir(resourcesDir, "gamma"),
                "v1a.yaml",
                List.of(),
                List.of(),
                snapshot("kekrop_order", "id"));
        writeCurrent(dbDir(resourcesDir, "gamma"), List.of());
        writeCurrentModelArtifact(
                projectDir,
                "gamma",
                Map.of(
                        "kekrop_order",
                        table(new ColumnShape("id", ColumnType.STRING, 255, -1, -1, false))));

        SchemaChangesSealer.seal(new ReleaseActionContext(projectDir, resourcesDir, "3.0.0"));

        Map<?, ?> alphaSealed = readYamlMap(dbDir(resourcesDir, "alpha").resolve("v3.0.0.yaml"));
        assertThat((List<?>) alphaSealed.get("after")).isEmpty();

        Map<?, ?> betaSealed = readYamlMap(dbDir(resourcesDir, "beta").resolve("v3.0.0.yaml"));
        assertThat(stringList(betaSealed, "after")).containsExactly("v1");

        Map<?, ?> gammaSealed = readYamlMap(dbDir(resourcesDir, "gamma").resolve("v3.0.0.yaml"));
        assertThat(stringList(gammaSealed, "after")).containsExactly("v1a", "v2");

        for (String db : List.of("alpha", "beta", "gamma")) {
            assertThat(dbDir(resourcesDir, db).resolve("current.yaml"))
                    .content(StandardCharsets.UTF_8)
                    .isEqualTo("[]\n");
        }
    }

    // --- Refusal fixtures: existing file, SNAPSHOT version, red check -----------------

    // Pins DATABASE-HANDLER-SEAL-5, DATABASE-HANDLER-SEAL-6.
    @Test
    @DisplayName(
            "refuses when the target release file already exists — nothing written, for ANY database, "
                    + "even one that would otherwise seal cleanly")
    void refusesWhenTargetFileAlreadyExists(@NotNull @TempDir Path projectDir) throws IOException {
        Path resourcesDir = sourceResourcesDir(projectDir);
        // 'colliding' already has v1.0.0.yaml on disk; 'clean' would otherwise seal without issue.
        writeRelease(
                dbDir(resourcesDir, "colliding"),
                "v1.0.0.yaml",
                List.of(),
                List.of(),
                snapshot("kekrop_user", "id"));
        writeCurrent(dbDir(resourcesDir, "colliding"), List.of());
        writeCurrentModelArtifact(
                projectDir,
                "colliding",
                Map.of(
                        "kekrop_user",
                        table(new ColumnShape("id", ColumnType.STRING, 255, -1, -1, false))));

        writeCurrent(dbDir(resourcesDir, "clean"), List.of());
        writeCurrentModelArtifact(projectDir, "clean", Map.of());

        assertThatThrownBy(() ->
                        SchemaChangesSealer.seal(
                                new ReleaseActionContext(projectDir, resourcesDir, "1.0.0")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("colliding")
                .hasMessageContaining("already exists");
        // Nothing was written for the OTHER (otherwise-clean) database either — an all-or-nothing
        // refusal.
        assertThat(dbDir(resourcesDir, "clean").resolve("v1.0.0.yaml")).doesNotExist();
    }

    // Pins DATABASE-HANDLER-SEAL-5.
    @Test
    @DisplayName(
            "refuses a -SNAPSHOT version immediately — before even reading the schema-changes tree")
    void refusesSnapshotVersion(@NotNull @TempDir Path projectDir) {
        Path resourcesDir = sourceResourcesDir(projectDir);
        // No schema-changes tree and no current-model artifact set up at all: if this reached any
        // read at
        // all, it would fail for a DIFFERENT reason. The refusal below must be the version check
        // alone.
        assertThatThrownBy(() ->
                        SchemaChangesSealer.seal(
                                new ReleaseActionContext(
                                        projectDir, resourcesDir, "1.0.0-SNAPSHOT")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("-SNAPSHOT")
                .hasMessageContaining("nothing written");
    }

    // Pins DATABASE-HANDLER-SEAL-5.
    @Test
    @DisplayName(
            "refuses when the forgotten-entry check is red — an unexplained destructive difference "
                    + "with no covering entry — nothing written")
    void refusesOnRedForgottenEntryCheck(@NotNull @TempDir Path projectDir) throws IOException {
        String db = "red";
        Path resourcesDir = sourceResourcesDir(projectDir);
        writeRelease(
                dbDir(resourcesDir, db),
                "v1.yaml",
                List.of(),
                List.of(),
                snapshot("kekrop_user", "old_name"));
        writeCurrent(dbDir(resourcesDir, db), List.of());
        // The current model renamed 'old_name' to 'new_name' with NO covering entry — a forgotten
        // rename,
        // red under ForgottenEntryOracle#evaluate.
        writeCurrentModelArtifact(
                projectDir,
                db,
                Map.of(
                        "kekrop_user",
                        table(new ColumnShape("new_name", ColumnType.STRING, 255, -1, -1, false))));

        assertThatThrownBy(() ->
                        SchemaChangesSealer.seal(
                                new ReleaseActionContext(projectDir, resourcesDir, "1.0.0")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("rename-column");
        assertThat(dbDir(resourcesDir, db).resolve("v1.0.0.yaml")).doesNotExist();
        assertThat(dbDir(resourcesDir, db).resolve("current.yaml"))
                .content(StandardCharsets.UTF_8)
                .isEqualTo(YAML.dump(List.of()));
    }

    // Pins DATABASE-HANDLER-SEAL-3.
    @Test
    @DisplayName(
            "refuses naming the expected path when the current-model build artifact is missing — the "
                    + "consumer never ran a build reaching process-classes before sealing")
    void refusesWhenCurrentModelArtifactIsMissing(@NotNull @TempDir Path projectDir)
            throws IOException {
        String db = "no-artifact";
        Path resourcesDir = sourceResourcesDir(projectDir);
        writeCurrent(dbDir(resourcesDir, db), List.of());
        // Deliberately no writeCurrentModelArtifact call: no prior build ever ran.

        assertThatThrownBy(() ->
                        SchemaChangesSealer.seal(
                                new ReleaseActionContext(projectDir, resourcesDir, "1.0.0")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(db)
                .hasMessageContaining("process-classes");
        assertThat(dbDir(resourcesDir, db).resolve("v1.0.0.yaml")).doesNotExist();
    }

    // Pins DATABASE-HANDLER-SEAL-2.
    @Test
    @DisplayName(
            "no 'kekrop/schema-changes' directory at all is a no-op — nothing written, no exception")
    void noSchemaChangesDirectoryIsANoOp(@NotNull @TempDir Path projectDir) {
        Path resourcesDir = sourceResourcesDir(projectDir);

        assertThatCode(() ->
                        SchemaChangesSealer.seal(
                                new ReleaseActionContext(projectDir, resourcesDir, "1.0.0")))
                .doesNotThrowAnyException();
    }

    // --- closing the accept/refuse loop against a GENUINELY sealed file, never a hand- -----
    // --- crafted fixture — the sealed file that seal itself just wrote is the one's re-parse
    // either --
    // --- accepts (already proven above by every straight-line/merged-heads/empty-current test's
    // own -------
    // --- "reparsed" checksum-agreement round trip) or refuses, once it is edited afterward.
    // ----------------

    // Pins DATABASE-HANDLER-SEAL-4.
    @Test
    @DisplayName(
            "a file SchemaChangesSealer itself just sealed, edited afterward (content "
                    + "changed, the recorded checksum left untouched), is refused by the change-log generator's own re-parse — the same "
                    + "tamper-detection contract SchemaChangeLogGeneratorTest already proves against a HAND-CRAFTED "
                    + "fixture, now proven against the sealer's own real output")
    void sealedFileEditedAfterSealingIsRefusedOnReparse(@NotNull @TempDir Path projectDir)
            throws IOException {
        String db = "editcheck";
        Path resourcesDir = sourceResourcesDir(projectDir);
        writeCurrent(dbDir(resourcesDir, db), List.of());
        Map<String, SnapshotTable> currentModel =
                Map.of(
                        "kekrop_user",
                        table(new ColumnShape("id", ColumnType.STRING, 255, -1, -1, false)));
        writeCurrentModelArtifact(projectDir, db, currentModel);

        SchemaChangesSealer.seal(new ReleaseActionContext(projectDir, resourcesDir, "1.0.0"));
        Path sealedFile = dbDir(resourcesDir, db).resolve("v1.0.0.yaml");
        // Sanity check: the freshly-sealed file, UNEDITED, is accepted (checksum agreement) — the
        // negative
        // half below is meaningless without first confirming the positive half against this SAME
        // file.
        assertThatCode(() ->
                        SchemaChangeLogGenerator.parseAndValidateAll(
                                ChangeLogSource.ofDirectory(resourcesDir)))
                .doesNotThrowAnyException();

        // Edit the sealed release's own content — the table name inside its embedded snapshot —
        // WITHOUT
        // touching the recorded 'checksum:' line, mirroring the hand-built fixture,
        // but against the sealer's own genuine output rather than a hand-built one.
        String sealedText = Files.readString(sealedFile, StandardCharsets.UTF_8);
        assertThat(sealedText).contains("kekrop_user");
        String editedText = sealedText.replace("kekrop_user", "kekrop_user_edited");
        assertThat(editedText).isNotEqualTo(sealedText);
        Files.writeString(sealedFile, editedText, StandardCharsets.UTF_8);

        assertThatThrownBy(() ->
                        SchemaChangeLogGenerator.parseAndValidateAll(
                                ChangeLogSource.ofDirectory(resourcesDir)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("does not match its content")
                .hasMessageContaining("edited after it was sealed");
    }

    // --- facts the tests above pin only in part ------------------------------------

    // Pins DATABASE-HANDLER-SEAL-1.
    @Test
    @DisplayName(
            "SchemaChangesSealAction is found by ServiceLoader as a ReleaseAction and does nothing but run "
                    + "the sealer: it refuses a -SNAPSHOT version exactly like the sealer and seals a valid tree")
    void theSealActionIsAServiceLoaderDiscoveredBareDispatcherToTheSealer(
            @NotNull @TempDir Path projectDir) throws IOException {
        String db = "dispatch";
        Path resourcesDir = sourceResourcesDir(projectDir);
        writeCurrent(dbDir(resourcesDir, db), List.of());
        writeCurrentModelArtifact(
                projectDir,
                db,
                Map.of(
                        "kekrop_user",
                        table(new ColumnShape("id", ColumnType.STRING, 255, -1, -1, false))));

        List<ReleaseAction> discovered = new ArrayList<>();
        ServiceLoader.load(ReleaseAction.class, getClass().getClassLoader())
                .forEach(discovered::add);
        SchemaChangesSealAction action =
                discovered.stream()
                        .filter(SchemaChangesSealAction.class::isInstance)
                        .map(SchemaChangesSealAction.class::cast)
                        .findFirst()
                        .orElseThrow(() ->
                                new AssertionError(
                                        "no SchemaChangesSealAction among " + discovered));

        assertThatThrownBy(() ->
                        action.run(
                                new ReleaseActionContext(
                                        projectDir, resourcesDir, "1.0.0-SNAPSHOT")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("-SNAPSHOT")
                .hasMessageContaining("nothing written");
        action.run(new ReleaseActionContext(projectDir, resourcesDir, "1.0.0"));

        assertThat(dbDir(resourcesDir, db).resolve("v1.0.0.yaml")).exists();
    }

    // Pins DATABASE-HANDLER-SEAL-3.
    @Test
    @DisplayName(
            "a current-model artifact that is not a mapping, or whose snapshot is malformed, is a named "
                    + "failure with nothing written")
    void aNonMappingOrMalformedCurrentModelArtifactIsANamedFailure(
            @NotNull @TempDir Path projectDir) throws IOException {
        Path resourcesDir = sourceResourcesDir(projectDir);
        writeCurrent(dbDir(resourcesDir, "listy"), List.of());
        writeCurrent(dbDir(resourcesDir, "broken"), List.of());
        writeRawCurrentModelArtifact(projectDir, "listy", "- not\n- a mapping\n");
        writeRawCurrentModelArtifact(projectDir, "broken", "kekrop_user:\n  indexes: []\n");

        assertThatThrownBy(() ->
                        SchemaChangesSealer.seal(
                                new ReleaseActionContext(projectDir, resourcesDir, "1.0.0")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("database 'broken'")
                .hasMessageContaining("is malformed")
                .hasMessageContaining("missing required 'columns' list");
        Files.writeString(
                projectDir.resolve("target/kekrop/schema-changes/broken/current-model.yaml"),
                "{}\n");
        assertThatThrownBy(() ->
                        SchemaChangesSealer.seal(
                                new ReleaseActionContext(projectDir, resourcesDir, "1.0.0")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("database 'listy'")
                .hasMessageContaining("is not a YAML mapping");
        assertThat(dbDir(resourcesDir, "listy").resolve("v1.0.0.yaml")).doesNotExist();
        assertThat(dbDir(resourcesDir, "broken").resolve("v1.0.0.yaml")).doesNotExist();
    }

    // Pins DATABASE-HANDLER-SEAL-4.
    @Test
    @DisplayName(
            "the sealed entries are current.yaml's raw parsed entries verbatim, the snapshot is the "
                    + "rendered current model, and the recorded checksum is the one the parser recomputes")
    void sealedEntriesAreCurrentYamlsRawEntriesVerbatim(@NotNull @TempDir Path projectDir)
            throws IOException {
        String db = "verbatim";
        Path resourcesDir = sourceResourcesDir(projectDir);
        writeRelease(
                dbDir(resourcesDir, db),
                "v1.yaml",
                List.of(),
                List.of(),
                snapshot("kekrop_user", "id"));
        List<Map<String, Object>> pending =
                List.of(
                        entry(
                                "add-score",
                                "add-column",
                                fields(
                                        "table",
                                        "kekrop_user",
                                        "column",
                                        fields(
                                                "zeta", 1, "name", "score", "type", "LONG",
                                                "notNull", true),
                                        "fill",
                                        fields("constant", 0))),
                        entry(
                                "rename-id",
                                "rename-column",
                                fields("table", "kekrop_user", "from", "id", "to", "key")));
        writeCurrent(dbDir(resourcesDir, db), pending);
        Map<String, SnapshotTable> currentModel =
                Map.of(
                        "kekrop_user",
                        table(
                                new ColumnShape("key", ColumnType.STRING, 255, -1, -1, false),
                                new ColumnShape("score", ColumnType.LONG, -1, -1, -1, true)));
        writeCurrentModelArtifact(projectDir, db, currentModel);
        Object rawBefore =
                YAML.load(Files.readString(dbDir(resourcesDir, db).resolve("current.yaml")));

        SchemaChangesSealer.seal(new ReleaseActionContext(projectDir, resourcesDir, "2.0.0"));

        Map<?, ?> sealed = readYamlMap(dbDir(resourcesDir, db).resolve("v2.0.0.yaml"));
        assertThat(sealed.get("entries")).isEqualTo(rawBefore);
        assertThat(sealed.get("snapshot"))
                .isEqualTo(SchemaChangeLogParser.renderSnapshotYaml(currentModel));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("after", sealed.get("after"));
        payload.put("entries", sealed.get("entries"));
        payload.put("snapshot", sealed.get("snapshot"));
        assertThat(sealed.get("checksum"))
                .isEqualTo(CanonicalJson.sha256Hex(CanonicalJson.canonicalize(payload)));
    }

    // Pins DATABASE-HANDLER-SEAL-5, DATABASE-HANDLER-SEAL-6.
    @Test
    @DisplayName(
            "a database tree that fails the build-time validation refuses the whole seal, and a red "
                    + "database leaves a clean sibling database unwritten too")
    void anInvalidTreeOrARedDatabaseRefusesEverythingAndWritesNothing(
            @NotNull @TempDir Path projectDir) throws IOException {
        Path resourcesDir = sourceResourcesDir(projectDir);
        writeCurrent(dbDir(resourcesDir, "clean"), List.of());
        writeCurrentModelArtifact(projectDir, "clean", Map.of());
        writeCurrent(
                dbDir(resourcesDir, "invalid"),
                List.of(
                        entry("dup", "drop-table", fields("table", "kekrop_a")),
                        entry("dup", "drop-table", fields("table", "kekrop_b"))));
        writeCurrentModelArtifact(projectDir, "invalid", Map.of());

        assertThatThrownBy(() ->
                        SchemaChangesSealer.seal(
                                new ReleaseActionContext(projectDir, resourcesDir, "1.0.0")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("database 'invalid'")
                .hasMessageContaining("duplicate entry id 'dup'");
        assertThat(dbDir(resourcesDir, "clean").resolve("v1.0.0.yaml")).doesNotExist();
        assertThat(dbDir(resourcesDir, "invalid").resolve("v1.0.0.yaml")).doesNotExist();

        Path redResources = sourceResourcesDir(projectDir.resolve("second"));
        writeCurrent(dbDir(redResources, "aaa-clean"), List.of());
        writeCurrentModelArtifact(projectDir.resolve("second"), "aaa-clean", Map.of());
        writeRelease(
                dbDir(redResources, "zzz-red"),
                "v1.yaml",
                List.of(),
                List.of(),
                snapshot("kekrop_user", "old_name"));
        writeCurrent(dbDir(redResources, "zzz-red"), List.of());
        writeCurrentModelArtifact(
                projectDir.resolve("second"),
                "zzz-red",
                Map.of(
                        "kekrop_user",
                        table(new ColumnShape("new_name", ColumnType.STRING, 255, -1, -1, false))));

        assertThatThrownBy(() ->
                        SchemaChangesSealer.seal(
                                new ReleaseActionContext(
                                        projectDir.resolve("second"), redResources, "1.0.0")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("rename-column");
        assertThat(dbDir(redResources, "aaa-clean").resolve("v1.0.0.yaml"))
                .as(
                        "the clean database sorts first yet is not written once a later database is red")
                .doesNotExist();
    }

    // --- Fixture-building helpers: real files, real SnakeYAML dump, the identical checksum
    // convention ------

    private static void writeRawCurrentModelArtifact(
            @NotNull Path projectDir, @NotNull String db, @NotNull String content)
            throws IOException {
        Path artifact =
                projectDir
                        .resolve("target")
                        .resolve("kekrop")
                        .resolve("schema-changes")
                        .resolve(db)
                        .resolve("current-model.yaml");
        Files.createDirectories(artifact.getParent());
        Files.writeString(artifact, content, StandardCharsets.UTF_8);
    }

    @NotNull
    private static Path sourceResourcesDir(@NotNull Path projectDir) {
        return projectDir.resolve("src").resolve("main").resolve("resources");
    }

    @NotNull
    private static Path dbDir(@NotNull Path resourcesDir, @NotNull String db) {
        return resourcesDir.resolve("kekrop").resolve("schema-changes").resolve(db);
    }

    private static void writeRelease(
            @NotNull Path dbDir,
            @NotNull String fileName,
            @NotNull List<String> after,
            @NotNull List<Map<String, Object>> entries,
            @NotNull Map<String, Object> snapshot)
            throws IOException {
        Map<String, Object> canonicalPayload = new LinkedHashMap<>();
        canonicalPayload.put("after", after);
        canonicalPayload.put("entries", entries);
        canonicalPayload.put("snapshot", snapshot);
        String checksum = CanonicalJson.sha256Hex(CanonicalJson.canonicalize(canonicalPayload));

        Map<String, Object> full = new LinkedHashMap<>();
        full.put("after", after);
        full.put("checksum", checksum);
        full.put("snapshot", snapshot);
        full.put("entries", entries);

        Files.createDirectories(dbDir);
        Files.writeString(dbDir.resolve(fileName), YAML.dump(full), StandardCharsets.UTF_8);
    }

    private static void writeCurrent(
            @NotNull Path dbDir, @NotNull List<Map<String, Object>> entries) throws IOException {
        Files.createDirectories(dbDir);
        Files.writeString(
                dbDir.resolve("current.yaml"), YAML.dump(entries), StandardCharsets.UTF_8);
    }

    /**
     * Writes the STRUCTURED current-model build artifact {@link SchemaChangesSealer} reads back — the same
     * {@code target/kekrop/schema-changes/<db>/current-model.yaml} path {@code ForgottenEntryOracle} writes
     * on every real build, reproduced by hand here since this suite never runs a real engine.
     */
    private static void writeCurrentModelArtifact(
            @NotNull Path projectDir, @NotNull String db, @NotNull Map<String, SnapshotTable> model)
            throws IOException {
        Map<String, Object> node = SchemaChangeLogParser.renderSnapshotYaml(model);
        Path artifact =
                projectDir
                        .resolve("target")
                        .resolve("kekrop")
                        .resolve("schema-changes")
                        .resolve(db)
                        .resolve("current-model.yaml");
        Files.createDirectories(artifact.getParent());
        Files.writeString(artifact, YAML.dump(node), StandardCharsets.UTF_8);
    }

    @NotNull
    private static Map<?, ?> readYamlMap(@NotNull Path file) throws IOException {
        return YAML.load(Files.readString(file, StandardCharsets.UTF_8));
    }

    /** Reads a sealed release's own {@code String} list field (e.g. {@code after}) with a typed cast. */
    @NotNull
    @SuppressWarnings("unchecked")
    private static List<String> stringList(@NotNull Map<?, ?> node, @NotNull String key) {
        return (List<String>) node.get(key);
    }

    @NotNull
    private static SnapshotTable table(@NotNull ColumnShape... columns) {
        return new SnapshotTable(List.of(columns), List.of(), List.of());
    }

    @NotNull
    private static Map<String, Object> snapshot(@NotNull String table, @NotNull String... columns) {
        return SchemaChangeLogParser.renderSnapshotYaml(Map.of(table, table(columnsOf(columns))));
    }

    @NotNull
    private static ColumnShape[] columnsOf(@NotNull String... names) {
        ColumnShape[] shapes = new ColumnShape[names.length];
        for (int i = 0; i < names.length; i++) {
            shapes[i] = new ColumnShape(names[i], ColumnType.STRING, 255, -1, -1, false);
        }
        return shapes;
    }

    @NotNull
    private static Map<String, Object> entry(
            @NotNull String id,
            @NotNull String operationKey,
            @NotNull Map<String, Object> operationFields) {
        Map<String, Object> node = new LinkedHashMap<>();
        node.put("id", id);
        node.put(operationKey, operationFields);
        return node;
    }

    @NotNull
    private static Map<String, Object> fields(Object... keyValuePairs) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keyValuePairs.length; i += 2) {
            map.put((String) keyValuePairs[i], keyValuePairs[i + 1]);
        }
        return map;
    }
}
