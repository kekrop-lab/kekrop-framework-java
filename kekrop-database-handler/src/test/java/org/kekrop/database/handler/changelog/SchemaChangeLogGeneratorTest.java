package org.kekrop.database.handler.changelog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.KekropDatabaseException;
import org.yaml.snakeyaml.Yaml;

/**
 * The unit oracle for {@link SchemaChangeLogGenerator#generateAll}, driven against
 * {@link FakeContext} fixture resource trees — never a real {@link org.kekrop.engine.KekropEngine} run
 * (the generated-CODE round-trip into's own runtime model is a separate, real-engine oracle,
 * {@code SchemaChangeLogGeneratorEngineIntegrationTest}).
 * <p>
 * Every release YAML fixture here is built as a plain {@code Map}/{@code List} tree and serialized with
 * SnakeYAML's own {@link Yaml#dump}, then its {@code checksum} is computed the identical way
 * {@link SchemaChangeLogParser} recomputes one — so a fixture is exactly as valid as a real sealed release
 * file would be, never a hand-typed YAML string that happens to parse.
 */
@DisplayName(
        "SchemaChangeLogGenerator.generateAll: reads, validates and bakes kekrop/schema-changes/")
class SchemaChangeLogGeneratorTest {

    private static final String ROOT = "kekrop/schema-changes";
    private static final Yaml YAML = new Yaml();

    // --- Success fixtures: straight line, hotfix branch (two heads), merged history
    // ---------------------

    // Pins DATABASE-HANDLER-CHANGELOG-6, DATABASE-HANDLER-CHANGELOG-9,
    // DATABASE-HANDLER-CHANGELOG-12.
    @Test
    @DisplayName(
            "a straight-line history (root -> v1 -> v2 -> current) validates and bakes one registrar")
    void straightLineHistoryValidatesAndBakes() {
        FakeContext ctx = new FakeContext();
        String db = "straightline";

        ctx.putResource(
                ROOT + "/" + db + "/v1.yaml",
                releaseYaml(
                        List.of(),
                        List.of(
                                entry(
                                        "rename-full-name",
                                        "rename-column",
                                        fields(
                                                "table",
                                                "kekrop_user",
                                                "from",
                                                "full_name",
                                                "to",
                                                "name"))),
                        snapshot("kekrop_user", List.of("id", "name"))));
        ctx.putResource(
                ROOT + "/" + db + "/v2.yaml",
                releaseYaml(
                        List.of("v1"),
                        List.of(
                                entry(
                                        "add-score",
                                        "add-column",
                                        fields(
                                                "table",
                                                "kekrop_user",
                                                "column",
                                                fields(
                                                        "name", "score", "type", "LONG", "notNull",
                                                        true),
                                                "fill",
                                                fields("constant", 0)))),
                        snapshot("kekrop_user", List.of("id", "name", "score"))));
        ctx.putResource(
                ROOT + "/" + db + "/current.yaml",
                currentYaml(
                        List.of(
                                entry(
                                        "rename-score",
                                        "rename-column",
                                        fields(
                                                "table",
                                                "kekrop_user",
                                                "from",
                                                "score",
                                                "to",
                                                "points")))));

        assertThatCode(() -> SchemaChangeLogGenerator.generateAll(ctx)).doesNotThrowAnyException();
        String registrarQName = "org.kekrop.database.generated.changelog.ChangeLog_" + db;
        assertThat(ctx.createdClassNames()).containsExactly(registrarQName);
        assertServicesFileListsExactly(ctx, registrarQName);
    }

    // Pins DATABASE-HANDLER-CHANGELOG-10, DATABASE-HANDLER-CHANGELOG-6.
    @Test
    @DisplayName(
            "a hotfix branch (two releases sealed independently on top of one root) validates, "
                    + "current.yaml checked against the UNION of both heads' declared snapshots")
    void hotfixBranchValidates() {
        FakeContext ctx = new FakeContext();
        String db = "hotfix";

        ctx.putResource(
                ROOT + "/" + db + "/v1.yaml",
                releaseYaml(List.of(), List.of(), snapshot("kekrop_user", List.of("id", "name"))));
        // Two independent releases on top of v1 — NEITHER names the other, so both are heads.
        ctx.putResource(
                ROOT + "/" + db + "/v1-1.yaml",
                releaseYaml(
                        List.of("v1"),
                        List.of(
                                entry(
                                        "drop-legacy",
                                        "drop-column",
                                        fields("table", "kekrop_user", "column", "name"))),
                        snapshot("kekrop_user", List.of("id"))));
        ctx.putResource(
                ROOT + "/" + db + "/v2.yaml",
                releaseYaml(
                        List.of("v1"),
                        List.of(
                                entry(
                                        "add-email",
                                        "add-column",
                                        fields(
                                                "table",
                                                "kekrop_user",
                                                "column",
                                                fields(
                                                        "name",
                                                        "email_count",
                                                        "type",
                                                        "LONG",
                                                        "notNull",
                                                        true),
                                                "fill",
                                                fields("constant", 0)))),
                        snapshot("kekrop_user", List.of("id", "name", "email_count"))));
        // current.yaml references a column only v1-1's own head declares ("id") AND one only v2's
        // own head
        // declares ("email_count") — passes only if BOTH heads' snapshots are merged, not just one.
        ctx.putResource(
                ROOT + "/" + db + "/current.yaml",
                currentYaml(
                        List.of(
                                entry(
                                        "rename-id-marker",
                                        "rename-column",
                                        fields(
                                                "table",
                                                "kekrop_user",
                                                "from",
                                                "id",
                                                "to",
                                                "id_marker")),
                                entry(
                                        "rename-email-count",
                                        "rename-column",
                                        fields(
                                                "table",
                                                "kekrop_user",
                                                "from",
                                                "email_count",
                                                "to",
                                                "email_total")))));

        assertThatCode(() -> SchemaChangeLogGenerator.generateAll(ctx)).doesNotThrowAnyException();
        assertThat(ctx.createdClassNames())
                .containsExactly("org.kekrop.database.generated.changelog.ChangeLog_" + db);
    }

