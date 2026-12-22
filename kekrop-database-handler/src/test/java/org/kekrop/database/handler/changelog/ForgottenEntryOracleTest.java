package org.kekrop.database.handler.changelog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.StrictSchemaClassifier;
import org.kekrop.database.StrictSchemaOperation;
import org.yaml.snakeyaml.Yaml;

/**
 * The unit oracle for {@link ForgottenEntryOracle}, driven against {@link
 * FakeContext} fixture resource trees — the identical "no real {@code KekropEngine} run" idiom {@link
 * SchemaChangeLogGeneratorTest} already established for. Every release YAML fixture is built and
 * checksummed the same way {@link SchemaChangeLogGeneratorTest}'s own fixture helpers do.
 */
@DisplayName("ForgottenEntryOracle: current model vs. change-log-expected schema")
class ForgottenEntryOracleTest {

    private static final String ROOT = "kekrop/schema-changes";
    private static final Yaml YAML = new Yaml();

    // Pins DATABASE-HANDLER-ORACLE-15, DATABASE-HANDLER-ORACLE-5.
    @Test
    @DisplayName(
            "a column renamed on the model with NO covering entry is red, suggesting BOTH rename-column "
                    + "and drop-column")
    void renameWithoutEntryIsRedWithBothSuggestions() {
        FakeContext ctx = new FakeContext();
        String db = "rename-forgotten";
        ctx.putResource(
                ROOT + "/" + db + "/v1.yaml",
                releaseYaml(List.of(), List.of(), snapshot("kekrop_t", List.of("old_name"))));
        // No current.yaml at all — the rename was made directly on the model, with nothing
        // recorded.

        Map<String, SnapshotTable> currentModel =
                Map.of(
                        "kekrop_t",
                        table(new ColumnShape("new_name", ColumnType.STRING, 255, -1, -1, false)));

        assertThatThrownBy(() -> ForgottenEntryOracle.checkAll(ctx, currentModel))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("rename-column")
                .hasMessageContaining("from: old_name")
                .hasMessageContaining("to: new_name")
                .hasMessageContaining("drop-column")
                .hasMessageContaining("column: old_name");
    }

