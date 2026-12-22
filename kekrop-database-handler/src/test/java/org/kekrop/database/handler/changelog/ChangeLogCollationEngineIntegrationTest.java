package org.kekrop.database.handler.changelog;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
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
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.database.core.changelog.ChangeLog;
import org.kekrop.database.core.changelog.ChangeLogEntry;
import org.kekrop.database.core.changelog.ChangeLogOperation;
import org.kekrop.database.core.changelog.ChangeLogRegistrar;
import org.kekrop.database.core.changelog.ChangeLogRegistry;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.handler.EngineTestClassLoaders;
import org.kekrop.database.handler.fixture.ChangeLogCollationEntity;
import org.yaml.snakeyaml.Yaml;

/**
 * The end-to-end oracle for a declared collation in a change-log entry: a real {@link
 * org.kekrop.engine.KekropEngine} run over a collated {@code @Table} entity plus a staged {@code
 * kekrop/schema-changes/} tree bakes the entry's collation into the generated registrar (verified with
 * {@code ClassFile.verify} before it is loaded), and records the model's collation in the structured
 * current-model artifact.
 */
@DisplayName("A declared collation in a change-log entry, through a real engine run")
class ChangeLogCollationEngineIntegrationTest {

    private static final Yaml YAML = new Yaml();
    private static final String TABLE = "kekrop_change_log_collation_entity";

    // Pins DATABASE-HANDLER-YAML-5, DATABASE-HANDLER-YAML-6, DATABASE-HANDLER-YAML-12.
    @Test
    @DisplayName(
            "an add-column entry declaring a collation bakes the collated column into the registrar")
    void anAddColumnEntryBakesItsCollation(@TempDir Path classesDir) throws Exception {
        stage(
                classesDir,
                "bakeadd",
                List.of("body", "tag"),
                entry(
                        "add-title",
                        "add-column",
                        fields(
                                "table",
                                TABLE,
                                "column",
                                fields(
                                        "name",
                                        "title",
                                        "type",
                                        "STRING",
                                        "length",
                                        50,
                                        "collation",
                                        "C"),
                                "fill",
                                fields("constant", "none"))));

        ChangeLogOperation operation = bakedOperation(classesDir, "bakeadd");

        assertThat(operation).isInstanceOf(ChangeLogOperation.AddColumn.class);
        AttributeMeta column = ((ChangeLogOperation.AddColumn) operation).column();
        assertThat(column.name()).isEqualTo("title");
        assertThat(column.collation()).isEqualTo("C");
    }

    // Pins DATABASE-HANDLER-YAML-5, DATABASE-HANDLER-YAML-6, DATABASE-HANDLER-YAML-12.
    @Test
    @DisplayName(
            "a change-type entry declaring a collation bakes the collated target shape into the registrar")
    void aChangeTypeEntryBakesItsCollation(@TempDir Path classesDir) throws Exception {
        stage(
                classesDir,
                "bakechange",
                List.of("title", "body", "tag"),
                entry(
                        "widen-title",
                        "change-type",
                        fields(
                                "table",
                                TABLE,
                                "column",
                                "title",
                                "to",
                                fields("type", "STRING", "length", 50, "collation", "C"),
                                "using",
                                "title::varchar(50)")));

        ChangeLogOperation operation = bakedOperation(classesDir, "bakechange");

        assertThat(operation).isInstanceOf(ChangeLogOperation.ChangeType.class);
        AttributeMeta to = ((ChangeLogOperation.ChangeType) operation).to();
        assertThat(to.name()).isEqualTo("title");
        assertThat(to.length()).isEqualTo(50);
        assertThat(to.collation()).isEqualTo("C");
    }

    // Pins DATABASE-HANDLER-YAML-6.
    @Test
    @DisplayName("an entry that declares no collation, or an empty one, bakes none")
    void anEntryWithoutACollationBakesNone(@TempDir Path classesDir) throws Exception {
        stage(
                classesDir,
                "bakenone",
                List.of("title", "body", "tag"),
                entry(
                        "widen-tag",
                        "change-type",
                        fields(
                                "table",
                                TABLE,
                                "column",
                                "tag",
                                "to",
                                fields("type", "STRING", "length", 50, "collation", ""),
                                "using",
                                "tag::varchar(50)")));

        ChangeLogOperation operation = bakedOperation(classesDir, "bakenone");

        assertThat(((ChangeLogOperation.ChangeType) operation).to().collation()).isNull();
    }

    // Pins DATABASE-HANDLER-ORACLE-2, DATABASE-HANDLER-YAML-8.
    @Test
    @DisplayName(
            "the structured current-model artifact of an engine run records each column's declared "
                    + "collation and no collation key for a column without one")
    void theRecordedCurrentModelCarriesTheDeclaredCollations(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, ChangeLogCollationEntity.class);
        writeResource(classesDir, "kekrop/schema-changes/recorded/current.yaml", "[]\n");