    // Pins DATABASE-HANDLER-CHANGELOG-10, DATABASE-HANDLER-CHANGELOG-6.
    @Test
    @DisplayName(
            "a merged history (a release sealed with TWO 'after' parents) validates, current.yaml "
                    + "checked against the single merge release's own declared snapshot")
    void mergedHistoryValidates() {
        FakeContext ctx = new FakeContext();
        String db = "merged";

        ctx.putResource(
                ROOT + "/" + db + "/v1.yaml",
                releaseYaml(List.of(), List.of(), snapshot("kekrop_user", List.of("id"))));
        ctx.putResource(
                ROOT + "/" + db + "/v1-1.yaml",
                releaseYaml(
                        List.of("v1"),
                        List.of(),
                        snapshot("kekrop_user", List.of("id", "hotfix_column"))));
        ctx.putResource(
                ROOT + "/" + db + "/v2.yaml",
                releaseYaml(
                        List.of("v1"),
                        List.of(),
                        snapshot("kekrop_user", List.of("id", "feature_column"))));
        // The merge release declares: [v1-1, v2] —'s own "two after a hotfix branch is
        // merged" shape — and its OWN declared snapshot consolidates both lines.
        ctx.putResource(
                ROOT + "/" + db + "/v3.yaml",
                releaseYaml(
                        List.of("v1-1", "v2"),
                        List.of(),
                        snapshot("kekrop_user", List.of("id", "hotfix_column", "feature_column"))));
        ctx.putResource(
                ROOT + "/" + db + "/current.yaml",
                currentYaml(
                        List.of(
                                entry(
                                        "drop-hotfix-column",
                                        "drop-column",
                                        fields(
                                                "table",
                                                "kekrop_user",
                                                "column",
                                                "hotfix_column")))));

        assertThatCode(() -> SchemaChangeLogGenerator.generateAll(ctx)).doesNotThrowAnyException();
        assertThat(ctx.createdClassNames())
                .containsExactly("org.kekrop.database.generated.changelog.ChangeLog_" + db);
    }

    // Pins DATABASE-HANDLER-CHANGELOG-12.
    @Test
    @DisplayName("no 'kekrop/schema-changes' resource root at all is a no-op (the common case)")
    void noSchemaChangesRootIsANoOp() {
        FakeContext ctx = new FakeContext();

        assertThatCode(() -> SchemaChangeLogGenerator.generateAll(ctx)).doesNotThrowAnyException();
        assertThat(ctx.createdClassNames()).isEmpty();
        assertThat(ctx.registeredResources()).isEmpty();
    }

    // Pins DATABASE-HANDLER-CHANGELOG-12.
    @Test
    @DisplayName(
            "every generated registrar this run is listed "
                    + "in one META-INF/services resource, sorted, deterministic regardless of directory order")
    void servicesFileListsEveryGeneratedRegistrarSorted() {
        FakeContext ctx = new FakeContext();
        // Two independent, unrelated databases with no entries at all — deliberately the simplest
        // possible
        // fixture, since this test is about the AGGREGATE services file, not per-database
        // validation
        // (already covered by the other fixtures in this class).
        ctx.putResource(
                ROOT + "/zdb/v1.yaml",
                releaseYaml(List.of(), List.of(), snapshot("t", List.of("id"))));
        ctx.putResource(
                ROOT + "/adb/v1.yaml",
                releaseYaml(List.of(), List.of(), snapshot("t", List.of("id"))));

        assertThatCode(() -> SchemaChangeLogGenerator.generateAll(ctx)).doesNotThrowAnyException();

        String adbRegistrar = "org.kekrop.database.generated.changelog.ChangeLog_adb";
        String zdbRegistrar = "org.kekrop.database.generated.changelog.ChangeLog_zdb";
        assertThat(ctx.createdClassNames()).containsExactlyInAnyOrder(adbRegistrar, zdbRegistrar);
        assertServicesFileListsExactly(ctx, adbRegistrar, zdbRegistrar);
    }