    // Pins DATABASE-HANDLER-ORACLE-15, DATABASE-HANDLER-ORACLE-4.
    @Test
    @DisplayName("the SAME rename, covered by a current.yaml rename-column entry, is green")
    void renameWithCoveringEntryIsGreen() {
        FakeContext ctx = new FakeContext();
        String db = "rename-covered";
        ctx.putResource(
                ROOT + "/" + db + "/v1.yaml",
                releaseYaml(List.of(), List.of(), snapshot("kekrop_t", List.of("old_name"))));
        ctx.putResource(
                ROOT + "/" + db + "/current.yaml",
                currentYaml(
                        List.of(
                                entry(
                                        "rename-it",
                                        "rename-column",
                                        fields(
                                                "table",
                                                "kekrop_t",
                                                "from",
                                                "old_name",
                                                "to",
                                                "new_name")))));

        Map<String, SnapshotTable> currentModel =
                Map.of(
                        "kekrop_t",
                        table(new ColumnShape("new_name", ColumnType.STRING, 255, -1, -1, false)));

        assertThatCode(() -> ForgottenEntryOracle.checkAll(ctx, currentModel))
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-ORACLE-15.
    @Test
    @DisplayName("an additive-only change (a new nullable column, no entry) is green")
    void additiveOnlyChangeIsGreen() {
        FakeContext ctx = new FakeContext();
        String db = "additive";
        ctx.putResource(
                ROOT + "/" + db + "/v1.yaml",
                releaseYaml(List.of(), List.of(), snapshot("kekrop_t", List.of("a"))));

        Map<String, SnapshotTable> currentModel =
                Map.of(
                        "kekrop_t",
                        table(
                                new ColumnShape("a", ColumnType.STRING, 255, -1, -1, false),
                                new ColumnShape("b", ColumnType.STRING, 255, -1, -1, false)));

        assertThatCode(() -> ForgottenEntryOracle.checkAll(ctx, currentModel))
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-ORACLE-5.
    @Test
    @DisplayName(
            "a brand-new table (not in any release history) is green, never diffed column-by-column")
    void brandNewTableIsGreen() {
        FakeContext ctx = new FakeContext();
        String db = "new-table";
        ctx.putResource(
                ROOT + "/" + db + "/v1.yaml",
                releaseYaml(List.of(), List.of(), snapshot("kekrop_old", List.of("a"))));

        Map<String, SnapshotTable> currentModel = new LinkedHashMap<>();
        currentModel.put(
                "kekrop_old", table(new ColumnShape("a", ColumnType.STRING, 255, -1, -1, false)));
        currentModel.put(
                "kekrop_new", table(new ColumnShape("b", ColumnType.LONG, -1, -1, -1, true)));

        assertThatCode(() -> ForgottenEntryOracle.checkAll(ctx, currentModel))
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-ORACLE-3.
    @Test
    @DisplayName("two head releases declaring the IDENTICAL schema converge — green")
    void twoHeadsConverge() {
        FakeContext ctx = new FakeContext();
        String db = "converge";
        ctx.putResource(
                ROOT + "/" + db + "/v1a.yaml",
                releaseYaml(List.of(), List.of(), snapshot("kekrop_t", List.of("a"))));
        ctx.putResource(
                ROOT + "/" + db + "/v1b.yaml",
                releaseYaml(List.of(), List.of(), snapshot("kekrop_t", List.of("a"))));

        Map<String, SnapshotTable> currentModel =
                Map.of(
                        "kekrop_t",
                        table(new ColumnShape("a", ColumnType.STRING, 255, -1, -1, false)));

        assertThatCode(() -> ForgottenEntryOracle.checkAll(ctx, currentModel))
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-ORACLE-3.
    @Test
    @DisplayName(
            "two head releases declaring DIFFERENT schemas for the same table fail the build, naming "
                    + "the conflict, before any destructive-difference check ever runs")
    void twoHeadsConflictFailsNamingTheConflict() {
        FakeContext ctx = new FakeContext();
        String db = "conflict";
        ctx.putResource(
                ROOT + "/" + db + "/v1a.yaml",
                releaseYaml(List.of(), List.of(), snapshot("kekrop_t", List.of("a"))));
        ctx.putResource(
                ROOT + "/" + db + "/v1b.yaml",
                releaseYaml(List.of(), List.of(), snapshot("kekrop_t", List.of("a", "b"))));

        Map<String, SnapshotTable> currentModel =
                Map.of(
                        "kekrop_t",
                        table(new ColumnShape("a", ColumnType.STRING, 255, -1, -1, false)));

        assertThatThrownBy(() -> ForgottenEntryOracle.checkAll(ctx, currentModel))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("do not converge")
                .hasMessageContaining("v1a")
                .hasMessageContaining("v1b")
                .hasMessageContaining("kekrop_t");
    }

    // Pins DATABASE-HANDLER-ORACLE-1.
    @Test
    @DisplayName(
            "no sealed release yet (current.yaml only) is vacuous — green, never a destructive-difference "
                    + "failure even against a current model that would otherwise be flagged")
    void noReleaseYetIsVacuous() {
        FakeContext ctx = new FakeContext();
        String db = "no-release-yet";
        ctx.putResource(ROOT + "/" + db + "/current.yaml", currentYaml(List.of()));

        // A genuinely destructive-looking current model — a NOT NULL column with no history at all
        // — must
        // NOT fail the build: there is no release to compute an expected schema against yet.
        Map<String, SnapshotTable> currentModel =
                Map.of("kekrop_t", table(new ColumnShape("a", ColumnType.LONG, -1, -1, -1, true)));

        assertThatCode(() -> ForgottenEntryOracle.checkAll(ctx, currentModel))
                .doesNotThrowAnyException();
    }

    // --- framework-owned columns never classified destructive ---

    // Pins DATABASE-HANDLER-ORACLE-7.
    @Test
    @DisplayName(
            "enabling createdAt on an already-sealed, already-populated table with no entry is green")
    void enablingCreatedAtOnExistingTableWithNoEntryIsGreen() {
        assertFrameworkOwnedColumnAdditionIsGreen(
                new ColumnShape("created_at", ColumnType.TIMESTAMP, -1, -1, -1, true));
    }

    // Pins DATABASE-HANDLER-ORACLE-7.
    @Test
    @DisplayName(
            "enabling updatedAt on an already-sealed, already-populated table with no entry is green")
    void enablingUpdatedAtOnExistingTableWithNoEntryIsGreen() {
        assertFrameworkOwnedColumnAdditionIsGreen(
                new ColumnShape("updated_at", ColumnType.TIMESTAMP, -1, -1, -1, true));
    }

    // Pins DATABASE-HANDLER-ORACLE-7.
    @Test
    @DisplayName(
            "enabling externalId on an already-sealed, already-populated table with no entry is green")
    void enablingExternalIdOnExistingTableWithNoEntryIsGreen() {
        assertFrameworkOwnedColumnAdditionIsGreen(
                new ColumnShape("external_id", ColumnType.STRING, 36, -1, -1, true));
    }

    private void assertFrameworkOwnedColumnAdditionIsGreen(
            @NotNull ColumnShape newFrameworkColumn) {
        FakeContext ctx = new FakeContext();
        String db = "framework-owned-" + newFrameworkColumn.name();
        ctx.putResource(
                ROOT + "/" + db + "/v1.yaml",
                releaseYaml(List.of(), List.of(), snapshot("kekrop_t", List.of("a"))));
        // No current.yaml entry covers the new framework-owned column — exactly the scenario's
        // own "framework-owned seeded columns are exempt from strict entirely" is about.

        Map<String, SnapshotTable> currentModel =
                Map.of(
                        "kekrop_t",
                        table(
                                new ColumnShape("a", ColumnType.STRING, 255, -1, -1, false),
                                newFrameworkColumn));

        assertThatCode(() -> ForgottenEntryOracle.checkAll(ctx, currentModel))
                .doesNotThrowAnyException();
    }

    // --- table-name prefix from kekrop.properties -------------------

    // Pins DATABASE-HANDLER-ORACLE-9.
    @Test
    @DisplayName("the table-name prefix defaults to 'kekrop_' when kekrop.properties is absent")
    void tableNamePrefixDefaultsWhenPropertiesAbsent() {
        FakeContext ctx = new FakeContext();

        assertThat(ForgottenEntryOracle.assumedPhysicalTableName(ctx, "user"))
                .isEqualTo("kekrop_user");
    }

    // Pins DATABASE-HANDLER-ORACLE-9.
    @Test
    @DisplayName(
            "the table-name prefix is read from kekrop.properties's own database.table-name-prefix key "
                    + "when present (overridden from the default)")
    void tableNamePrefixReadFromKekropPropertiesWhenPresent() {
        FakeContext ctx = new FakeContext();
        ctx.putResource(
                ForgottenEntryOracle.KEKROP_PROPERTIES_RESOURCE,
                "database.table-name-prefix=app_\n");

        assertThat(ForgottenEntryOracle.assumedPhysicalTableName(ctx, "user"))
                .isEqualTo("app_user");
    }

    // Pins DATABASE-HANDLER-ORACLE-9.
    @Test
    @DisplayName(
            "the table-name prefix defaults to 'kekrop_' when kekrop.properties is present but silent "
                    + "on this key")
    void tableNamePrefixDefaultsWhenKeyAbsentFromPropertiesFile() {
        FakeContext ctx = new FakeContext();
        ctx.putResource(ForgottenEntryOracle.KEKROP_PROPERTIES_RESOURCE, "database.pool-size=5\n");

        assertThat(ForgottenEntryOracle.assumedPhysicalTableName(ctx, "user"))
                .isEqualTo("kekrop_user");
    }

    // Pins DATABASE-HANDLER-ORACLE-16.
    @Test
    @DisplayName(
            "an unparseable kekrop.properties (malformed \\u escape) is an addressed "
                    + "KekropDatabaseException naming the file, with the IllegalArgumentException as its cause")
    void anUnparseableKekropPropertiesIsAnAddressedException() {
        FakeContext ctx = new FakeContext();
        ctx.putResource(
                ForgottenEntryOracle.KEKROP_PROPERTIES_RESOURCE,
                "database.table-name-prefix=\\uZZZZ\n");

        assertThatThrownBy(() -> ForgottenEntryOracle.assumedPhysicalTableName(ctx, "user"))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(ForgottenEntryOracle.KEKROP_PROPERTIES_RESOURCE)
                .hasCauseInstanceOf(IllegalArgumentException.class);
    }

    // --- type/shape mismatch on a never-touched column ---------------

    // Pins DATABASE-HANDLER-ORACLE-6.
    @Test
    @DisplayName(
            "a type change on a column NEVER touched by any change-log entry is red, suggesting "
                    + "change-type — a names-only snapshot cannot hide it")
    void typeChangeOnNeverTouchedColumnIsRedWithChangeTypeSuggestion() {
        FakeContext ctx = new FakeContext();
        String db = "untouched-type-change";
        ctx.putResource(
                ROOT + "/" + db + "/v1.yaml",
                releaseYaml(
                        List.of(),
                        List.of(),
                        snapshotFull(
                                "kekrop_t",
                                List.of(
                                        new ColumnShape(
                                                "a", ColumnType.LONG, -1, -1, -1, false)))));
        // No current.yaml at all — "a" was never touched by any entry; its type is nonetheless
        // KNOWN from
        // the release's own rich snapshot, so the mismatch below must not slip through.

        Map<String, SnapshotTable> currentModel =
                Map.of(
                        "kekrop_t",
                        table(new ColumnShape("a", ColumnType.STRING, 255, -1, -1, false)));

        assertThatThrownBy(() -> ForgottenEntryOracle.checkAll(ctx, currentModel))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("change-type")
                .hasMessageContaining("table: kekrop_t")
                .hasMessageContaining("column: a");
    }

    // Pins DATABASE-HANDLER-ORACLE-6.
    @Test
    @DisplayName("a length-only difference on a never-touched column is green — never destructive")
    void lengthOnlyDifferenceOnNeverTouchedColumnIsGreen() {
        FakeContext ctx = new FakeContext();
        String db = "untouched-length-change";
        ctx.putResource(
                ROOT + "/" + db + "/v1.yaml",
                releaseYaml(
                        List.of(),
                        List.of(),
                        snapshotFull(
                                "kekrop_t",
                                List.of(
                                        new ColumnShape(
                                                "a", ColumnType.STRING, 50, -1, -1, false)))));

        Map<String, SnapshotTable> currentModel =
                Map.of(
                        "kekrop_t",
                        table(new ColumnShape("a", ColumnType.STRING, 255, -1, -1, false)));

        assertThatCode(() -> ForgottenEntryOracle.checkAll(ctx, currentModel))
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-ORACLE-6.
    @Test
    @DisplayName("STRING and ENUM are the same physical type on a never-touched column — green")
    void stringAndEnumAreSamePhysicalTypeOnNeverTouchedColumn() {
        FakeContext ctx = new FakeContext();
        String db = "untouched-enum-string";
        ctx.putResource(
                ROOT + "/" + db + "/v1.yaml",
                releaseYaml(
                        List.of(),
                        List.of(),
                        snapshotFull(
                                "kekrop_t",
                                List.of(
                                        new ColumnShape(
                                                "a", ColumnType.STRING, 255, -1, -1, false)))));

        Map<String, SnapshotTable> currentModel =
                Map.of(
                        "kekrop_t",
                        table(new ColumnShape("a", ColumnType.ENUM, 255, -1, -1, false)));

        assertThatCode(() -> ForgottenEntryOracle.checkAll(ctx, currentModel))
                .doesNotThrowAnyException();
    }

    // --- snapshot writing / byte-stability
    // ------------------------------------------------------------------

    // Pins DATABASE-HANDLER-ORACLE-11.
    @Test
    @DisplayName(
            "the current-model snapshot is written to schema-changes/<db>/snapshot under the kekrop "
                    + "sibling build directory, sorted table/column names")
    void snapshotIsWrittenSortedDeterministically() {
        FakeContext ctx = new FakeContext();
        String db = "snapshot-write";
        ctx.putResource(ROOT + "/" + db + "/current.yaml", currentYaml(List.of()));

        Map<String, SnapshotTable> currentModel = new LinkedHashMap<>();
        currentModel.put(
                "kekrop_zebra", table(new ColumnShape("z", ColumnType.STRING, 255, -1, -1, false)));
        currentModel.put(
                "kekrop_apple",
                table(
                        new ColumnShape("b", ColumnType.STRING, 255, -1, -1, false),
                        new ColumnShape("a", ColumnType.LONG, -1, -1, -1, true)));

        ForgottenEntryOracle.checkAll(ctx, currentModel);

        // Written via registerBuildArtifact (never registerResource) — outside classesDir, so never
        // packaged into the consumer's own jar.
        byte[] written = ctx.registeredBuildArtifacts().get("schema-changes/" + db + "/snapshot");
        assertThat(ctx.registeredResources()).doesNotContainKey(ROOT + "/" + db + "/snapshot");
        assertThat(written).isNotNull();
        String text = new String(written, StandardCharsets.UTF_8);
        // Tables sorted alphabetically (apple before zebra); columns sorted within each table (a
        // before b).
        assertThat(text.indexOf("table kekrop_apple"))
                .isLessThan(text.indexOf("table kekrop_zebra"));
        assertThat(text.indexOf("column a")).isLessThan(text.indexOf("column b"));
    }

    // Pins DATABASE-HANDLER-ORACLE-11.
    @Test
    @DisplayName(
            "the snapshot format is byte-stable across two runs of an unchanged model, independent of "
                    + "accumulation order")
    void snapshotIsByteStableAcrossTwoRuns() {
        Map<String, SnapshotTable> firstOrder = new LinkedHashMap<>();
        firstOrder.put(
                "kekrop_a",
                table(
                        new ColumnShape("x", ColumnType.STRING, 255, -1, -1, false),
                        new ColumnShape("y", ColumnType.LONG, -1, -1, -1, true)));
        firstOrder.put("kekrop_b", table(new ColumnShape("z", ColumnType.LONG, -1, -1, -1, false)));

        Map<String, SnapshotTable> reversedOrder = new LinkedHashMap<>();
        reversedOrder.put(
                "kekrop_b", table(new ColumnShape("z", ColumnType.LONG, -1, -1, -1, false)));
        reversedOrder.put(
                "kekrop_a",
                table(
                        new ColumnShape("y", ColumnType.LONG, -1, -1, -1, true),
                        new ColumnShape("x", ColumnType.STRING, 255, -1, -1, false)));

        byte[] first = ForgottenEntryOracle.renderSnapshot(firstOrder);
        byte[] second = ForgottenEntryOracle.renderSnapshot(reversedOrder);

        assertThat(second).isEqualTo(first);
    }

    // --- adversarial additions -----------------------------------------------------------

    // Pins DATABASE-HANDLER-ORACLE-5, DATABASE-HANDLER-ORACLE-15.
    @Test
    @DisplayName(
            "a table dropped from the code entirely (absent from the current model), with NO "
                    + "covering entry, is red, suggesting drop-table")
    void tableDroppedFromCodeEntirelyWithoutEntryIsRedWithDropTableSuggestion() {
        FakeContext ctx = new FakeContext();
        String db = "table-dropped-from-code";
        ctx.putResource(
                ROOT + "/" + db + "/v1.yaml",
                releaseYaml(List.of(), List.of(), snapshot("kekrop_gone", List.of("a"))));
        // No current.yaml at all — the table was simply deleted from the model, nothing recorded.

        // The current model no longer has ANY entry for 'kekrop_gone' — the exact "forgotten
        // drop-table
        // entry" scenario the Definition of Done names ("table dropped from code entirely without
        // an
        // entry").
        Map<String, SnapshotTable> currentModel =
                Map.of(
                        "kekrop_other",
                        table(new ColumnShape("x", ColumnType.STRING, 255, -1, -1, false)));

        assertThatThrownBy(() -> ForgottenEntryOracle.checkAll(ctx, currentModel))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("drop table 'kekrop_gone'")
                .hasMessageContaining("drop-table")
                .hasMessageContaining("table: kekrop_gone");
    }

    // Pins DATABASE-HANDLER-ORACLE-15.
    @Test
    @DisplayName("the SAME dropped table, covered by a current.yaml drop-table entry, is green")
    void tableDroppedFromCodeWithCoveringEntryIsGreen() {
        FakeContext ctx = new FakeContext();
        String db = "table-dropped-covered";
        ctx.putResource(
                ROOT + "/" + db + "/v1.yaml",
                releaseYaml(List.of(), List.of(), snapshot("kekrop_gone", List.of("a"))));
        ctx.putResource(
                ROOT + "/" + db + "/current.yaml",
                currentYaml(
                        List.of(entry("drop-it", "drop-table", fields("table", "kekrop_gone")))));

        Map<String, SnapshotTable> currentModel =
                Map.of(
                        "kekrop_other",
                        table(new ColumnShape("x", ColumnType.STRING, 255, -1, -1, false)));

        assertThatCode(() -> ForgottenEntryOracle.checkAll(ctx, currentModel))
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-YAML-8.
    @Test
    @DisplayName(
            "a release snapshot table still written in the OLD, names-only bare-list format is "
                    + "refused clearly, naming the old format — never silently misparsed/guessed")
    void legacyNamesOnlySnapshotIsRefusedClearly() {
        FakeContext ctx = new FakeContext();
        String db = "legacy-names-only";
        ctx.putResource(
                ROOT + "/" + db + "/v1.yaml",
                legacyNamesOnlyReleaseYaml("kekrop_t", List.of("a", "b")));

        Map<String, SnapshotTable> currentModel =
                Map.of(
                        "kekrop_t",
                        table(new ColumnShape("a", ColumnType.STRING, 255, -1, -1, false)));

        assertThatThrownBy(() -> ForgottenEntryOracle.checkAll(ctx, currentModel))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("old, names-only column-list format")
                .hasMessageContaining("kekrop_t");
    }

    // Pins DATABASE-HANDLER-ORACLE-1.
    @Test
    @DisplayName(
            "the vacuous no-release-yet check prints EXACTLY ONE INFO line, and no WARN at all")
    void vacuousCheckPrintsExactlyOneInfoLine() {
        FakeContext ctx = new FakeContext();
        String db = "vacuous-log";
        ctx.putResource(ROOT + "/" + db + "/current.yaml", currentYaml(List.of()));

        Map<String, SnapshotTable> currentModel =
                Map.of(
                        "kekrop_t",
                        table(new ColumnShape("a", ColumnType.STRING, 255, -1, -1, false)));

        ForgottenEntryOracle.checkAll(ctx, currentModel);

        assertThat(ctx.infoMessages()).hasSize(1);
        assertThat(ctx.infoMessages().getFirst())
                .contains("no sealed release yet")
                .contains(db)
                .contains("vacuous");
        assertThat(ctx.warnMessages()).isEmpty();
    }

    // Pins DATABASE-HANDLER-ORACLE-6.
    @Test
    @DisplayName(
            "the type-change suggestion text on a never-touched column is BYTE-FOR-BYTE the exact "
                    + "text StrictSchemaClassifier.suggestEntries produces for the equivalent drop+recreate pair — "
                    + "the SAME shared formatter the runtime strict-mode reconciler uses, never a forked copy")
    void typeChangeSuggestionTextIsByteForByteTheSharedFormatterOutput() {
        FakeContext ctx = new FakeContext();
        String db = "byte-for-byte-change-type";
        ctx.putResource(
                ROOT + "/" + db + "/v1.yaml",
                releaseYaml(
                        List.of(),
                        List.of(),
                        snapshotFull(
                                "kekrop_t",
                                List.of(
                                        new ColumnShape(
                                                "a", ColumnType.LONG, -1, -1, -1, false)))));

        Map<String, SnapshotTable> currentModel =
                Map.of(
                        "kekrop_t",
                        table(new ColumnShape("a", ColumnType.STRING, 255, -1, -1, false)));

        // The exact synthetic plan ForgottenEntryOracle#buildPlan constructs for this scenario (a
        // physical
        // type mismatch on 'a': drop the expected LONG shape, re-add the current STRING one) —
        // built here
        // independently, then fed straight into the SAME StrictSchemaClassifier the runtime
        // SchemaReconciler
        // shares (own "share, do not fork" requirement), so this assertion is a genuine
        // cross-check of the shared formatter, not a restatement of ForgottenEntryOracle's own
        // internals.
        StrictSchemaOperation dropColumn = new StrictSchemaOperation.DropColumn("kekrop_t", "a");
        StrictSchemaOperation addColumn =
                new StrictSchemaOperation.AddColumn("kekrop_t", "a", false);
        List<StrictSchemaOperation> plan = List.of(dropColumn, addColumn);
        List<String> expectedSuggestions =
                StrictSchemaClassifier.suggestEntries(plan, List.of(dropColumn));
        assertThat(expectedSuggestions).hasSize(1);
        String expectedSuggestionText = expectedSuggestions.getFirst();

        assertThatThrownBy(() -> ForgottenEntryOracle.checkAll(ctx, currentModel))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(expectedSuggestionText);
    }

    /**
     * Builds a release YAML whose {@code snapshot:} table is still in the OLD,
     * names-only bare-list shape ({@code kekrop_t: [a, b]}) — never the new mapping-with-{@code columns}
     * shape every other fixture in this file builds — with a checksum computed over that SAME legacy
     * shape, so the ONLY violation the parser reports is the intended "old format" refusal, never an
     * incidental checksum mismatch.
     */
    @NotNull
    private static String legacyNamesOnlyReleaseYaml(
            @NotNull String table, @NotNull List<String> columnNames) {
        Map<String, Object> legacySnapshot = new LinkedHashMap<>();
        legacySnapshot.put(table, columnNames);

        Map<String, Object> canonicalPayload = new LinkedHashMap<>();
        canonicalPayload.put("after", List.of());
        canonicalPayload.put("entries", List.of());
        canonicalPayload.put("snapshot", legacySnapshot);
        String checksum = CanonicalJson.sha256Hex(CanonicalJson.canonicalize(canonicalPayload));

        Map<String, Object> full = new LinkedHashMap<>();
        full.put("after", List.of());
        full.put("checksum", checksum);
        full.put("snapshot", legacySnapshot);
        full.put("entries", List.of());
        return YAML.dump(full);
    }

    // --- facts the tests above pin only in part ------------------------------------

    // Pins DATABASE-HANDLER-ORACLE-3.
    @Test
    @DisplayName(
            "only column NAMES are compared across heads: two heads sealing the same column with a "
                    + "different type still converge")
    void twoHeadsSealingTheSameColumnWithADifferentTypeStillConverge() {
        FakeContext ctx = new FakeContext();
        String db = "heads-differ-in-type";
        ctx.putResource(
                ROOT + "/" + db + "/v1a.yaml",
                releaseYaml(
                        List.of(),
                        List.of(),
                        snapshotFull(
                                "kekrop_t",
                                List.of(
                                        new ColumnShape(
                                                "a", ColumnType.LONG, -1, -1, -1, false)))));
        ctx.putResource(
                ROOT + "/" + db + "/v1b.yaml",
                releaseYaml(
                        List.of(),
                        List.of(),
                        snapshotFull(
                                "kekrop_t",
                                List.of(
                                        new ColumnShape(
                                                "a", ColumnType.STRING, 255, -1, -1, false)))));

        Map<String, SnapshotTable> currentModel =
                Map.of("kekrop_t", table(new ColumnShape("a", ColumnType.LONG, -1, -1, -1, false)));

        assertThatCode(() -> ForgottenEntryOracle.checkAll(ctx, currentModel))
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-ORACLE-4.
    @Test
    @DisplayName(
            "the expected schema is the converged snapshot with current.yaml's entries applied in order: "
                    + "renames and drops move or remove tracked columns, add-column / change-type / java overwrite the "
                    + "touched column's shape, so a model equal to that result is green and a model that ignores an "
                    + "entry's effect is red")
    void theExpectedSchemaIsTheConvergedSnapshotWithTheEntriesAppliedInOrder() {
        Map<String, SnapshotTable> expected = new LinkedHashMap<>();
        expected.put(
                "kekrop_t",
                table(
                        new ColumnShape("a2", ColumnType.DECIMAL, -1, 10, 2, true),
                        new ColumnShape("b", ColumnType.LONG, -1, -1, -1, false),
                        new ColumnShape("c", ColumnType.STRING, 20, -1, -1, true)));
        expected.put(
                "kekrop_new", table(new ColumnShape("x", ColumnType.STRING, 255, -1, -1, false)));
        Map<String, SnapshotTable> ignoresTheChangeType = new LinkedHashMap<>(expected);
        ignoresTheChangeType.put(
                "kekrop_t",
                table(
                        new ColumnShape("a2", ColumnType.DECIMAL, -1, 10, 2, true),
                        new ColumnShape("b", ColumnType.STRING, 255, -1, -1, false),
                        new ColumnShape("c", ColumnType.STRING, 20, -1, -1, true)));

        assertThatCode(() -> ForgottenEntryOracle.checkAll(entriesAppliedContext(), expected))
                .doesNotThrowAnyException();
        assertThatThrownBy(() ->
                        ForgottenEntryOracle.checkAll(
                                entriesAppliedContext(), ignoresTheChangeType))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("change-type")
                .hasMessageContaining("table: kekrop_t")
                .hasMessageContaining("column: b");
    }

    // Pins DATABASE-HANDLER-ORACLE-5.
    @Test
    @DisplayName(
            "an unexplained NOT NULL column added to an existing tracked table is red with the "
                    + "'Schema-changes forgotten-entry check failed' header, while an index or foreign-key difference "
                    + "is never destructive")
    void anUnexplainedNotNullAddIsRedAndIndexOrForeignKeyDifferencesAreNot() {
        FakeContext red = new FakeContext();
        red.putResource(
                ROOT + "/added-not-null/v1.yaml",
                releaseYaml(List.of(), List.of(), snapshot("kekrop_t", List.of("a"))));
        FakeContext green = new FakeContext();
        green.putResource(
                ROOT + "/index-fk-only/v1.yaml",
                releaseYaml(List.of(), List.of(), snapshot("kekrop_t", List.of("a"))));

        Map<String, SnapshotTable> withNotNullColumn =
                Map.of(
                        "kekrop_t",
                        table(
                                new ColumnShape("a", ColumnType.STRING, 255, -1, -1, false),
                                new ColumnShape("b", ColumnType.LONG, -1, -1, -1, true)));
        Map<String, SnapshotTable> withIndexAndForeignKey =
                Map.of(
                        "kekrop_t",
                        new SnapshotTable(
                                List.of(
                                        new ColumnShape(
                                                "a", ColumnType.STRING, 255, -1, -1, false)),
                                List.of(new SnapshotTable.Index(List.of("a"), true, "")),
                                List.of(new SnapshotTable.ForeignKey("a", "kekrop_other"))));

        assertThatThrownBy(() -> ForgottenEntryOracle.checkAll(red, withNotNullColumn))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(
                        "Schema-changes forgotten-entry check failed for database 'added-not-null'")
                .hasMessageContaining("1 destructive difference(s)")
                .hasMessageContaining("Suggested change-log entry text");
        assertThatCode(() -> ForgottenEntryOracle.checkAll(green, withIndexAndForeignKey))
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-ORACLE-11.
    @Test
    @DisplayName(
            "both snapshot artifacts are written on every build even when a release exists: the text one "
                    + "with table / column / index / foreignKey lines, the structured one as current-model.yaml")
    void bothSnapshotArtifactsAreWrittenWithTheDocumentedLinesWhateverTheReleaseState() {
        FakeContext ctx = new FakeContext();
        String db = "artifacts";
        ctx.putResource(
                ROOT + "/" + db + "/v1.yaml",
                releaseYaml(List.of(), List.of(), snapshot("kekrop_t", List.of("a"))));
        Map<String, SnapshotTable> currentModel =
                Map.of(
                        "kekrop_t",
                        new SnapshotTable(
                                List.of(
                                        new ColumnShape("a", ColumnType.STRING, 255, -1, -1, false),
                                        new ColumnShape("b", ColumnType.DECIMAL, -1, 12, 3, false)),
                                List.of(new SnapshotTable.Index(List.of("a", "b"), true, "b > 0")),
                                List.of(new SnapshotTable.ForeignKey("b", "kekrop_other"))));

        ForgottenEntryOracle.checkAll(ctx, currentModel);

        String text =
                new String(
                        ctx.registeredBuildArtifacts().get("schema-changes/" + db + "/snapshot"),
                        StandardCharsets.UTF_8);
        assertThat(text)
                .isEqualTo(
                        """
                        table kekrop_t
                          column a type=STRING length=255 precision=-1 scale=-1 notNull=false
                          column b type=DECIMAL length=-1 precision=12 scale=3 notNull=false
                          index columns=[a, b] unique=true where=b > 0
                          foreignKey column=b referencedTable=kekrop_other
                        """);
        byte[] structured =
                ctx.registeredBuildArtifacts().get("schema-changes/" + db + "/current-model.yaml");
        assertThat(structured).isNotNull();
        assertThat(
                        new Yaml()
                                .<Map<String, Object>>load(
                                        new String(structured, StandardCharsets.UTF_8)))
                .containsOnlyKeys("kekrop_t");
        assertThat(ctx.registeredResources().keySet())
                .noneMatch(
                        path -> path.endsWith("/snapshot") || path.endsWith("current-model.yaml"));
    }

    /** A fresh context holding the release and the pending entries the test above applies in order. */
    @NotNull
    private static FakeContext entriesAppliedContext() {
        FakeContext ctx = new FakeContext();
        String db = "entries-applied";
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.putAll(
                snapshotFull(
                        "kekrop_t",
                        List.of(
                                new ColumnShape("a", ColumnType.LONG, -1, -1, -1, false),
                                new ColumnShape("b", ColumnType.STRING, 255, -1, -1, false),
                                new ColumnShape("d", ColumnType.STRING, 255, -1, -1, false))));
        snapshot.putAll(snapshot("kekrop_old", List.of("x")));
        snapshot.putAll(snapshot("kekrop_dropped", List.of("y")));
        ctx.putResource(ROOT + "/" + db + "/v1.yaml", releaseYaml(List.of(), List.of(), snapshot));
        ctx.putResource(
                ROOT + "/" + db + "/current.yaml",
                currentYaml(
                        List.of(
                                entry(
                                        "e1",
                                        "rename-column",
                                        fields("table", "kekrop_t", "from", "a", "to", "a2")),
                                entry(
                                        "e2",
                                        "change-type",
                                        fields(
                                                "table",
                                                "kekrop_t",
                                                "column",
                                                "b",
                                                "to",
                                                fields("type", "LONG"),
                                                "using",
                                                "b::bigint")),
                                entry(
                                        "e3",
                                        "add-column",
                                        fields(
                                                "table",
                                                "kekrop_t",
                                                "column",
                                                fields(
                                                        "name", "c", "type", "STRING", "length", 20,
                                                        "notNull", true),
                                                "fill",
                                                "random-uuid")),
                                entry(
                                        "e4",
                                        "java",
                                        fields(
                                                "class",
                                                "com.acme.Migrate",
                                                "affects",
                                                fields(
                                                        "table",
                                                        "kekrop_t",
                                                        "column",
                                                        "a2",
                                                        "type",
                                                        "DECIMAL",
                                                        "precision",
                                                        10,
                                                        "scale",
                                                        2,
                                                        "notNull",
                                                        true))),
                                entry(
                                        "e5",
                                        "drop-column",
                                        fields("table", "kekrop_t", "column", "d")),
                                entry(
                                        "e6",
                                        "rename-table",
                                        fields("from", "kekrop_old", "to", "kekrop_new")),
                                entry("e7", "drop-table", fields("table", "kekrop_dropped")))));
        return ctx;
    }

    // --- Fixture-building helpers (mirror SchemaChangeLogGeneratorTest's own)
    // ----------------------------

    @NotNull
    private static SnapshotTable table(@NotNull ColumnShape... columns) {
        return new SnapshotTable(List.of(columns), List.of(), List.of());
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

    /**
     * Builds one table's own {@code snapshot:} entry in the rich, full-column-shape format,
     * defaulting every named column to a plain nullable {@code STRING(255)} shape
     * — for scenarios that only need column EXISTENCE, never an exact type.
     */
    @NotNull
    private static Map<String, Object> snapshot(
            @NotNull String table, @NotNull List<String> columns) {
        List<ColumnShape> shapes = new ArrayList<>();
        for (String column : columns) {
            shapes.add(new ColumnShape(column, ColumnType.STRING, 255, -1, -1, false));
        }
        return snapshotFull(table, shapes);
    }

    /** The same rich format as {@link #snapshot}, but from explicit {@link ColumnShape}s (exact types). */
    @NotNull
    private static Map<String, Object> snapshotFull(
            @NotNull String table, @NotNull List<ColumnShape> columns) {
        List<Map<String, Object>> columnMaps = new ArrayList<>();
        for (ColumnShape column : columns) {
            Map<String, Object> columnMap = new LinkedHashMap<>();
            columnMap.put("name", column.name());
            columnMap.put("type", column.type().name());
            if (column.length() != -1) {
                columnMap.put("length", column.length());
            }
            if (column.precision() != -1) {
                columnMap.put("precision", column.precision());
            }
            if (column.scale() != -1) {
                columnMap.put("scale", column.scale());
            }
            columnMap.put("notNull", column.notNull());
            columnMaps.add(columnMap);
        }
        Map<String, Object> tableShape = new LinkedHashMap<>();
        tableShape.put("columns", columnMaps);
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put(table, tableShape);
        return snapshot;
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
