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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.engine.ReleaseActionContext;
import org.yaml.snakeyaml.Yaml;

/**
 * The build-time side of a declared column collation in the change log: the YAML {@code collation} key of
 * a column shape (entry and release snapshot), its validation, the snapshot a release records, and what
 * the forgotten-entry oracle does with a collation difference.
 *
 * <p>Every check drives the public-by-package surface (the generator, the oracle, the snapshot reader and
 * writer, the sealing action) from YAML trees, so none of it depends on the shape of {@link ColumnShape}'s
 * constructor.
 */
@DisplayName("A declared collation in the change log's column shapes")
class ChangeLogCollationTest {

    private static final String ROOT = "kekrop/schema-changes";
    private static final Yaml YAML = new Yaml();

    // --- DATABASE-HANDLER-YAML-17: a collation on a non-text shape is a violation
    // -----------------

    // Pins DATABASE-HANDLER-YAML-17, DATABASE-HANDLER-YAML-5.
    @Test
    @DisplayName(
            "an add-column whose column is a LONG and declares a collation fails the build naming the "
                    + "entry, the column and the type")
    void addColumnCollationOnALongIsAViolation() {
        FakeContext ctx =
                contextWithEntry(
                        "addlong",
                        entry(
                                "add-score",
                                "add-column",
                                fields(
                                        "table",
                                        "kekrop_t",
                                        "column",
                                        fields("name", "score", "type", "LONG", "collation", "C"),
                                        "fill",
                                        fields("constant", 0))));

        assertThatThrownBy(() -> SchemaChangeLogGenerator.generateAll(ctx))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("entry 'add-score'")
                .hasMessageContaining("score")
                .hasMessageContaining("collation")
                .hasMessageContaining("LONG");
    }

    // Pins DATABASE-HANDLER-YAML-17, DATABASE-HANDLER-YAML-5.
    @Test
    @DisplayName(
            "a change-type whose to is a BOOL and declares a collation fails the build naming the entry, "
                    + "the column and the type")
    void changeTypeCollationOnABoolIsAViolation() {
        FakeContext ctx =
                contextWithEntry(
                        "changebool",
                        entry(
                                "flag-a",
                                "change-type",
                                fields(
                                        "table",
                                        "kekrop_t",
                                        "column",
                                        "a",
                                        "to",
                                        fields("type", "BOOL", "collation", "C"),
                                        "using",
                                        "a::boolean")));

        assertThatThrownBy(() -> SchemaChangeLogGenerator.generateAll(ctx))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("entry 'flag-a'")
                .hasMessageContaining("'a'")
                .hasMessageContaining("collation")
                .hasMessageContaining("BOOL");
    }

    // Pins DATABASE-HANDLER-YAML-17, DATABASE-HANDLER-YAML-5.
    @Test
    @DisplayName(
            "a java entry whose affects is an INT and declares a collation fails the build naming the "
                    + "entry, the column and the type")
    void javaAffectsCollationOnAnIntIsAViolation() {
        FakeContext ctx =
                contextWithEntry(
                        "javaint",
                        entry(
                                "java-points",
                                "java",
                                fields(
                                        "class",
                                        "com.acme.Migrate",
                                        "affects",
                                        fields(
                                                "table",
                                                "kekrop_t",
                                                "column",
                                                "a",
                                                "type",
                                                "INT",
                                                "collation",
                                                "C"))));

        assertThatThrownBy(() -> SchemaChangeLogGenerator.generateAll(ctx))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("entry 'java-points'")
                .hasMessageContaining("'a'")
                .hasMessageContaining("collation")
                .hasMessageContaining("INT");
    }

    // Pins DATABASE-HANDLER-YAML-17, DATABASE-HANDLER-YAML-8.
    @Test
    @DisplayName(
            "a release snapshot column that is a LONG and declares a collation fails the build naming "
                    + "the snapshot table, the column and the type")
    void snapshotCollationOnALongIsAViolation() {
        FakeContext ctx = new FakeContext();
        Map<String, Object> snapshot =
                snapshotOf("kekrop_t", column("a", "STRING", null), column("counter", "LONG", "C"));
        ctx.putResource(ROOT + "/snaplong/v1.yaml", releaseYaml(List.of(), List.of(), snapshot));

        assertThatThrownBy(() -> SchemaChangeLogGenerator.generateAll(ctx))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("snapshot table 'kekrop_t'")
                .hasMessageContaining("counter")
                .hasMessageContaining("collation")
                .hasMessageContaining("LONG");
    }