    /**
     * Asserts the {@code META-INF/services} resource for {@code ChangeLogRegistrar} was registered exactly
     * once, containing exactly {@code expectedRegistrarQNames} — one per line, sorted, a trailing newline —
     * never a raw filesystem read: {@link FakeContext} never touches a real classesDir, so this reads the
     * in-memory registration {@link SchemaChangeLogGenerator#generateAll} made via
     * {@link org.kekrop.engine.Context#registerResource}.
     */
    private static void assertServicesFileListsExactly(
            @NotNull FakeContext ctx, @NotNull String... expectedRegistrarQNames) {
        byte[] content =
                ctx.registeredResources()
                        .get(SchemaChangeLogGenerator.CHANGE_LOG_REGISTRAR_SERVICES_PATH);
        assertThat(content)
                .as("META-INF/services resource for ChangeLogRegistrar must be registered")
                .isNotNull();
        String[] sorted = expectedRegistrarQNames.clone();
        Arrays.sort(sorted);
        assertThat(new String(content, StandardCharsets.UTF_8))
                .isEqualTo(String.join("\n", sorted) + "\n");
    }

    // --- Failure fixtures: one per validation category -------------------------------------------

    // Pins DATABASE-HANDLER-CHANGELOG-2.
    @Test
    @DisplayName("malformed YAML syntax fails the build naming the file")
    void malformedYamlSyntaxFails() {
        FakeContext ctx = new FakeContext();
        ctx.putResource(
                ROOT + "/broken/current.yaml",
                "- id: oops\n  rename-column: [this is not a mapping");

        assertThatThrownBy(() -> SchemaChangeLogGenerator.generateAll(ctx))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("broken")
                .hasMessageContaining("current.yaml")
                .hasMessageContaining("malformed YAML syntax");
    }

    // Pins DATABASE-HANDLER-CHANGELOG-2.
    @Test
    @DisplayName("an unknown operation kind fails the build naming the entry")
    void unknownOperationKindFails() {
        FakeContext ctx = new FakeContext();
        ctx.putResource(
                ROOT + "/unknown-op/current.yaml",
                currentYaml(
                        List.of(
                                entry(
                                        "bogus",
                                        "frobnicate-table",
                                        fields("table", "kekrop_user")))));

        assertThatThrownBy(() -> SchemaChangeLogGenerator.generateAll(ctx))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("unknown-op")
                .hasMessageContaining("entry 'bogus'")
                .hasMessageContaining("unknown key 'frobnicate-table'");
    }

    // Pins DATABASE-HANDLER-CHANGELOG-6.
    @Test
    @DisplayName(
            "a reference to a table that does not exist at that point of history fails the build")
    void referenceToMissingTableFails() {
        FakeContext ctx = new FakeContext();
        String db = "missing-table";
        ctx.putResource(
                ROOT + "/" + db + "/v1.yaml",
                releaseYaml(List.of(), List.of(), snapshot("kekrop_user", List.of("id"))));
        ctx.putResource(
                ROOT + "/" + db + "/v2.yaml",
                releaseYaml(
                        List.of("v1"),
                        List.of(
                                entry(
                                        "drop-ghost-table",
                                        "drop-table",
                                        fields("table", "kekrop_ghost"))),
                        snapshot("kekrop_user", List.of("id"))));

        assertThatThrownBy(() -> SchemaChangeLogGenerator.generateAll(ctx))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(db)
                .hasMessageContaining("release 'v2'")
                .hasMessageContaining("entry 'drop-ghost-table'")
                .hasMessageContaining("table 'kekrop_ghost'")
                .hasMessageContaining("does not exist at this point of history");
    }

    // Pins DATABASE-HANDLER-CHANGELOG-6.
    @Test
    @DisplayName(
            "a reference to a column that does not exist at that point of history fails the build")
    void referenceToMissingColumnFails() {
        FakeContext ctx = new FakeContext();
        String db = "missing-column";
        ctx.putResource(
                ROOT + "/" + db + "/v1.yaml",
                releaseYaml(List.of(), List.of(), snapshot("kekrop_user", List.of("id"))));
        ctx.putResource(
                ROOT + "/" + db + "/v2.yaml",
                releaseYaml(
                        List.of("v1"),
                        List.of(
                                entry(
                                        "drop-ghost-column",
                                        "drop-column",
                                        fields("table", "kekrop_user", "column", "ghost"))),
                        snapshot("kekrop_user", List.of("id"))));

        assertThatThrownBy(() -> SchemaChangeLogGenerator.generateAll(ctx))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("column 'ghost'")
                .hasMessageContaining("does not exist at this point of history");
    }

