package org.kekrop.database.handler.changelog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.CopyOption;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.core.changelog.ChangeLog;
import org.kekrop.database.core.changelog.ChangeLogEntry;
import org.kekrop.database.core.changelog.ChangeLogOperation;
import org.kekrop.database.core.changelog.ChangeLogRegistrar;
import org.kekrop.database.core.changelog.ChangeLogRegistry;
import org.kekrop.database.core.changelog.ChangeLogRelease;
import org.kekrop.database.handler.EngineTestClassLoaders;
import org.kekrop.database.handler.fixture.ValidEntity;
import org.kekrop.database.handler.fixture.ValidFillEntity;
import org.kekrop.database.handler.fixture.ValidTypedFillEntity;
import org.kekrop.engine.KekropEngine;
import org.yaml.snakeyaml.Yaml;

/**
 * The end-to-end oracle: a real {@link KekropEngine} run over a compiled
 * {@code @Table} entity fixture ({@code ValidEntity} — needed since both to give {@link
 * org.kekrop.database.handler.TableHandler} something to dispatch on and, via {@code
 * TableHandler#runComplete}, to seed the current-model side of the forgotten-entry oracle every
 * fixture release/entry below must stay consistent with — see this class's own inline comments) PLUS a real
 * {@code kekrop/schema-changes/} resource tree staged directly under {@code classesDir}, proving:
 * <ul>
 *   <li>the generated {@code ChangeLog_<database>} class verifies clean with the JDK's {@code
 *       ClassFile.verify} before it is ever loaded (the mandatory execution-oracle convention, {@code
 *       qa/project_patterns.md});</li>
 *   <li>reflectively instantiating it and calling {@code registerAll} round-trips into's own
 *       neutral runtime model — {@link ChangeLogRegistry#discoverAndResolve} returns a {@link ChangeLog}
 *       carrying the exact database name, head, release ({@code after}/entries/checksum) and current-entry
 *       shape the YAML fixture declared;</li>
 *   <li>The generated registrar's own {@code
 *       META-INF/services/org.kekrop.database.core.changelog.ChangeLogRegistrar} entry is materialized
 *       under {@code classesDir} and is discoverable via a REAL {@code java.util.ServiceLoader.load} call
 *       — never only via the direct reflective instantiation above, which would pass even if the services
 *       resource were never written at all;</li>
 *   <li>a build whose {@code kekrop/schema-changes/} tree carries a genuine violation (here: a cycle in
 *       {@code after}) fails the real engine run the identical way the {@link FakeContext}-driven unit
 *       suite already proved in isolation ({@code SchemaChangeLogGeneratorTest}) — proving the wiring from
 *       {@code TableHandler.handle} through to a real build failure, not only the validator itself.</li>
 * </ul>
 */
@DisplayName("generated ChangeLogRegistrar round-trips into the schema runtime model")
class SchemaChangeLogGeneratorEngineIntegrationTest {

    private static final Yaml YAML = new Yaml();

    // Pins DATABASE-HANDLER-CHANGELOG-9.
    @Test
    @DisplayName(
            "a real engine run bakes a verifiable, loadable ChangeLogRegistrar that registers the "
                    + "exact ChangeLog the YAML fixture declared")
    void generatedRegistrarRoundTripsIntoSe3Model(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, ValidEntity.class);
        String db = "roundtrip";

        // The release's own table/column MUST correspond to ValidEntity's REAL physical
        // shape (table "kekrop_valid_entity", snake_case of its simple name) once current.yaml's
        // own
        // rename-column has applied — otherwise the forgotten-entry oracle now dispatched from
        // TableHandler#runComplete alongside this generator would see "legacy_name" (pre-rename) or
        // "name" (post-rename) as a genuinely dropped/added column with no covering entry and fail
        // the
        // whole engine run. "name" is ValidEntity's own real @Attribute; "legacy_name" is this
        // fixture's
        // own stand-in for what the column used to be called before the rename this test exercises.
        Map<String, Object> snapshot =
                richSnapshot(Map.of("kekrop_valid_entity", List.of("legacy_name")));
        Map<String, Object> releasePayload = new LinkedHashMap<>();
        releasePayload.put("after", List.of());
        releasePayload.put("entries", List.of());
        releasePayload.put("snapshot", snapshot);
        String checksum = CanonicalJson.sha256Hex(CanonicalJson.canonicalize(releasePayload));
        Map<String, Object> releaseFile = new LinkedHashMap<>();
        releaseFile.put("after", List.of());
        releaseFile.put("checksum", checksum);
        releaseFile.put("snapshot", snapshot);
        releaseFile.put("entries", List.of());
        writeResource(
                classesDir, "kekrop/schema-changes/" + db + "/v1.yaml", YAML.dump(releaseFile));