    // Pins DATABASE-HANDLER-YAML-17.
    @Test
    @DisplayName("a collation that is not a string is a violation")
    void aNonStringCollationIsAViolation() {
        FakeContext ctx =
                contextWithEntry(
                        "nonstring",
                        entry(
                                "add-label",
                                "add-column",
                                fields(
                                        "table",
                                        "kekrop_t",
                                        "column",
                                        fields("name", "label", "type", "STRING", "collation", 5),
                                        "fill",
                                        fields("constant", "x"))));

        assertThatThrownBy(() -> SchemaChangeLogGenerator.generateAll(ctx))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("entry 'add-label'")
                .hasMessageContaining("collation");
    }

    // Pins DATABASE-HANDLER-YAML-17.
    @Test
    @DisplayName("the violations of a collation are collected with the others, one message")
    void collationViolationsAreCollectedWithTheOtherViolations() {
        FakeContext ctx = new FakeContext();
        ctx.putResource(
                ROOT + "/collected/v1.yaml",
                releaseYaml(
                        List.of(), List.of(), snapshotOf("kekrop_t", column("a", "STRING", null))));
        ctx.putResource(
                ROOT + "/collected/current.yaml",
                currentYaml(
                        List.of(
                                entry(
                                        "bad-one",
                                        "add-column",
                                        fields(
                                                "table",
                                                "kekrop_t",
                                                "column",
                                                fields(
                                                        "name",
                                                        "n1",
                                                        "type",
                                                        "LONG",
                                                        "collation",
                                                        "C"),
                                                "fill",
                                                fields("constant", 0))),
                                entry(
                                        "bad-two",
                                        "add-column",
                                        fields(
                                                "table",
                                                "kekrop_t",
                                                "column",
                                                fields(
                                                        "name",
                                                        "n2",
                                                        "type",
                                                        "INT",
                                                        "collation",
                                                        "C"),
                                                "fill",
                                                fields("constant", 0))))));

        assertThatThrownBy(() -> SchemaChangeLogGenerator.generateAll(ctx))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("bad-one")
                .hasMessageContaining("bad-two");
    }