        EngineTestClassLoaders.runEngine(classesDir);

        Path artifact =
                classesDir
                        .resolveSibling("kekrop")
                        .resolve("schema-changes/recorded/current-model.yaml");
        assertThat(artifact).exists();
        Map<?, ?> model = YAML.load(Files.readString(artifact));
        Map<String, Map<String, Object>> columns = new LinkedHashMap<>();
        for (Object column : (List<?>) ((Map<?, ?>) model.get(TABLE)).get("columns")) {
            @SuppressWarnings("unchecked")
            Map<String, Object> node = (Map<String, Object>) column;
            columns.put(String.valueOf(node.get("name")), node);
        }
        assertThat(columns.get("title").get("collation")).isEqualTo("C");
        assertThat(columns.get("body").get("collation")).isEqualTo("C");
        assertThat(columns.get("tag")).doesNotContainKey("collation");
    }

    // --- helpers ---------------------------------------------------------------------------------

    /**
     * Stages {@link ChangeLogCollationEntity}, a {@code v1} release whose snapshot lists {@code
     * snapshotColumns} of the entity's table (plain nullable {@code STRING(50)}, {@code body} a {@code
     * TEXT}, so only the existence matters) and a {@code current.yaml} holding {@code entry}.
     */
    private static void stage(
            @NotNull Path classesDir,
            @NotNull String db,
            @NotNull List<String> snapshotColumns,
            @NotNull Map<String, Object> entry)
            throws Exception {
        copyCompiledClassInto(classesDir, ChangeLogCollationEntity.class);
        List<Map<String, Object>> columns = new ArrayList<>();
        for (String name : snapshotColumns) {
            columns.add(
                    "body".equals(name)
                            ? fields("name", name, "type", "TEXT", "notNull", false)
                            : fields(
                                    "name", name, "type", "STRING", "length", 50, "notNull",
                                    false));
        }
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put(TABLE, fields("columns", columns));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("after", List.of());
        payload.put("entries", List.of());
        payload.put("snapshot", snapshot);
        Map<String, Object> release = new LinkedHashMap<>();
        release.put("after", List.of());
        release.put("checksum", CanonicalJson.sha256Hex(CanonicalJson.canonicalize(payload)));
        release.put("snapshot", snapshot);
        release.put("entries", List.of());
        writeResource(classesDir, "kekrop/schema-changes/" + db + "/v1.yaml", YAML.dump(release));
        writeResource(
                classesDir,
                "kekrop/schema-changes/" + db + "/current.yaml",
                YAML.dump(List.of(entry)));
    }

    /** Runs the engine, verifies and loads the generated registrar and returns its one current operation. */
    @NotNull
    private static ChangeLogOperation bakedOperation(@NotNull Path classesDir, @NotNull String db)
            throws Exception {
        EngineTestClassLoaders.runEngine(classesDir);

        String registrarQName = "org.kekrop.database.generated.changelog.ChangeLog_" + db;
        BytecodeAssertions.assertValid(
                Files.readAllBytes(classesDir.resolve(registrarQName.replace('.', '/') + ".class")),
                classesDir);
        try (URLClassLoader loader =
                new URLClassLoader(
                        new URL[] {classesDir.toUri().toURL()},
                        ChangeLogCollationEngineIntegrationTest.class.getClassLoader())) {
            ChangeLogRegistrar registrar =
                    (ChangeLogRegistrar)
                            Class.forName(registrarQName, true, loader)
                                    .getDeclaredConstructor()
                                    .newInstance();
            registrar.registerAll();
            ChangeLog changeLog = ChangeLogRegistry.discoverAndResolve(db);
            assertThat(changeLog).isNotNull();
            return ((ChangeLogEntry.Declarative) changeLog.current().getFirst()).operation();
        }
    }

    private static void writeResource(
            @NotNull Path classesDir, @NotNull String relativePath, @NotNull String content)
            throws Exception {
        Path target = classesDir.resolve(relativePath);
        Files.createDirectories(target.getParent());
        Files.writeString(target, content);
    }

    private static void copyCompiledClassInto(@NotNull Path classesDir, @NotNull Class<?> type)
            throws Exception {
        String resource = type.getName().replace('.', '/') + ".class";
        Path target = classesDir.resolve(resource);
        Files.createDirectories(target.getParent());
        try (InputStream in =
                ChangeLogCollationEngineIntegrationTest.class
                        .getClassLoader()
                        .getResourceAsStream(resource)) {
            assertThat(in).as("compiled .class for " + type.getName()).isNotNull();
            Files.copy(in, target);
        }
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