        Map<String, Object> renameEntry = new LinkedHashMap<>();
        renameEntry.put("id", "rename-id");
        Map<String, Object> renameColumnFields = new LinkedHashMap<>();
        renameColumnFields.put("table", "kekrop_valid_entity");
        renameColumnFields.put("from", "legacy_name");
        renameColumnFields.put("to", "name");
        renameEntry.put("rename-column", renameColumnFields);
        writeResource(
                classesDir,
                "kekrop/schema-changes/" + db + "/current.yaml",
                YAML.dump(List.of(renameEntry)));

        EngineTestClassLoaders.runEngine(classesDir);

        String registrarQName = "org.kekrop.database.generated.changelog.ChangeLog_" + db;
        assertJvmValid(classesDir, registrarQName);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> registrarClass = Class.forName(registrarQName, true, loader);
            ChangeLogRegistrar registrar =
                    (ChangeLogRegistrar) registrarClass.getDeclaredConstructor().newInstance();

            registrar.registerAll();

            ChangeLog changeLog = ChangeLogRegistry.discoverAndResolve(db);
            assertThat(changeLog)
                    .as("ChangeLogRegistry must resolve the just-registered database")
                    .isNotNull();
            assertThat(changeLog.databaseName()).isEqualTo(db);
            assertThat(changeLog.heads()).containsExactly("v1");
            assertThat(changeLog.releases()).hasSize(1);
            ChangeLogRelease release = changeLog.releases().getFirst();
            assertThat(release.id()).isEqualTo("v1");
            assertThat(release.after()).isEmpty();
            assertThat(release.entries()).isEmpty();
            assertThat(release.checksum()).isEqualTo(checksum);