    // Pins DATABASE-HANDLER-YAML-17, DATABASE-HANDLER-YAML-6.
    @Test
    @DisplayName(
            "an empty or blank collation on a non-text column is read as none declared, never a violation")
    void anEmptyOrBlankCollationIsNeverAViolation() {
        FakeContext ctx =
                contextWithEntry(
                        "blank",
                        entry(
                                "add-n1",
                                "add-column",
                                fields(
                                        "table",
                                        "kekrop_t",
                                        "column",
                                        fields("name", "n1", "type", "LONG", "collation", ""),
                                        "fill",
                                        fields("constant", 0))),
                        entry(
                                "add-n2",
                                "add-column",
                                fields(
                                        "table",
                                        "kekrop_t",
                                        "column",
                                        fields("name", "n2", "type", "INT", "collation", "   "),
                                        "fill",
                                        fields("constant", 0))));

        assertThatCode(() -> SchemaChangeLogGenerator.generateAll(ctx)).doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-YAML-6, DATABASE-HANDLER-YAML-17.
    @Test
    @DisplayName(
            "a collation on a STRING column and on a TEXT column is accepted in an entry and a snapshot")
    void aCollationOnStringAndTextColumnsIsAccepted() {
        FakeContext ctx = new FakeContext();
        ctx.putResource(
                ROOT + "/textual/v1.yaml",
                releaseYaml(
                        List.of(),
                        List.of(),
                        snapshotOf(
                                "kekrop_t",
                                column("a", "STRING", "C"),
                                column("notes", "TEXT", "C"))));
        ctx.putResource(
                ROOT + "/textual/current.yaml",
                currentYaml(
                        List.of(
                                entry(
                                        "add-label",
                                        "add-column",
                                        fields(
                                                "table",
                                                "kekrop_t",
                                                "column",
                                                fields(
                                                        "name",
                                                        "label",
                                                        "type",
                                                        "STRING",
                                                        "collation",
                                                        "C"),
                                                "fill",
                                                fields("constant", "x"))))));

        assertThatCode(() -> SchemaChangeLogGenerator.generateAll(ctx)).doesNotThrowAnyException();
    }

    // --- DATABASE-HANDLER-YAML-8: the snapshot records a declared collation, and only that
    // ---------

    // Pins DATABASE-HANDLER-YAML-8, DATABASE-HANDLER-YAML-6.
    @Test
    @DisplayName("a snapshot column's collation survives a read and a re-render")
    void aSnapshotColumnCollationSurvivesReadAndRender() {
        Map<String, SnapshotTable> model =
                readSnapshot(
                        snapshotOf(
                                "kekrop_t",
                                column("title", "STRING", "ru-x-icu"),
                                column("body", "TEXT", "C")));

        Map<String, Object> rendered = SchemaChangeLogParser.renderSnapshotYaml(model);

        Map<String, Map<String, Object>> byName = columnsByName(rendered, "kekrop_t");
        assertThat(byName.get("title").get("collation")).isEqualTo("ru-x-icu");
        assertThat(byName.get("body").get("collation")).isEqualTo("C");
    }

    // Pins DATABASE-HANDLER-YAML-8.
    @Test
    @DisplayName(
            "a snapshot column with no collation records no collation key at all, so every existing "
                    + "sealed snapshot and its checksum stay valid")
    void aColumnWithoutACollationRecordsNoCollationKey() {
        Map<String, SnapshotTable> model =
                readSnapshot(
                        snapshotOf(
                                "kekrop_t",
                                column("plain", "STRING", null),
                                column("blank", "STRING", ""),
                                column("count", "LONG", null)));

        Map<String, Object> rendered = SchemaChangeLogParser.renderSnapshotYaml(model);

        for (Map<String, Object> column : columnsByName(rendered, "kekrop_t").values()) {
            assertThat(column.keySet())
                    .containsExactly("name", "type", "length", "precision", "scale", "notNull");
        }
    }

    // Pins DATABASE-HANDLER-YAML-8.
    @Test
    @DisplayName(
            "a release sealed over a model with a collated column carries the collation in its snapshot "
                    + "and still parses with a valid checksum")
    void aSealedReleaseRecordsTheCollationAndStaysValid(@TempDir Path projectDir)
            throws IOException {
        String db = "sealcollation";
        Path resourcesDir = projectDir.resolve("src").resolve("main").resolve("resources");
        Path dbDir = resourcesDir.resolve("kekrop").resolve("schema-changes").resolve(db);
        Files.createDirectories(dbDir);
        Files.writeString(
                dbDir.resolve("v1.yaml"),
                releaseYaml(
                        List.of(),
                        List.of(),
                        snapshotOf("kekrop_t", column("title", "STRING", null))),
                StandardCharsets.UTF_8);
        Files.writeString(dbDir.resolve("current.yaml"), "[]\n", StandardCharsets.UTF_8);
        Path artifact =
                projectDir
                        .resolve("target")
                        .resolve("kekrop")
                        .resolve("schema-changes")
                        .resolve(db)
                        .resolve("current-model.yaml");
        Files.createDirectories(artifact.getParent());
        Files.writeString(
                artifact,
                YAML.dump(snapshotOf("kekrop_t", column("title", "STRING", "C"))),
                StandardCharsets.UTF_8);

        SchemaChangesSealer.seal(new ReleaseActionContext(projectDir, resourcesDir, "2.0.0"));

        Map<?, ?> sealed =
                YAML.load(Files.readString(dbDir.resolve("v2.0.0.yaml"), StandardCharsets.UTF_8));
        Map<String, Map<String, Object>> columns =
                columnsByName(castMap(sealed.get("snapshot")), "kekrop_t");
        assertThat(columns.get("title").get("collation")).isEqualTo("C");
        assertThatCode(() ->
                        SchemaChangeLogGenerator.parseAndValidateAll(
                                ChangeLogSource.ofDirectory(resourcesDir)))
                .doesNotThrowAnyException();
    }

    // --- DATABASE-HANDLER-ORACLE-2: the recorded current model carries the declared collation
    // -------

    // Pins DATABASE-HANDLER-ORACLE-2, DATABASE-HANDLER-YAML-8.
    @Test
    @DisplayName(
            "the structured current-model artifact records a column's declared collation, and no "
                    + "collation key for a column without one")
    void theCurrentModelArtifactRecordsTheDeclaredCollation() {
        FakeContext ctx = new FakeContext();
        String db = "artifact";
        ctx.putResource(ROOT + "/" + db + "/current.yaml", currentYaml(List.of()));
        Map<String, SnapshotTable> currentModel =
                readSnapshot(
                        snapshotOf(
                                "kekrop_t",
                                column("title", "STRING", "C"),
                                column("plain", "STRING", null)));

        ForgottenEntryOracle.checkAll(ctx, currentModel);

        byte[] content =
                ctx.registeredBuildArtifacts().get("schema-changes/" + db + "/current-model.yaml");
        assertThat(content).isNotNull();
        Map<?, ?> recorded = YAML.load(new String(content, StandardCharsets.UTF_8));
        Map<String, Map<String, Object>> columns = columnsByName(castMap(recorded), "kekrop_t");
        assertThat(columns.get("title").get("collation")).isEqualTo("C");
        assertThat(columns.get("plain")).doesNotContainKey("collation");
    }

    // --- DATABASE-HANDLER-ORACLE-18 / -4 / -6: a collation difference is never destructive
    // -----------

    // Pins DATABASE-HANDLER-ORACLE-18, DATABASE-HANDLER-ORACLE-5.
    @Test
    @DisplayName(
            "a column the model declares collated against an expected column with none is green, with "
                    + "no entry suggested")
    void aCollationAddedOnTheModelIsNotDestructive() {
        FakeContext ctx = new FakeContext();
        String db = "added";
        stageRelease(ctx, db, column("title", "STRING", null));
        Map<String, SnapshotTable> currentModel =
                readSnapshot(snapshotOf("kekrop_t", column("title", "STRING", "C")));

        assertThatCode(() -> ForgottenEntryOracle.checkAll(ctx, currentModel))
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-ORACLE-18.
    @Test
    @DisplayName("a column whose declared collation differs from the expected one is green")
    void aDifferentCollationIsNotDestructive() {
        FakeContext ctx = new FakeContext();
        String db = "different";
        stageRelease(ctx, db, column("title", "STRING", "C"));
        Map<String, SnapshotTable> currentModel =
                readSnapshot(snapshotOf("kekrop_t", column("title", "STRING", "ru-x-icu")));

        assertThatCode(() -> ForgottenEntryOracle.checkAll(ctx, currentModel))
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-ORACLE-18.
    @Test
    @DisplayName(
            "a column whose model declares no collation is never compared on it, whatever the expected "
                    + "shape holds")
    void anUndeclaredCollationIsNotCompared() {
        FakeContext ctx = new FakeContext();
        String db = "undeclared";
        stageRelease(ctx, db, column("title", "STRING", "C"));
        Map<String, SnapshotTable> currentModel =
                readSnapshot(snapshotOf("kekrop_t", column("title", "STRING", null)));

        assertThatCode(() -> ForgottenEntryOracle.checkAll(ctx, currentModel))
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-ORACLE-4, DATABASE-HANDLER-ORACLE-18.
    @Test
    @DisplayName(
            "a change-type entry that declares a collation moves the expected column to the collated "
                    + "shape the model declares, and the check is green")
    void aChangeTypeEntryCarryingACollationAgreesWithTheCollatedModel() {
        FakeContext ctx = new FakeContext();
        String db = "changetype";
        stageRelease(ctx, db, column("title", "STRING", "C"));
        ctx.putResource(
                ROOT + "/" + db + "/current.yaml",
                currentYaml(
                        List.of(
                                entry(
                                        "widen-title",
                                        "change-type",
                                        fields(
                                                "table",
                                                "kekrop_t",
                                                "column",
                                                "title",
                                                "to",
                                                fields(
                                                        "type",
                                                        "STRING",
                                                        "length",
                                                        500,
                                                        "collation",
                                                        "C"),
                                                "using",
                                                "title::varchar(500)")))));
        Map<String, Object> modelColumn = column("title", "STRING", "C");
        modelColumn.put("length", 500);
        Map<String, SnapshotTable> currentModel = readSnapshot(snapshotOf("kekrop_t", modelColumn));

        assertThatCode(() -> ForgottenEntryOracle.checkAll(ctx, currentModel))
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-ORACLE-4, DATABASE-HANDLER-ORACLE-18.
    @Test
    @DisplayName(
            "an add-column entry that declares a collation covers the added collated column, and the "
                    + "check is green")
    void anAddColumnEntryCarryingACollationAgreesWithTheCollatedModel() {
        FakeContext ctx = new FakeContext();
        String db = "addcol";
        stageRelease(ctx, db, column("title", "STRING", null));
        ctx.putResource(
                ROOT + "/" + db + "/current.yaml",
                currentYaml(
                        List.of(
                                entry(
                                        "add-label",
                                        "add-column",
                                        fields(
                                                "table",
                                                "kekrop_t",
                                                "column",
                                                fields(
                                                        "name",
                                                        "label",
                                                        "type",
                                                        "STRING",
                                                        "notNull",
                                                        true,
                                                        "collation",
                                                        "C"),
                                                "fill",
                                                fields("constant", "none"))))));
        Map<String, Object> label = column("label", "STRING", "C");
        label.put("notNull", true);
        Map<String, SnapshotTable> currentModel =
                readSnapshot(snapshotOf("kekrop_t", column("title", "STRING", null), label));

        assertThatCode(() -> ForgottenEntryOracle.checkAll(ctx, currentModel))
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-ORACLE-6, DATABASE-HANDLER-ORACLE-18.
    @Test
    @DisplayName(
            "a column with a real physical type difference stays a drop and add pair that suggests "
                    + "change-type, whatever its collation")
    void aPhysicalTypeDifferenceStaysDestructiveWhateverTheCollation() {
        FakeContext ctx = new FakeContext();
        String db = "typediff";
        stageRelease(ctx, db, column("title", "LONG", null));
        Map<String, SnapshotTable> currentModel =
                readSnapshot(snapshotOf("kekrop_t", column("title", "STRING", "C")));

        assertThatThrownBy(() -> ForgottenEntryOracle.checkAll(ctx, currentModel))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("change-type")
                .hasMessageContaining("title");
    }

    // --- fixture helpers -----------------------------------------------------------------------

    /** A context with a v1 release holding {@code kekrop_t(a STRING)} and the given current entries. */
    @NotNull
    @SafeVarargs
    private static FakeContext contextWithEntry(
            @NotNull String db, @NotNull Map<String, Object>... entries) {
        FakeContext ctx = new FakeContext();
        stageRelease(ctx, db, column("a", "STRING", null));
        ctx.putResource(ROOT + "/" + db + "/current.yaml", currentYaml(List.of(entries)));
        return ctx;
    }

    private static void stageRelease(
            @NotNull FakeContext ctx, @NotNull String db, @NotNull Map<String, Object> column) {
        ctx.putResource(
                ROOT + "/" + db + "/v1.yaml",
                releaseYaml(List.of(), List.of(), snapshotOf("kekrop_t", column)));
    }

    /** The snapshot's own {@code ModelDescription}-free reader, as the release parser calls it. */
    @NotNull
    private static Map<String, SnapshotTable> readSnapshot(@NotNull Map<String, Object> snapshot) {
        List<String> violations = new ArrayList<>();
        Map<String, SnapshotTable> model =
                SchemaChangeLogParser.parseSnapshot(snapshot, "test fixture", violations);
        assertThat(violations).as("the fixture snapshot is well formed").isEmpty();
        return model;
    }

    /** One column's YAML mapping; a {@code null} collation leaves the key out. */
    @NotNull
    private static Map<String, Object> column(
            @NotNull String name, @NotNull String type, String collation) {
        Map<String, Object> column = new LinkedHashMap<>();
        column.put("name", name);
        column.put("type", type);
        if ("STRING".equals(type)) {
            column.put("length", 255);
        }
        column.put("notNull", false);
        if (collation != null) {
            column.put("collation", collation);
        }
        return column;
    }

    @NotNull
    @SafeVarargs
    private static Map<String, Object> snapshotOf(
            @NotNull String table, @NotNull Map<String, Object>... columns) {
        Map<String, Object> tableShape = new LinkedHashMap<>();
        tableShape.put("columns", List.of(columns));
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put(table, tableShape);
        return snapshot;
    }

    @NotNull
    private static Map<String, Map<String, Object>> columnsByName(
            @NotNull Map<String, Object> snapshot, @NotNull String table) {
        Map<?, ?> tableNode = (Map<?, ?>) snapshot.get(table);
        Map<String, Map<String, Object>> byName = new LinkedHashMap<>();
        for (Object column : (List<?>) tableNode.get("columns")) {
            @SuppressWarnings("unchecked")
            Map<String, Object> columnNode = (Map<String, Object>) column;
            byName.put(String.valueOf(columnNode.get("name")), columnNode);
        }
        return byName;
    }

    @NotNull
    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Object node) {
        return (Map<String, Object>) node;
    }

    @NotNull
    private static String releaseYaml(
            @NotNull List<String> after,
            @NotNull List<Map<String, Object>> entries,
            @NotNull Map<String, Object> snapshot) {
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
        return YAML.dump(full);
    }

    @NotNull
    private static String currentYaml(@NotNull List<Map<String, Object>> entries) {
        return YAML.dump(entries);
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