    // Pins DATABASE-HANDLER-CHANGELOG-3.
    @Test
    @DisplayName("a duplicate entry id within one file fails the build")
    void duplicateEntryIdFails() {
        FakeContext ctx = new FakeContext();
        ctx.putResource(
                ROOT + "/dupe/current.yaml",
                currentYaml(
                        List.of(
                                entry("dup", "drop-table", fields("table", "kekrop_a")),
                                entry("dup", "drop-table", fields("table", "kekrop_b")))));

        assertThatThrownBy(() -> SchemaChangeLogGenerator.generateAll(ctx))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("dupe")
                .hasMessageContaining("duplicate entry id 'dup'");
    }

    // Pins DATABASE-HANDLER-YAML-10.
    @Test
    @DisplayName(
            "a sealed release whose recorded checksum no longer matches its content fails the build")
    void checksumMismatchFails() {
        FakeContext ctx = new FakeContext();
        String db = "tampered";
        String validYaml =
                releaseYaml(List.of(), List.of(), snapshot("kekrop_user", List.of("id")));
        // Corrupt the checksum's own recorded value while leaving the rest of the file intact —
        // simulating
        // a hand edit of an already-sealed file.
        String tampered = validYaml.replaceFirst("checksum: '?[0-9a-f]+'?", "checksum: 'deadbeef'");
        ctx.putResource(ROOT + "/" + db + "/v1.yaml", tampered);

        assertThatThrownBy(() -> SchemaChangeLogGenerator.generateAll(ctx))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(db)
                .hasMessageContaining("v1.yaml")
                .hasMessageContaining("does not match its content");
    }

    // Pins DATABASE-HANDLER-CHANGELOG-4.
    @Test
    @DisplayName("'after' naming a missing release fails the build")
    void afterNamingMissingReleaseFails() {
        FakeContext ctx = new FakeContext();
        String db = "orphan";
        ctx.putResource(
                ROOT + "/" + db + "/v2.yaml",
                releaseYaml(
                        List.of("v1-never-existed"),
                        List.of(),
                        snapshot("kekrop_user", List.of("id"))));

        assertThatThrownBy(() -> SchemaChangeLogGenerator.generateAll(ctx))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(db)
                .hasMessageContaining("release 'v2'")
                .hasMessageContaining("after names unknown release 'v1-never-existed'");
    }

    // Pins DATABASE-HANDLER-CHANGELOG-5.
    @Test
    @DisplayName("a cycle in 'after' fails the build")
    void cycleInAfterFails() {
        FakeContext ctx = new FakeContext();
        String db = "cyclic";
        ctx.putResource(
                ROOT + "/" + db + "/v1.yaml",
                releaseYaml(List.of("v2"), List.of(), snapshot("kekrop_user", List.of("id"))));
        ctx.putResource(
                ROOT + "/" + db + "/v2.yaml",
                releaseYaml(List.of("v1"), List.of(), snapshot("kekrop_user", List.of("id"))));

        assertThatThrownBy(() -> SchemaChangeLogGenerator.generateAll(ctx))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(db)
                .hasMessageContaining("cycle in 'after'");
    }