            assertThat(changeLog.current()).hasSize(1);
            ChangeLogEntry entry = changeLog.current().getFirst();
            assertThat(entry.id()).isEqualTo("rename-id");
            assertThat(entry).isInstanceOf(ChangeLogEntry.Declarative.class);
            ChangeLogOperation operation = ((ChangeLogEntry.Declarative) entry).operation();
            assertThat(operation).isInstanceOf(ChangeLogOperation.RenameColumn.class);
            ChangeLogOperation.RenameColumn renameColumn =
                    (ChangeLogOperation.RenameColumn) operation;
            assertThat(renameColumn.table()).isEqualTo("kekrop_valid_entity");
            assertThat(renameColumn.from()).isEqualTo("legacy_name");
            assertThat(renameColumn.to()).isEqualTo("name");
        }
    }

    // Pins DATABASE-HANDLER-CHANGELOG-11, DATABASE-CORE-EVOLUTION-5, DATABASE-CORE-DECLARATIVE-3.
    @Test
    @DisplayName(
            "an add-column entry with fill {constant: N} on a LONG column generates a registrar that "
                    + "verifies, loads, runs, and registers Fill.Constant carrying exactly N")
    void addColumnConstantFillRegistrarLoadsAndRegistersTheConstant(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, ValidFillEntity.class);
        String db = "constantfill";
        writeResource(
                classesDir,
                "kekrop/schema-changes/" + db + "/v1.yaml",
                rootReleaseYaml(Map.of("kekrop_valid_fill_entity", List.of("name"))));
        Map<String, Object> column = new LinkedHashMap<>();
        column.put("name", "score");
        column.put("type", "LONG");
        Map<String, Object> addColumnFields = new LinkedHashMap<>();
        addColumnFields.put("table", "kekrop_valid_fill_entity");
        addColumnFields.put("column", column);
        addColumnFields.put("fill", Map.of("constant", 7));
        Map<String, Object> addEntry = new LinkedHashMap<>();
        addEntry.put("id", "add-score");
        addEntry.put("add-column", addColumnFields);
        writeResource(
                classesDir,
                "kekrop/schema-changes/" + db + "/current.yaml",
                YAML.dump(List.of(addEntry)));

        EngineTestClassLoaders.runEngine(classesDir);

        String registrarQName = "org.kekrop.database.generated.changelog.ChangeLog_" + db;
        assertJvmValid(classesDir, registrarQName);
        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> registrarClass = Class.forName(registrarQName, true, loader);
            ChangeLogRegistrar registrar =
                    (ChangeLogRegistrar) registrarClass.getDeclaredConstructor().newInstance();

            registrar.registerAll();

            ChangeLog changeLog = ChangeLogRegistry.discoverAndResolve(db);
            assertThat(changeLog).isNotNull();
            ChangeLogEntry entry = changeLog.current().getFirst();
            ChangeLogOperation operation = ((ChangeLogEntry.Declarative) entry).operation();
            assertThat(operation).isInstanceOf(ChangeLogOperation.AddColumn.class);
            assertThat(((ChangeLogOperation.AddColumn) operation).fill())
                    .isEqualTo(new ChangeLogOperation.Fill.Constant(7L));
        }
    }

    // Pins DATABASE-HANDLER-CHANGELOG-11, DATABASE-HANDLER-YAML-13.
    @Test
    @DisplayName(
            "an add-column entry with fill {constant: N} on an INT column generates a registrar that "
                    + "verifies, loads, and registers Fill.Constant carrying the Integer N")
    void addColumnIntConstantFillRegistersAnInteger(@TempDir Path classesDir) throws Exception {
        Object value = typedConstantFill(classesDir, "typedint", "quantity", "INT", 7);

        assertThat(value).isInstanceOf(Integer.class).isEqualTo(7);
    }

    // Pins DATABASE-HANDLER-CHANGELOG-11, DATABASE-HANDLER-YAML-13.
    @Test
    @DisplayName(
            "an add-column entry with fill {constant: false} on a BOOL column generates a registrar that "
                    + "verifies, loads, and registers Fill.Constant carrying the Boolean false")
    void addColumnBoolConstantFillRegistersABoolean(@TempDir Path classesDir) throws Exception {
        Object value = typedConstantFill(classesDir, "typedbool", "active", "BOOL", false);

        assertThat(value).isInstanceOf(Boolean.class).isEqualTo(false);
    }

    // Pins DATABASE-HANDLER-CHANGELOG-11, DATABASE-HANDLER-YAML-13.
    @Test
    @DisplayName(
            "an add-column entry with a string fill constant on a STRING column generates a registrar that "
                    + "verifies, loads, and registers Fill.Constant carrying that String")
    void addColumnStringConstantFillRegistersAString(@TempDir Path classesDir) throws Exception {
        Object value = typedConstantFill(classesDir, "typedstring", "label", "STRING", "pending");

        assertThat(value).isInstanceOf(String.class).isEqualTo("pending");
    }

    // Pins DATABASE-HANDLER-CHANGELOG-11, DATABASE-HANDLER-YAML-13.
    @Test
    @DisplayName(
            "an add-column entry with a string fill constant on a TEXT column generates a registrar that "
                    + "verifies, loads, and registers Fill.Constant carrying that String")
    void addColumnTextConstantFillRegistersAString(@TempDir Path classesDir) throws Exception {
        Object value = typedConstantFill(classesDir, "typedtext", "notes", "TEXT", "no notes yet");

        assertThat(value).isInstanceOf(String.class).isEqualTo("no notes yet");
    }

    // Pins DATABASE-HANDLER-CHANGELOG-11, DATABASE-HANDLER-YAML-13.
    @Test
    @DisplayName(
            "an add-column entry with a UUID-string fill constant on a UUID column generates a registrar "
                    + "that verifies, loads, and registers Fill.Constant carrying the java.util.UUID")
    void addColumnUuidConstantFillRegistersAUuid(@TempDir Path classesDir) throws Exception {
        String text = "123e4567-e89b-12d3-a456-426614174000";

        Object value = typedConstantFill(classesDir, "typeduuid", "reference", "UUID", text);

        assertThat(value)
                .isInstanceOf(java.util.UUID.class)
                .isEqualTo(java.util.UUID.fromString(text));
    }

    /** Stages {@link ValidTypedFillEntity} and an {@code add-column} entry with the given constant fill. */
    private static void stageTypedFill(
            @NotNull Path classesDir,
            @NotNull String db,
            @NotNull String columnName,
            @NotNull String type,
            @NotNull Object yamlValue)
            throws Exception {
        copyCompiledClassInto(classesDir, ValidTypedFillEntity.class);
        writeResource(
                classesDir,
                "kekrop/schema-changes/" + db + "/v1.yaml",
                rootReleaseYaml(Map.of("kekrop_valid_typed_fill_entity", List.of("name"))));
        Map<String, Object> column = new LinkedHashMap<>();
        column.put("name", columnName);
        column.put("type", type);
        Map<String, Object> addColumnFields = new LinkedHashMap<>();
        addColumnFields.put("table", "kekrop_valid_typed_fill_entity");
        addColumnFields.put("column", column);
        addColumnFields.put("fill", Map.of("constant", yamlValue));
        Map<String, Object> addEntry = new LinkedHashMap<>();
        addEntry.put("id", "add-" + columnName);
        addEntry.put("add-column", addColumnFields);
        writeResource(
                classesDir,
                "kekrop/schema-changes/" + db + "/current.yaml",
                YAML.dump(List.of(addEntry)));
    }

    // Pins DATABASE-HANDLER-CHANGELOG-11, DATABASE-HANDLER-YAML-15.
    @Test
    @DisplayName(
            "a TEXT fill constant whose modified-UTF-8 encoding exceeds 65535 bytes fails the build with a "
                    + "violation naming the entry, not a code generation crash")
    void anOversizedTextConstantFailsTheBuildWithAViolationNamingTheEntry(@TempDir Path classesDir)
            throws Exception {
        // 21846 euro signs are 3 bytes each (65538 bytes).
        String oversized = "€".repeat(21846);
        stageTypedFill(classesDir, "typedoversized", "notes", "TEXT", oversized);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("typedoversized")
                .hasMessageContaining("add-notes")
                .hasMessageContaining("violation");
    }

    // Pins DATABASE-HANDLER-CHANGELOG-11, DATABASE-HANDLER-YAML-15.
    @Test
    @DisplayName(
            "a TEXT fill constant of exactly 65535 modified-UTF-8 bytes generates a registrar that verifies, "
                    + "loads and registers the constant")
    void aTextConstantAtTheModifiedUtf8LimitIsStillAccepted(@TempDir Path classesDir)
            throws Exception {
        String atLimit = "€".repeat(21845);

        Object value = typedConstantFill(classesDir, "typedatlimit", "notes", "TEXT", atLimit);

        assertThat(value).isEqualTo(atLimit);
    }

    /**
     * Runs the real engine over {@link ValidTypedFillEntity} with one {@code add-column} entry carrying
     * {@code fill: {constant: yamlValue}} for {@code columnName} of {@code type}, verifies the generated
     * registrar with {@code ClassFile.verify}, loads it and returns the value the registered
     * {@code Fill.Constant} carries.
     */
    private static Object typedConstantFill(
            @NotNull Path classesDir,
            @NotNull String db,
            @NotNull String columnName,
            @NotNull String type,
            @NotNull Object yamlValue)
            throws Exception {
        stageTypedFill(classesDir, db, columnName, type, yamlValue);

        EngineTestClassLoaders.runEngine(classesDir);

        String registrarQName = "org.kekrop.database.generated.changelog.ChangeLog_" + db;
        assertJvmValid(classesDir, registrarQName);
        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> registrarClass = Class.forName(registrarQName, true, loader);
            ChangeLogRegistrar registrar =
                    (ChangeLogRegistrar) registrarClass.getDeclaredConstructor().newInstance();

            registrar.registerAll();

            ChangeLog changeLog = ChangeLogRegistry.discoverAndResolve(db);
            assertThat(changeLog).isNotNull();
            ChangeLogOperation operation =
                    ((ChangeLogEntry.Declarative) changeLog.current().getFirst()).operation();
            ChangeLogOperation.Fill fill = ((ChangeLogOperation.AddColumn) operation).fill();
            assertThat(fill).isInstanceOf(ChangeLogOperation.Fill.Constant.class);
            return ((ChangeLogOperation.Fill.Constant) fill).value();
        }
    }

    // Pins DATABASE-HANDLER-CHANGELOG-12.
    @Test
    @DisplayName(
            "the generated registrar's META-INF/services "
                    + "entry is discoverable via a REAL ServiceLoader.load, exactly the way KekropDatabase.open(...) "
                    + "would discover it at runtime — not only via direct reflection")
    void generatedRegistrarIsServiceLoaderDiscoverable(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, ValidEntity.class);
        String db = "serviceloaderfind";
        writeResource(
                classesDir,
                "kekrop/schema-changes/" + db + "/v1.yaml",
                // Must correspond to ValidEntity's REAL physical table/column, or the
                // forgotten-entry oracle (now also dispatched from TableHandler#runComplete) sees
                // it as a
                // dropped table with no covering entry and fails the whole engine run.
                rootReleaseYaml(Map.of("kekrop_valid_entity", List.of("name"))));

        EngineTestClassLoaders.runEngine(classesDir);

        String registrarQName = "org.kekrop.database.generated.changelog.ChangeLog_" + db;
        Path servicesFile =
                classesDir.resolve(
                        "META-INF/services/org.kekrop.database.core.changelog.ChangeLogRegistrar");
        assertThat(servicesFile)
                .as("the services resource must be materialized under classesDir")
                .exists();
        assertThat(Files.readString(servicesFile).strip()).isEqualTo(registrarQName);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            List<String> discoveredClassNames = new ArrayList<>();
            for (ChangeLogRegistrar registrar :
                    ServiceLoader.load(ChangeLogRegistrar.class, loader)) {
                discoveredClassNames.add(registrar.getClass().getName());
            }
            assertThat(discoveredClassNames)
                    .as(
                            "a real java.util.ServiceLoader.load must discover exactly the generated registrar")
                    .containsExactly(registrarQName);
        }
    }

    // Pins DATABASE-HANDLER-CHANGELOG-14.
    @Test
    @DisplayName(
            "a second, unclean engine run (no intervening 'clean') over an "
                    + "UNCHANGED kekrop/schema-changes/ tree now SUCCEEDS — the registrar .class is regenerated "
                    + "correctly and the META-INF/services entry stays intact, still naming the same registrar, "
                    + "proving the runComplete-dispatched SchemaChangeLogGenerator/ForgottenEntryOracle "
                    + "coexists cleanly with the createClass/registerResource manifest fix")
    void secondUncleanRunOverAnUnchangedTreeSucceedsAndTheServicesFileStaysIntact(
            @TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, ValidEntity.class);
        String db = "doublerun";
        writeResource(
                classesDir,
                "kekrop/schema-changes/" + db + "/v1.yaml",
                // Must correspond to ValidEntity's REAL physical table/column, or the
                // forgotten-entry oracle (now also dispatched from TableHandler#runComplete) sees
                // it as a
                // dropped table with no covering entry and fails the whole engine run.
                rootReleaseYaml(Map.of("kekrop_valid_entity", List.of("name"))));

        // First run: succeeds exactly as every other fixture in this class already proves.
        EngineTestClassLoaders.runEngine(classesDir);
        String registrarQName = "org.kekrop.database.generated.changelog.ChangeLog_" + db;
        Path registrarFile = classesDir.resolve(registrarQName.replace('.', '/') + ".class");
        assertThat(registrarFile).exists();
        Path servicesFile =
                classesDir.resolve(
                        "META-INF/services/org.kekrop.database.core.changelog.ChangeLogRegistrar");
        assertThat(servicesFile)
                .as("the services resource must be materialized after the first run")
                .exists();
        assertThat(Files.readString(servicesFile).strip()).isEqualTo(registrarQName);

        // Restore ValidEntity.class to its PRISTINE (pre-hydration) bytes before the second run —
        // exactly
        // what kekrop-maven-plugin's own PristineStore does before every REAL second Maven pass,
        // and a SEPARATE concern from what the generator does: TableHandler.handle()
        // unconditionally adds
        // hydration members to the @Table entity it dispatches on, so a raw, back-to-back
        // KekropEngine.run() pair with NO PristineStore bracket in between (the shape any
        // engine-level or
        // this-module-level test necessarily takes — kekrop-engine cannot depend on
        // kekrop-maven-plugin)
        // would otherwise re-validate the FIRST run's own hydrated entity as if it were fresh user
        // input,
        // failing on reserved-member-name collisions that have nothing to do with the
        // schema-changes
        // generator this test targets (facts ENGINE-MANIFEST-14).
        // ValidEntity is only a DISPATCH TRIGGER for TableHandler's schema-changes scan here (see
        // this
        // class's own Javadoc) — restoring it isolates this test to the ONE thing actually
        // changed: createClass/registerResource's own on-disk collision guard.
        copyCompiledClassInto(classesDir, ValidEntity.class, StandardCopyOption.REPLACE_EXISTING);

        // Second run: an ordinary "mvn verify" re-run with no intervening "clean", over the SAME,
        // byte-for-byte UNCHANGED schema-changes tree. Before this failed outright:
        // SchemaChangeLogCodegen calls ctx.createClass(registrarQName) again, and
        // Context#createClass's
        // own on-disk collision guard rejected it the moment the registrar .class from the first
        // run was
        // still sitting under classesDir — PristineStore never protects a from-scratch artifact.
        // GeneratedOutputManifest now recognizes that exact path as this SAME engine's own
        // prior output (recorded when the first run above succeeded) and lets the second run's
        // createClass call through instead of rejecting it, so it never fails and never even
        // reaches a
        // KekropDatabaseException naming a schema-changes violation — the tree itself did not
        // change.
        // This also exercises own runComplete-dispatched SchemaChangeLogGenerator/
        // ForgottenEntryOracle a second time in the SAME manifest-aware run — neither one is
        // confused by
        // recognizing its own prior createClass/registerResource output as fresh.
        EngineTestClassLoaders.runEngine(classesDir);

        // The registrar .class must still exist, be JVM-valid, and the services registration must
        // still
        // be intact and still name the SAME registrar — none of this silently regressed on the
        // second pass.
        assertThat(registrarFile)
                .as("the registrar .class must still exist after the second, unclean run")
                .exists();
        assertJvmValid(classesDir, registrarQName);
        assertThat(servicesFile)
                .as("the services resource must still be materialized after the second run")
                .exists();
        assertThat(Files.readString(servicesFile).strip()).isEqualTo(registrarQName);

        // The regenerated registrar is still round-trippable through the real ServiceLoader/
        // ChangeLogRegistry path, exactly like a single-run build.
        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> registrarClass = Class.forName(registrarQName, true, loader);
            ChangeLogRegistrar registrar =
                    (ChangeLogRegistrar) registrarClass.getDeclaredConstructor().newInstance();
            registrar.registerAll();
            ChangeLog changeLog = ChangeLogRegistry.discoverAndResolve(db);
            assertThat(changeLog)
                    .as("ChangeLogRegistry must resolve the just-registered database")
                    .isNotNull();
            assertThat(changeLog.databaseName()).isEqualTo(db);
        }
    }

    @NotNull
    private static String rootReleaseYaml(@NotNull Map<String, List<String>> namesOnlySnapshot) {
        Map<String, Object> snapshot = richSnapshot(namesOnlySnapshot);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("after", List.of());
        payload.put("entries", List.of());
        payload.put("snapshot", snapshot);
        String checksum = CanonicalJson.sha256Hex(CanonicalJson.canonicalize(payload));

        Map<String, Object> full = new LinkedHashMap<>();
        full.put("after", List.of());
        full.put("checksum", checksum);
        full.put("snapshot", snapshot);
        full.put("entries", List.of());
        return YAML.dump(full);
    }

    /**
     * Converts a bare {@code table -> column names} map into the rich, full-column-shape snapshot format
     * every fixture in this class builds from — each column defaults to
     * a plain nullable {@code STRING(255)} shape, since none of this class's own scenarios exercise's
     * type-mismatch diff (only registrar generation/round-trip and schema-changes validation).
     */
    @NotNull
    private static Map<String, Object> richSnapshot(
            @NotNull Map<String, List<String>> namesOnlySnapshot) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> entry : namesOnlySnapshot.entrySet()) {
            List<Map<String, Object>> columns = new ArrayList<>();
            for (String column : entry.getValue()) {
                Map<String, Object> columnShape = new LinkedHashMap<>();
                columnShape.put("name", column);
                columnShape.put("type", "STRING");
                columnShape.put("length", 255);
                columnShape.put("notNull", false);
                columns.add(columnShape);
            }
            Map<String, Object> tableShape = new LinkedHashMap<>();
            tableShape.put("columns", columns);
            snapshot.put(entry.getKey(), tableShape);
        }
        return snapshot;
    }

    // Pins DATABASE-HANDLER-CHANGELOG-16, DATABASE-HANDLER-CHANGELOG-5.
    @Test
    @DisplayName(
            "a real engine run fails the WHOLE build when kekrop/schema-changes/ carries a genuine "
                    + "violation (a cycle in 'after'), even though the @Table entity itself is perfectly valid")
    void engineRunFailsOnASchemaChangesViolation(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, ValidEntity.class);
        String db = "cyclicroundtrip";

        writeResource(
                classesDir,
                "kekrop/schema-changes/" + db + "/v1.yaml",
                sealedReleaseYamlNamingParent("v2", Map.of("kekrop_user", List.of("id"))));
        writeResource(
                classesDir,
                "kekrop/schema-changes/" + db + "/v2.yaml",
                sealedReleaseYamlNamingParent("v1", Map.of("kekrop_user", List.of("id"))));

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(db)
                .hasMessageContaining("cycle in 'after'");
    }

    // Pins DATABASE-HANDLER-CHANGELOG-16.
    @Test
    @DisplayName(
            "TableHandler#runComplete still fires — and still catches a forgotten "
                    + "drop-table — over a REAL engine run with ZERO @Table entities anywhere in the build (the "
                    + "\"entirely change-log-driven database\" scenario the earlier first-@Table-dispatch latch "
                    + "could never reach at all, {@code ForgottenEntryOracle}'s own class Javadoc)")
    void engineRunWithZeroTableEntitiesStillRunsTheForgottenEntryOracle(@TempDir Path classesDir)
            throws Exception {
        // Deliberately NO copyCompiledClassInto call anywhere in this test — classesDir starts, and
        // stays,
        // completely empty of any .class file. TableHandler is still discovered and loaded via the
        // ordinary ServiceLoader/classpath mechanism (it is one of THIS module's own registered
        // handlers),
        // but its single per-class pass matches zero classes this run — handle() is never reached
        // on it —
        // exactly the shape KekropEngineRunCompleteTest already proves at the synthetic-handler
        // level; this
        // test proves the SAME thing for the REAL TableHandler wired to the REAL
        // ForgottenEntryOracle.
        String db = "zero-entities";
        writeResource(
                classesDir,
                "kekrop/schema-changes/" + db + "/v1.yaml",
                rootReleaseYaml(Map.of("kekrop_ghost", List.of("id"))));
        // No current.yaml at all — 'kekrop_ghost' was sealed into v1 and the current (empty) model
        // has NO
        // table by that name at all (there are zero @Table entities in this build, full stop) — the
        // exact
        // "table dropped from code entirely, no covering entry" scenario, forced here by having
        // nothing to
        // compile rather than by an explicit code change.

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .as(
                        "a real, zero-@Table-entity engine run must still run the forgotten-entry oracle from "
                                + "TableHandler#runComplete and catch the unexplained drop-table difference")
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(db)
                .hasMessageContaining("drop table 'kekrop_ghost'")
                .hasMessageContaining("drop-table");
    }

    // Pins DATABASE-HANDLER-ORACLE-11.
    @Test
    @DisplayName(
            "the snapshot lands OUTSIDE "
                    + "classesDir — at classesDir.resolveSibling(\"kekrop\")/schema-changes/<db>/snapshot — and "
                    + "classesDir/kekrop/schema-changes/<db>/ itself carries NOTHING beyond the source files a real "
                    + "engine run was given (current.yaml here), never a leaked 'snapshot' artifact")
    void snapshotLandsOutsideClassesDirAndNothingExtraUnderTheSourceTree(@TempDir Path classesDir)
            throws Exception {
        String db = "location-check";
        writeResource(
                classesDir, "kekrop/schema-changes/" + db + "/current.yaml", YAML.dump(List.of()));

        EngineTestClassLoaders.runEngine(classesDir);

        // Nothing extra under the SOURCE tree classesDir/kekrop/schema-changes/<db>/ — exactly the
        // files
        // this test itself staged there, never a 'snapshot' (or any other) artifact the oracle
        // produced.
        Path sourceDbDir = classesDir.resolve("kekrop/schema-changes/" + db);
        try (java.util.stream.Stream<Path> children = Files.list(sourceDbDir)) {
            assertThat(children.map(p -> p.getFileName().toString()))
                    .as(
                            "classesDir's own schema-changes source directory must carry only the source files")
                    .containsExactly("current.yaml");
        }
        // Nothing extra under classesDir/kekrop itself either (no stray
        // 'schema-changes/<db>/snapshot').
        Path classesDirKekrop = classesDir.resolve("kekrop");
        try (java.util.stream.Stream<Path> files = Files.walk(classesDirKekrop)) {
            assertThat(files.filter(Files::isRegularFile).map(p -> p.getFileName().toString()))
                    .as(
                            "classesDir/kekrop must carry only the source current.yaml/v<version>.yaml files, "
                                    + "never the build artifact")
                    .containsExactly("current.yaml");
        }

        // The artifact itself DOES exist, but one level up, outside classesDir entirely.
        Path artifact =
                classesDir.resolveSibling("kekrop").resolve("schema-changes/" + db + "/snapshot");
        assertThat(artifact)
                .as("the snapshot build artifact must exist at the kekrop SIBLING directory")
                .exists();
        assertThat(artifact)
                .isNotEqualTo(classesDirKekrop.resolve("schema-changes/" + db + "/snapshot"));
    }

    // Pins DATABASE-HANDLER-ORACLE-11.
    @Test
    @DisplayName(
            "the snapshot build artifact is "
                    + "byte-stable across TWO real, unclean KekropEngine runs over an unchanged model — not only "
                    + "the pure renderSnapshot() unit oracle")
    void snapshotArtifactIsByteStableAcrossTwoRealUncleanEngineRuns(@TempDir Path classesDir)
            throws Exception {
        String db = "real-byte-stability";
        writeResource(
                classesDir, "kekrop/schema-changes/" + db + "/current.yaml", YAML.dump(List.of()));
        Path artifact =
                classesDir.resolveSibling("kekrop").resolve("schema-changes/" + db + "/snapshot");

        EngineTestClassLoaders.runEngine(classesDir);
        byte[] first = Files.readAllBytes(artifact);

        // Second, unclean run — no intervening 'clean', the exact "ordinary re-run" shape
        // registerBuildArtifact's
        // own overwrite-unconditionally contract exists for.
        EngineTestClassLoaders.runEngine(classesDir);
        byte[] second = Files.readAllBytes(artifact);

        assertThat(second).isEqualTo(first);
    }

    @NotNull
    private static String sealedReleaseYamlNamingParent(
            @NotNull String parentId, @NotNull Map<String, List<String>> namesOnlySnapshot) {
        Map<String, Object> snapshot = richSnapshot(namesOnlySnapshot);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("after", List.of(parentId));
        payload.put("entries", List.of());
        payload.put("snapshot", snapshot);
        String checksum = CanonicalJson.sha256Hex(CanonicalJson.canonicalize(payload));

        Map<String, Object> full = new LinkedHashMap<>();
        full.put("after", List.of(parentId));
        full.put("checksum", checksum);
        full.put("snapshot", snapshot);
        full.put("entries", List.of());
        return YAML.dump(full);
    }

    private static void writeResource(
            @NotNull Path classesDir, @NotNull String relativePath, @NotNull String content)
            throws Exception {
        Path target = classesDir.resolve(relativePath);
        Files.createDirectories(target.getParent());
        Files.writeString(target, content);
    }

    /**
     * Reads {@code qualifiedName}'s ENGINE-GENERATED {@code .class} bytes off {@code classesDir} and
     * verifies them with {@code BytecodeAssertions} — mandatory before loading generated bytecode via
     * a custom {@code ClassLoader} ({@code qa/project_patterns.md}), the identical idiom {@code
     * TableHandlerContractMethodEngineIntegrationTest#assertJvmValid} already establishes.
     */
    private static void assertJvmValid(@NotNull Path classesDir, @NotNull String qualifiedName)
            throws Exception {
        BytecodeAssertions.assertValid(
                Files.readAllBytes(classesDir.resolve(qualifiedName.replace('.', '/') + ".class")),
                classesDir);
    }

    /**
     * Builds a {@link URLClassLoader} over {@code classesDir} (the engine's own output) ONLY, parented on
     * THIS TEST's own classloader — deliberately NOT the platform-loader-parented, extra-code-source-URLs
     * idiom {@code TableHandlerContractMethodEngineIntegrationTest#freshLoaderFor} uses for a generated
     * ENTITY. That idiom exists there to get a FRESH, empty {@code KekropDatabase} open-registry per test;
     * here the opposite matters — {@link ChangeLogRegistrar}/{@link ChangeLogRegistry}/{@link ChangeLog}
     * (and everything the generated bytecode references transitively: {@code AttributeMeta}, {@code
     * ColumnType}, {@code GeneratedSupport}) MUST resolve, via ordinary parent-first delegation, to the
     * EXACT SAME class objects this test's own code uses directly — otherwise the direct
     * {@code (ChangeLogRegistrar)} cast below fails with a cross-loader {@code ClassCastException}, and
     * {@link ChangeLogRegistry#discoverAndResolve} (a static method on a DIFFERENT loader's copy of that
     * class) would never see what the generated class just registered. Only the freshly-generated
     * registrar class itself is genuinely new (it lives solely under {@code classesDir}); every type it
     * references is already on this test's own classpath (kekrop-database-core is a test-scope dependency
     * of this module) and is deliberately reused, not reloaded. Distinct database names per test method
     * keep {@link ChangeLogRegistry}'s shared static registry from leaking state across test methods, the
     * same way {@link ChangeLogRegistrar#registerAll}'s own idempotent-per-name design tolerates it.
     */
    @NotNull
    private static URLClassLoader freshLoaderFor(@NotNull Path classesDir) throws Exception {
        return new URLClassLoader(
                new URL[] {classesDir.toUri().toURL()},
                SchemaChangeLogGeneratorEngineIntegrationTest.class.getClassLoader());
    }

    /**
     * Copies the already-compiled {@code .class} of {@code type} from the test classpath into
     * {@code classesDir}, preserving its package path (precedent: {@code
     * TableHandlerEngineIntegrationTest#copyCompiledClassInto}). {@code copyOptions} is empty for an
     * ordinary first-time copy; {@link StandardCopyOption#REPLACE_EXISTING} is passed explicitly to
     * RESTORE an already-present file back to its pristine compiled bytes (the
     * {@code PristineStore}-equivalent step {@link #secondUncleanRunOverAnUnchangedTreeSucceedsAndTheServicesFileStaysIntact}
     * performs by hand between its two engine runs).
     */
    private static void copyCompiledClassInto(
            @NotNull Path classesDir, @NotNull Class<?> type, @NotNull CopyOption... copyOptions)
            throws Exception {
        String resource = type.getName().replace('.', '/') + ".class";
        Path target = classesDir.resolve(resource);
        Files.createDirectories(target.getParent());
        try (InputStream in =
                SchemaChangeLogGeneratorEngineIntegrationTest.class
                        .getClassLoader()
                        .getResourceAsStream(resource)) {
            assertThat(in).as("compiled .class for " + type.getName()).isNotNull();
            Files.copy(in, target, copyOptions);
        }
    }
}