    // Pins DATABASE-HANDLER-CHANGELOG-5.
    @Test
    @DisplayName(
            "a cycle reached through a non-cyclic prefix reports ONLY the actual cycle, never the "
                    + "reaching prefix")
    void cycleDiagnosticTrimsNonCyclicPrefix() {
        FakeContext ctx = new FakeContext();
        String db = "cyclic-with-prefix";
        // v0 -> v1 -> v2 -> v1: v0 itself never repeats — it only REACHES the v1/v2 cycle, it is
        // not part
        // of it. The reported cycle must read "v1 -> v2 -> v1", never "v0 -> v1 -> v2 -> v1".
        ctx.putResource(
                ROOT + "/" + db + "/v0.yaml",
                releaseYaml(List.of("v1"), List.of(), snapshot("kekrop_user", List.of("id"))));
        ctx.putResource(
                ROOT + "/" + db + "/v1.yaml",
                releaseYaml(List.of("v2"), List.of(), snapshot("kekrop_user", List.of("id"))));
        ctx.putResource(
                ROOT + "/" + db + "/v2.yaml",
                releaseYaml(List.of("v1"), List.of(), snapshot("kekrop_user", List.of("id"))));

        assertThatThrownBy(() -> SchemaChangeLogGenerator.generateAll(ctx))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("cycle in 'after': v1 -> v2 -> v1")
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain("v0 -> v1"));
    }

    // --- adversarial additions ------------------------------------------------------------------

    // Pins DATABASE-HANDLER-CHANGELOG-8.
    @Test
    @DisplayName(
            "rename-column into a name that already exists on the same table is "
                    + "NOT flagged — the two columns silently collapse into one Set entry instead of failing the "
                    + "build, unlike add-column's own duplicate-name check on the identical table")
    void renameColumnIntoAnAlreadyExistingColumnNameIsNotDetected() {
        FakeContext ctx = new FakeContext();
        String db = "rename-collision-column";
        ctx.putResource(
                ROOT + "/" + db + "/v1.yaml",
                releaseYaml(List.of(), List.of(), snapshot("kekrop_user", List.of("id", "name"))));
        // Renaming 'name' to 'id' on a table that already HAS an 'id' column — a real database
        // would
        // reject this rename outright (duplicate physical column name); this validator does not.
        ctx.putResource(
                ROOT + "/" + db + "/v2.yaml",
                releaseYaml(
                        List.of("v1"),
                        List.of(
                                entry(
                                        "rename-name-to-id",
                                        "rename-column",
                                        fields(
                                                "table",
                                                "kekrop_user",
                                                "from",
                                                "name",
                                                "to",
                                                "id"))),
                        snapshot("kekrop_user", List.of("id"))));

        assertThatThrownBy(() -> SchemaChangeLogGenerator.generateAll(ctx))
                .as(
                        "renaming a column onto an already-existing column name must fail the build — it "
                                + "currently does not")
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("already exists");
    }

    // Pins DATABASE-HANDLER-CHANGELOG-8.
    @Test
    @DisplayName(
            "rename-table into a name that already exists silently OVERWRITES the "
                    + "target table's own tracked columns in the DAG simulation, corrupting later existence checks")
    void renameTableIntoAnAlreadyExistingTableNameCorruptsLaterExistenceChecks() {
        FakeContext ctx = new FakeContext();
        String db = "rename-collision-table";
        // Two independent tables, 'kekrop_source' and 'kekrop_target' — the latter carries its own
        // column 'marker' that must stay visible to every later entry.
        ctx.putResource(
                ROOT + "/" + db + "/v1.yaml",
                releaseYaml(
                        List.of(),
                        List.of(),
                        mergeSnapshots(
                                snapshot("kekrop_source", List.of("id")),
                                snapshot("kekrop_target", List.of("marker")))));
        // v2 renames kekrop_source -> kekrop_target (already exists!); the write side would collide
        // in
        // any real database, but the validator's own DAG simulation just overwrites the tracked
        // entry —
        // then a THIRD release that legitimately still expects 'kekrop_target.marker' to exist
        // silently
        // fails to notice it was dropped by the overwrite (or the reverse: a genuine drop of the
        // original 'marker' goes unnoticed because the simulation never distinguished the two
        // tables
        // once merged under one name).
        ctx.putResource(
                ROOT + "/" + db + "/v2.yaml",
                releaseYaml(
                        List.of("v1"),
                        List.of(
                                entry(
                                        "rename-source-to-target",
                                        "rename-table",
                                        fields("from", "kekrop_source", "to", "kekrop_target"))),
                        snapshot("kekrop_target", List.of("id", "marker"))));

        assertThatThrownBy(() -> SchemaChangeLogGenerator.generateAll(ctx))
                .as(
                        "renaming a table onto an already-existing table name must fail the build — it "
                                + "currently does not, and silently discards the pre-existing target table's own "
                                + "tracked columns instead")
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("already exists");
    }

    // Pins DATABASE-HANDLER-YAML-10.
    @Test
    @DisplayName(
            "a sealed release edited AFTER sealing — content changed, the recorded checksum "
                    + "field left untouched — is still caught by recomputation (complements the direct "
                    + "checksum-field-tamper fixture above with the more realistic 'someone hand-edited an entry' "
                    + "scenario)")
    void sealedReleaseContentTamperedAfterSealingLeavingChecksumFieldUntouchedIsDetected() {
        FakeContext ctx = new FakeContext();
        String db = "content-tampered";
        String validYaml =
                releaseYaml(
                        List.of(),
                        List.of(entry("seed", "drop-table", fields("table", "kekrop_ghost"))),
                        snapshot("kekrop_user", List.of("id")));
        // Change the sealed entry's own table name post-seal — the recorded 'checksum:' line is
        // left
        // completely untouched, unlike checksumMismatchFails() above which corrupts the checksum
        // itself.
        String tamperedContent = validYaml.replace("kekrop_ghost", "kekrop_ghost_edited");

        ctx.putResource(ROOT + "/" + db + "/v1.yaml", tamperedContent);

        assertThatThrownBy(() -> SchemaChangeLogGenerator.generateAll(ctx))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(db)
                .hasMessageContaining("v1.yaml")
                .hasMessageContaining("does not match its content");
    }

    // Pins DATABASE-HANDLER-CHANGELOG-5.
    @Test
    @DisplayName(
            "a release naming ITSELF in its own 'after' (a single-node cycle) is caught by "
                    + "the same cycle detector, not merely a multi-node cycle")
    void selfReferencingAfterIsDetectedAsACycle() {
        FakeContext ctx = new FakeContext();
        String db = "self-cycle";
        ctx.putResource(
                ROOT + "/" + db + "/v1.yaml",
                releaseYaml(List.of("v1"), List.of(), snapshot("kekrop_user", List.of("id"))));

        assertThatThrownBy(() -> SchemaChangeLogGenerator.generateAll(ctx))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(db)
                .hasMessageContaining("cycle in 'after': v1 -> v1");
    }

    // Pins DATABASE-HANDLER-CHANGELOG-9.
    @Test
    @DisplayName(
            "a database directory with current.yaml only — no release ever sealed — "
                    + "validates permissively and still bakes a registrar with an empty head/release list")
    void currentYamlOnlyWithNoReleasesEverValidatesAndBakes() {
        FakeContext ctx = new FakeContext();
        String db = "no-releases-yet";
        ctx.putResource(
                ROOT + "/" + db + "/current.yaml",
                currentYaml(
                        List.of(
                                entry(
                                        "first-change",
                                        "rename-column",
                                        fields(
                                                "table",
                                                "kekrop_user",
                                                "from",
                                                "full_name",
                                                "to",
                                                "name")))));

        assertThatCode(() -> SchemaChangeLogGenerator.generateAll(ctx)).doesNotThrowAnyException();
        // sanitize() turns every '-' into '_' (SchemaChangeLogCodegen's own identifier-sanitizing
        // rule) —
        // deliberately NOT "db" verbatim, to also pin that this fixture's own directory name
        // round-trips
        // through the real sanitizer rather than assuming it needs none.
        assertThat(ctx.createdClassNames())
                .containsExactly(
                        "org.kekrop.database.generated.changelog.ChangeLog_no_releases_yet");
    }

    // --- facts the tests above pin only in part ------------------------------------

    // Pins DATABASE-HANDLER-CHANGELOG-1.
    @Test
    @DisplayName(
            "every violation across the whole tree - several databases, several files - is collected "
                    + "into ONE exception: 'schema-changes validation failed with <n> violation(s):' then one "
                    + "'  - <violation>' line each, naming database and file")
    void allViolationsAcrossTheWholeTreeAreCollectedIntoOneException() {
        FakeContext ctx = new FakeContext();
        ctx.putResource(
                ROOT + "/alpha/current.yaml",
                "- id: oops\n  rename-column: [this is not a mapping");
        ctx.putResource(
                ROOT + "/beta/current.yaml",
                currentYaml(
                        List.of(
                                entry("dup", "drop-table", fields("table", "kekrop_a")),
                                entry("dup", "drop-table", fields("table", "kekrop_b")))));
        ctx.putResource(
                ROOT + "/gamma/v2.yaml",
                releaseYaml(
                        List.of("v1-missing"), List.of(), snapshot("kekrop_user", List.of("id"))));

        assertThatThrownBy(() -> SchemaChangeLogGenerator.generateAll(ctx))
                .isInstanceOf(KekropDatabaseException.class)
                .satisfies(e -> {
                    String[] lines = e.getMessage().split("\n");
                    assertThat(lines[0])
                            .isEqualTo("schema-changes validation failed with 3 violation(s):");
                    // one "  - " line per violation; the SnakeYAML syntax-error text spans several
                    // lines
                    assertThat(Arrays.stream(lines).filter(line -> line.startsWith("  - ")).count())
                            .isEqualTo(3);
                    assertThat(e.getMessage())
                            .contains("database 'alpha'")
                            .contains("current.yaml")
                            .contains("malformed YAML syntax")
                            .contains("database 'beta'")
                            .contains("duplicate entry id 'dup'")
                            .contains("database 'gamma'")
                            .contains("release 'v2'")
                            .contains("after names unknown release 'v1-missing'");
                });
    }

    // Pins DATABASE-HANDLER-CHANGELOG-3.
    @Test
    @DisplayName("a duplicate entry id inside one sealed release file fails the build too")
    void duplicateEntryIdInsideOneReleaseFileFails() {
        FakeContext ctx = new FakeContext();
        String db = "dupe-in-release";
        ctx.putResource(
                ROOT + "/" + db + "/v1.yaml",
                releaseYaml(
                        List.of(),
                        List.of(
                                entry("dup", "drop-table", fields("table", "kekrop_a")),
                                entry("dup", "drop-table", fields("table", "kekrop_b"))),
                        snapshot("kekrop_a", List.of("id"))));

        assertThatThrownBy(() -> SchemaChangeLogGenerator.generateAll(ctx))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(db)
                .hasMessageContaining("v1.yaml")
                .hasMessageContaining("duplicate entry id 'dup'");
    }

    // Pins DATABASE-HANDLER-CHANGELOG-5.
    @Test
    @DisplayName("two separate cycles in one database are reported as ONE cycle, the first found")
    void onlyOneCycleIsReportedPerDatabase() {
        FakeContext ctx = new FakeContext();
        String db = "two-cycles";
        ctx.putResource(
                ROOT + "/" + db + "/v1.yaml",
                releaseYaml(List.of("v2"), List.of(), snapshot("kekrop_user", List.of("id"))));
        ctx.putResource(
                ROOT + "/" + db + "/v2.yaml",
                releaseYaml(List.of("v1"), List.of(), snapshot("kekrop_user", List.of("id"))));
        ctx.putResource(
                ROOT + "/" + db + "/v3.yaml",
                releaseYaml(List.of("v4"), List.of(), snapshot("kekrop_user", List.of("id"))));
        ctx.putResource(
                ROOT + "/" + db + "/v4.yaml",
                releaseYaml(List.of("v3"), List.of(), snapshot("kekrop_user", List.of("id"))));

        assertThatThrownBy(() -> SchemaChangeLogGenerator.generateAll(ctx))
                .isInstanceOf(KekropDatabaseException.class)
                .satisfies(e -> {
                    assertThat(e.getMessage()).contains("1 violation(s)");
                    assertThat(e.getMessage().split("cycle in 'after'", -1)).hasSize(2);
                });
    }

    // Pins DATABASE-HANDLER-CHANGELOG-6.
    @Test
    @DisplayName(
            "entries apply in order over the simulated schema: a column added by one entry can be "
                    + "renamed by a later one but not by an earlier one; change-type and java entries only need "
                    + "their column to exist")
    void entriesApplyInOrderAndChangeTypeAndJavaEntriesOnlyNeedTheColumnToExist() {
        FakeContext inOrder = new FakeContext();
        inOrder.putResource(
                ROOT + "/ordered/v1.yaml",
                releaseYaml(List.of(), List.of(), snapshot("kekrop_user", List.of("id", "name"))));
        inOrder.putResource(
                ROOT + "/ordered/current.yaml",
                currentYaml(
                        List.of(
                                entry(
                                        "add-score",
                                        "add-column",
                                        fields(
                                                "table",
                                                "kekrop_user",
                                                "column",
                                                fields("name", "score", "type", "LONG"),
                                                "fill",
                                                fields("constant", 0))),
                                entry(
                                        "rename-score",
                                        "rename-column",
                                        fields(
                                                "table",
                                                "kekrop_user",
                                                "from",
                                                "score",
                                                "to",
                                                "points")),
                                entry(
                                        "retype-name",
                                        "change-type",
                                        fields(
                                                "table",
                                                "kekrop_user",
                                                "column",
                                                "name",
                                                "to",
                                                fields("type", "STRING", "length", 40),
                                                "using",
                                                "left(name, 40)")),
                                entry(
                                        "java-points",
                                        "java",
                                        fields(
                                                "class",
                                                "com.acme.Migrate",
                                                "affects",
                                                fields(
                                                        "table",
                                                        "kekrop_user",
                                                        "column",
                                                        "points",
                                                        "type",
                                                        "LONG"))))));
        FakeContext reversed = new FakeContext();
        reversed.putResource(
                ROOT + "/reversed/v1.yaml",
                releaseYaml(List.of(), List.of(), snapshot("kekrop_user", List.of("id", "name"))));
        reversed.putResource(
                ROOT + "/reversed/current.yaml",
                currentYaml(
                        List.of(
                                entry(
                                        "rename-score",
                                        "rename-column",
                                        fields(
                                                "table",
                                                "kekrop_user",
                                                "from",
                                                "score",
                                                "to",
                                                "points")),
                                entry(
                                        "add-score",
                                        "add-column",
                                        fields(
                                                "table",
                                                "kekrop_user",
                                                "column",
                                                fields("name", "score", "type", "LONG"),
                                                "fill",
                                                fields("constant", 0))))));
        FakeContext missingColumns = new FakeContext();
        missingColumns.putResource(
                ROOT + "/missing/v1.yaml",
                releaseYaml(List.of(), List.of(), snapshot("kekrop_user", List.of("id"))));
        missingColumns.putResource(
                ROOT + "/missing/current.yaml",
                currentYaml(
                        List.of(
                                entry(
                                        "retype-ghost",
                                        "change-type",
                                        fields(
                                                "table",
                                                "kekrop_user",
                                                "column",
                                                "ghost",
                                                "to",
                                                fields("type", "STRING"),
                                                "using",
                                                "ghost::text")),
                                entry(
                                        "java-ghost",
                                        "java",
                                        fields(
                                                "class",
                                                "com.acme.Migrate",
                                                "affects",
                                                fields(
                                                        "table",
                                                        "kekrop_user",
                                                        "column",
                                                        "phantom",
                                                        "type",
                                                        "LONG"))))));

        assertThatCode(() -> SchemaChangeLogGenerator.generateAll(inOrder))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> SchemaChangeLogGenerator.generateAll(reversed))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("entry 'rename-score'")
                .hasMessageContaining("column 'score'")
                .hasMessageContaining("does not exist at this point of history");
        assertThatThrownBy(() -> SchemaChangeLogGenerator.generateAll(missingColumns))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("entry 'retype-ghost'")
                .hasMessageContaining("column 'ghost'")
                .hasMessageContaining("entry 'java-ghost'")
                .hasMessageContaining("column 'phantom'");
    }

    // Pins DATABASE-HANDLER-CHANGELOG-8.
    @Test
    @DisplayName(
            "add-column of a column that already exists on the table fails the build, like a rename onto "
                    + "an existing name")
    void addColumnOfAnAlreadyExistingColumnFailsTheBuild() {
        FakeContext ctx = new FakeContext();
        String db = "add-existing";
        ctx.putResource(
                ROOT + "/" + db + "/v1.yaml",
                releaseYaml(List.of(), List.of(), snapshot("kekrop_user", List.of("id", "name"))));
        ctx.putResource(
                ROOT + "/" + db + "/current.yaml",
                currentYaml(
                        List.of(
                                entry(
                                        "add-name-again",
                                        "add-column",
                                        fields(
                                                "table",
                                                "kekrop_user",
                                                "column",
                                                fields("name", "name", "type", "LONG"),
                                                "fill",
                                                fields("constant", 0))))));

        assertThatThrownBy(() -> SchemaChangeLogGenerator.generateAll(ctx))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(db)
                .hasMessageContaining("entry 'add-name-again'")
                .hasMessageContaining("add-column 'name' on table 'kekrop_user' already exists");
    }

    // Pins DATABASE-HANDLER-CHANGELOG-9.
    @Test
    @DisplayName(
            "the baked class is ChangeLog_<sanitized name>: every non-identifier character becomes '_' and "
                    + "an underscore prefixes a name whose first character cannot start an identifier")
    void theRegistrarNameIsTheSanitizedDatabaseName() {
        FakeContext ctx = new FakeContext();
        ctx.putResource(ROOT + "/my-db/current.yaml", currentYaml(List.of()));
        ctx.putResource(ROOT + "/1st/current.yaml", currentYaml(List.of()));

        assertThatCode(() -> SchemaChangeLogGenerator.generateAll(ctx)).doesNotThrowAnyException();

        assertThat(ctx.createdClassNames())
                .containsExactlyInAnyOrder(
                        "org.kekrop.database.generated.changelog.ChangeLog_my_db",
                        "org.kekrop.database.generated.changelog.ChangeLog__1st");
    }

    // --- Fixture-building helpers: build plain Map/List trees, serialize with the real SnakeYAML
    // dumper ---

    private static String releaseYaml(
            List<String> after, List<Map<String, Object>> entries, Map<String, Object> snapshot) {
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

    private static String currentYaml(List<Map<String, Object>> entries) {
        return YAML.dump(entries);
    }

    private static Map<String, Object> entry(
            String id, String operationKey, Map<String, Object> operationFields) {
        Map<String, Object> node = new LinkedHashMap<>();
        node.put("id", id);
        node.put(operationKey, operationFields);
        return node;
    }

    /**
     * Builds one table's own {@code snapshot:} entry in the rich, full-column-shape format. Every named column defaults
     * to a plain nullable {@code STRING(255)} shape: this suite's own scenarios test change-log EXISTENCE/
     * validation, never's type-mismatch diff, so the exact type never matters here — only that the
     * new parser accepts a well-formed rich shape.
     */
    private static Map<String, Object> snapshot(String table, List<String> columns) {
        List<Map<String, Object>> columnShapes = new ArrayList<>();
        for (String column : columns) {
            columnShapes.add(
                    fields("name", column, "type", "STRING", "length", 255, "notNull", false));
        }
        Map<String, Object> tableShape = new LinkedHashMap<>();
        tableShape.put("columns", columnShapes);
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put(table, tableShape);
        return snapshot;
    }

    /** Merges two or more single-table {@link #snapshot} results into one multi-table snapshot map. */
    @SafeVarargs
    private static Map<String, Object> mergeSnapshots(Map<String, Object>... snapshots) {
        Map<String, Object> merged = new LinkedHashMap<>();
        for (Map<String, Object> snapshot : snapshots) {
            merged.putAll(snapshot);
        }
        return merged;
    }

    private static Map<String, Object> fields(Object... keyValuePairs) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keyValuePairs.length; i += 2) {
            map.put((String) keyValuePairs[i], keyValuePairs[i + 1]);
        }
        return map;
    }
}
