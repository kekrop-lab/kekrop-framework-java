package org.kekrop.database.handler.changelog;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;

/**
 * Pins of the schema-changes YAML syntax ({@code docs/kekrop-database-handler/yaml.md}) and of the checksum
 * and tree-listing rules, driven straight against {@link SchemaChangeLogParser#parseDatabase} over an
 * in-memory {@link ChangeLogSource} so each parser violation can be asserted on its own text.
 */
@DisplayName("SchemaChangeLogParser — schema-changes YAML syntax")
class SchemaChangeLogParserTest {

    private static final String ROOT = "kekrop/schema-changes";
    private static final String DB = "appdb";
    private static final Yaml YAML = new Yaml();

    // ------------------------------------------------------------------------------------------------
    // YAML-1: the directory layout
    // ------------------------------------------------------------------------------------------------

    // Pins DATABASE-HANDLER-YAML-1.
    @Test
    @DisplayName(
            "a database directory holds current.yaml and v<version>.yaml files: the release id is the file "
                    + "name minus .yaml; any other file or a subdirectory is a violation naming it")
    void aDatabaseDirectoryHoldsOnlyCurrentAndReleaseFiles() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put(path("current.yaml"), "[]\n");
        files.put(
                path("v1.2.0.yaml"), releaseYaml(List.of(), List.of(), snapshot("kekrop_t", "a")));
        files.put(path("notes.txt"), "scratch");
        files.put(path("r1.yaml"), releaseYaml(List.of(), List.of(), snapshot("kekrop_t", "a")));
        files.put(path("archive/v0.yaml"), "after: []\n");
        List<String> violations = new ArrayList<>();

        ChangeLogYamlDatabase database =
                SchemaChangeLogParser.parseDatabase(source(files), DB, violations);

        assertThat(database).isNotNull();
        assertThat(database.releases())
                .extracting(ChangeLogYamlRelease::id)
                .containsExactly("v1.2.0");
        assertThat(violations).hasSize(3);
        assertThat(violations).anyMatch(v -> v.contains("unexpected file 'notes.txt'"));
        assertThat(violations)
                .anyMatch(v ->
                        v.contains("unexpected file 'r1.yaml'")
                                && v.contains("'current.yaml' or 'v<version>.yaml'"));
        assertThat(violations).anyMatch(v -> v.contains("unexpected subdirectory 'archive'"));
    }

    // Pins DATABASE-HANDLER-YAML-1.
    @Test
    @DisplayName(
            "a stray file directly under kekrop/schema-changes is a violation: expected a database "
                    + "directory, found a file instead")
    void aStrayFileDirectlyUnderTheSchemaChangesRootIsAViolation() {
        Map<String, String> files = Map.of(ROOT + "/README.md", "hello");
        List<String> violations = new ArrayList<>();

        ChangeLogYamlDatabase database =
                SchemaChangeLogParser.parseDatabase(source(files), "README.md", violations);

        assertThat(database).isNull();
        assertThat(violations)
                .singleElement()
                .asString()
                .contains(ROOT + "/README.md")
                .contains(
                        "expected a database directory directly under '"
                                + ROOT
                                + "', found a file instead");
    }

    // ------------------------------------------------------------------------------------------------
    // YAML-2: current.yaml
    // ------------------------------------------------------------------------------------------------

    // Pins DATABASE-HANDLER-YAML-2.
    @Test
    @DisplayName(
            "an absent current.yaml and an empty one are no pending entries; a document that is not a "
                    + "list (a wrapper object included) is a violation")
    void currentYamlIsATopLevelListAndAbsentOrEmptyIsNoEntries() {
        List<String> absentViolations = new ArrayList<>();
        ChangeLogYamlDatabase absent =
                SchemaChangeLogParser.parseDatabase(
                        source(
                                Map.of(
                                        path("v1.yaml"),
                                        releaseYaml(
                                                List.of(), List.of(), snapshot("kekrop_t", "a")))),
                        DB,
                        absentViolations);
        List<String> emptyViolations = new ArrayList<>();
        ChangeLogYamlDatabase empty =
                SchemaChangeLogParser.parseDatabase(
                        source(Map.of(path("current.yaml"), "")), DB, emptyViolations);
        List<String> wrapperViolations = new ArrayList<>();
        ChangeLogYamlDatabase wrapper =
                SchemaChangeLogParser.parseDatabase(
                        source(
                                Map.of(
                                        path("current.yaml"),
                                        "entries:\n  - id: x\n    drop-table: {table: kekrop_t}\n")),
                        DB,
                        wrapperViolations);

        assertThat(absentViolations).isEmpty();
        assertThat(absent).isNotNull();
        assertThat(absent.current()).isEmpty();
        assertThat(emptyViolations).isEmpty();
        assertThat(empty).isNotNull();
        assertThat(empty.current()).isEmpty();
        assertThat(wrapperViolations)
                .singleElement()
                .asString()
                .contains("current.yaml must be a YAML list of entries");
        assertThat(wrapper).isNotNull();
        assertThat(wrapper.current()).isEmpty();
    }

    // ------------------------------------------------------------------------------------------------
    // YAML-3: release files
    // ------------------------------------------------------------------------------------------------

    // Pins DATABASE-HANDLER-YAML-3.
    @Test
    @DisplayName("a release with after and entries omitted is a root release with no entries")
    void aReleaseMayOmitAfterAndEntries() {
        Map<String, Object> snapshot = snapshot("kekrop_t", "a");
        Map<String, Object> file = new LinkedHashMap<>();
        file.put("checksum", checksumOf(List.of(), List.of(), snapshot));
        file.put("snapshot", snapshot);
        List<String> violations = new ArrayList<>();

        ChangeLogYamlDatabase database =
                SchemaChangeLogParser.parseDatabase(
                        source(Map.of(path("v1.yaml"), YAML.dump(file))), DB, violations);

        assertThat(violations).isEmpty();
        assertThat(database).isNotNull();
        ChangeLogYamlRelease release = database.releases().getFirst();
        assertThat(release.after()).isEmpty();
        assertThat(release.entries()).isEmpty();
        assertThat(database.heads()).containsExactly("v1");
    }

    // Pins DATABASE-HANDLER-YAML-3.
    @Test
    @DisplayName(
            "a missing or blank checksum, a missing snapshot, a non-list entries and a document that is not "
                    + "a mapping are each a violation")
    void aMalformedReleaseFileIsAViolation() {
        Map<String, Object> snapshot = snapshot("kekrop_t", "a");

        assertThat(violationsOfRelease(YAML.dump(mapOf("snapshot", snapshot))))
                .singleElement()
                .asString()
                .contains("missing or blank required 'checksum' field");
        assertThat(violationsOfRelease(YAML.dump(mapOf("checksum", "  ", "snapshot", snapshot))))
                .singleElement()
                .asString()
                .contains("missing or blank required 'checksum' field");
        assertThat(violationsOfRelease(YAML.dump(mapOf("checksum", "abc"))))
                .singleElement()
                .asString()
                .contains("missing required 'snapshot' mapping");
        assertThat(
                        violationsOfRelease(
                                YAML.dump(
                                        mapOf(
                                                "checksum",
                                                "abc",
                                                "snapshot",
                                                snapshot,
                                                "entries",
                                                "none"))))
                .singleElement()
                .asString()
                .contains("'entries' must be a YAML list");
        assertThat(violationsOfRelease("- a\n- b\n"))
                .singleElement()
                .asString()
                .contains("must be a YAML mapping with 'checksum', 'snapshot'");
    }

    // ------------------------------------------------------------------------------------------------
    // YAML-4: entries
    // ------------------------------------------------------------------------------------------------

    // Pins DATABASE-HANDLER-YAML-4.
    @Test
    @DisplayName(
            "an entry is an id plus exactly one operation key: a missing or blank id, zero or several "
                    + "operation keys, an operation that is not a mapping and a blank required field are each a "
                    + "violation, and the malformed entry is skipped while the rest of the tree is parsed")
    void aMalformedEntryIsAViolationAndIsSkippedWhileParsingContinues() {
        String current =
                """
                - id: good-1
                  drop-table: {table: kekrop_a}
                - drop-table: {table: kekrop_b}
                - id: "  "
                  drop-table: {table: kekrop_b}
                - id: no-op
                - id: two-ops
                  drop-table: {table: kekrop_c}
                  drop-column: {table: kekrop_c, column: x}
                - id: not-a-mapping
                  drop-table: kekrop_d
                - id: blank-field
                  rename-column: {table: kekrop_e, from: "", to: y}
                - id: good-2
                  drop-table: {table: kekrop_f}
                """;
        List<String> violations = new ArrayList<>();

        ChangeLogYamlDatabase database =
                SchemaChangeLogParser.parseDatabase(
                        source(Map.of(path("current.yaml"), current)), DB, violations);

        assertThat(database).isNotNull();
        assertThat(database.current())
                .extracting(ChangeLogYamlEntry::id)
                .containsExactly("good-1", "good-2");
        assertThat(violations).hasSize(6);
        assertThat(
                        violations.stream()
                                .filter(v -> v.contains("missing or blank required 'id' field"))
                                .count())
                .isEqualTo(2);
        assertThat(violations)
                .anyMatch(v ->
                        v.contains("entry 'no-op'")
                                && v.contains("must carry exactly one operation key")
                                && v.contains("found 0"));
        assertThat(violations)
                .anyMatch(v ->
                        v.contains("entry 'two-ops'")
                                && v.contains("must carry exactly one operation key")
                                && v.contains("found 2"));
        assertThat(violations)
                .anyMatch(v ->
                        v.contains("entry 'not-a-mapping'")
                                && v.contains("operation 'drop-table' must be a YAML mapping"));
        assertThat(violations)
                .anyMatch(v ->
                        v.contains("entry 'blank-field'")
                                && v.contains("missing or blank required 'from' field"));
    }

    // ------------------------------------------------------------------------------------------------
    // YAML-5 / YAML-6 / YAML-7: operation shapes, column shapes, fill and using
    // ------------------------------------------------------------------------------------------------

    // Pins DATABASE-HANDLER-YAML-5.
    @Test
    @DisplayName(
            "the seven operation shapes are read with physical names exactly as written, the prefix "
                    + "neither added nor stripped")
    void theSevenOperationShapesUsePhysicalNamesAsWritten() {
        String current =
                """
                - id: rename-col
                  rename-column: {table: kekrop_user, from: full_name, to: name}
                - id: rename-tbl
                  rename-table: {from: kekrop_user, to: kekrop_account}
                - id: drop-col
                  drop-column: {table: kekrop_account, column: legacy}
                - id: drop-tbl
                  drop-table: {table: kekrop_gone}
                - id: add-col
                  add-column:
                    table: kekrop_account
                    column: {name: score, type: LONG, notNull: true}
                    fill: {constant: 5}
                - id: change-ty
                  change-type:
                    table: kekrop_account
                    column: nickname
                    to: {type: STRING, length: 50, notNull: true}
                    using: left(nickname, 50)
                - id: java-mig
                  java:
                    class: com.acme.Migrate
                    affects: {table: kekrop_account, column: balance, type: DECIMAL, precision: 10, scale: 2, notNull: true}
                """;
        List<String> violations = new ArrayList<>();

        ChangeLogYamlDatabase database =
                SchemaChangeLogParser.parseDatabase(
                        source(Map.of(path("current.yaml"), current)), DB, violations);

        assertThat(violations).isEmpty();
        assertThat(database).isNotNull();
        assertThat(bodies(database))
                .containsExactly(
                        declarative(
                                new ChangeLogYamlOperation.RenameColumn(
                                        "kekrop_user", "full_name", "name")),
                        declarative(
                                new ChangeLogYamlOperation.RenameTable(
                                        "kekrop_user", "kekrop_account")),
                        declarative(
                                new ChangeLogYamlOperation.DropColumn("kekrop_account", "legacy")),
                        declarative(new ChangeLogYamlOperation.DropTable("kekrop_gone")),
                        declarative(
                                new ChangeLogYamlOperation.AddColumn(
                                        "kekrop_account",
                                        new ColumnShape("score", ColumnType.LONG, -1, -1, -1, true),
                                        new ChangeLogYamlOperation.Fill.Constant(5L))),
                        declarative(
                                new ChangeLogYamlOperation.ChangeType(
                                        "kekrop_account",
                                        "nickname",
                                        new ColumnShape(
                                                "nickname", ColumnType.STRING, 50, -1, -1, true),
                                        "left(nickname, 50)")),
                        new ChangeLogYamlEntryBody.JavaClass(
                                "com.acme.Migrate",
                                "kekrop_account",
                                new ColumnShape("balance", ColumnType.DECIMAL, -1, 10, 2, true)));
    }

    // Pins DATABASE-HANDLER-YAML-6.
    @Test
    @DisplayName("an unknown column type is a violation listing the known constants")
    void anUnknownColumnTypeIsAViolationListingTheKnownConstants() {
        String current =
                """
                - id: bad-type
                  add-column:
                    table: kekrop_t
                    column: {name: c, type: FANCY}
                    fill: random-uuid
                """;
        List<String> violations = new ArrayList<>();

        SchemaChangeLogParser.parseDatabase(
                source(Map.of(path("current.yaml"), current)), DB, violations);

        assertThat(violations).singleElement().asString().contains("unknown column type 'FANCY'");
        for (ColumnType type : ColumnType.values()) {
            assertThat(violations.getFirst()).contains(type.name());
        }
    }

    // Pins DATABASE-HANDLER-YAML-6.
    @Test
    @DisplayName(
            "an omitted length, precision or scale resolves to the ColumnType default where it applies and "
                    + "-1 where it does not, notNull defaults to false, and change-type's to / java's affects take the "
                    + "operation's own column name")
    void columnShapesResolveDefaultsAndNeverRepeatTheColumnName() {
        String current =
                """
                - id: defaults
                  add-column:
                    table: kekrop_t
                    column: {name: label, type: STRING}
                    fill: random-uuid
                - id: decimal-defaults
                  change-type:
                    table: kekrop_t
                    column: amount
                    to: {name: ignored_name, type: DECIMAL}
                    using: amount::numeric
                - id: not-applicable
                  add-column:
                    table: kekrop_t
                    column: {name: n, type: LONG, length: 77, precision: 5, scale: 1}
                    fill: {constant: 0}
                - id: java-no-name
                  java:
                    class: com.acme.M
                    affects: {name: ignored_too, table: kekrop_t, column: stamp, type: TIMESTAMP}
                """;
        List<String> violations = new ArrayList<>();

        ChangeLogYamlDatabase database =
                SchemaChangeLogParser.parseDatabase(
                        source(Map.of(path("current.yaml"), current)), DB, violations);

        assertThat(violations).isEmpty();
        assertThat(database).isNotNull();
        List<ChangeLogYamlEntryBody> bodies = bodies(database);
        assertThat(((ChangeLogYamlOperation.AddColumn) operationOf(bodies.get(0))).column())
                .isEqualTo(
                        new ColumnShape(
                                "label",
                                ColumnType.STRING,
                                ColumnType.STRING.defaultLength(),
                                -1,
                                -1,
                                false));
        assertThat(((ChangeLogYamlOperation.ChangeType) operationOf(bodies.get(1))).to())
                .isEqualTo(
                        new ColumnShape(
                                "amount",
                                ColumnType.DECIMAL,
                                -1,
                                ColumnType.DECIMAL.defaultPrecision(),
                                ColumnType.DECIMAL.defaultScale(),
                                false));
        assertThat(((ChangeLogYamlOperation.AddColumn) operationOf(bodies.get(2))).column())
                .isEqualTo(new ColumnShape("n", ColumnType.LONG, -1, -1, -1, false));
        assertThat(((ChangeLogYamlEntryBody.JavaClass) bodies.get(3)).affects())
                .isEqualTo(new ColumnShape("stamp", ColumnType.TIMESTAMP, -1, -1, -1, false));
    }

    // Pins DATABASE-HANDLER-YAML-7.
    @Test
    @DisplayName(
            "add-column's fill is random-uuid for a STRING column or {constant: <whole number>} for a LONG "
                    + "column; every other combination, a missing fill and a missing column mapping are violations")
    void addColumnFillRulesAcceptOnlyRandomUuidForStringAndConstantForLong() {
        assertThat(
                        violationsOfEntry(
                                """
                                add-column:
                                  table: kekrop_t
                                  column: {name: a, type: STRING}
                                  fill: random-uuid
                                """))
                .isEmpty();
        assertThat(
                        violationsOfEntry(
                                """
                                add-column:
                                  table: kekrop_t
                                  column: {name: a, type: LONG}
                                  fill: {constant: -3}
                                """))
                .isEmpty();
        assertThat(
                        violationsOfEntry(
                                """
                                add-column:
                                  table: kekrop_t
                                  column: {name: a, type: LONG}
                                  fill: random-uuid
                                """))
                .singleElement()
                .asString()
                .contains("random-uuid")
                .contains("STRING")
                .contains("UUID")
                .contains("LONG");
        assertThat(
                        violationsOfEntry(
                                """
                                add-column:
                                  table: kekrop_t
                                  column: {name: a, type: DECIMAL}
                                  fill: {constant: 1}
                                """))
                .singleElement()
                .asString()
                .contains("constant")
                .contains("DECIMAL");
        assertThat(
                        violationsOfEntry(
                                """
                                add-column:
                                  table: kekrop_t
                                  column: {name: a, type: LONG}
                                  fill: {constant: lots}
                                """))
                .singleElement()
                .asString()
                .contains("is not a whole number");
        assertThat(
                        violationsOfEntry(
                                """
                                add-column:
                                  table: kekrop_t
                                  column: {name: a, type: LONG}
                                  fill: zero
                                """))
                .singleElement()
                .asString()
                .contains("fill must be either the literal 'random-uuid'");
        assertThat(
                        violationsOfEntry(
                                """
                                add-column:
                                  table: kekrop_t
                                  column: {name: a, type: LONG}
                                """))
                .singleElement()
                .asString()
                .contains("add-column requires a 'fill' value");
        assertThat(
                        violationsOfEntry(
                                """
                                add-column:
                                  table: kekrop_t
                                  fill: random-uuid
                                """))
                .singleElement()
                .asString()
                .contains("add-column requires a 'column' mapping");
    }

    // Pins DATABASE-HANDLER-YAML-7, DATABASE-CORE-DECLARATIVE-3.
    @Test
    @DisplayName(
            "add-column with fill random-uuid on a UUID column is accepted and parses to a RandomUuid fill")
    void addColumnWithRandomUuidFillOnAUuidColumnBuilds() {
        String current =
                """
                - id: add-public-id
                  add-column:
                    table: kekrop_t
                    column: {name: public_id, type: UUID, notNull: true}
                    fill: random-uuid
                """;
        List<String> violations = new ArrayList<>();

        ChangeLogYamlDatabase database =
                SchemaChangeLogParser.parseDatabase(
                        source(Map.of(path("current.yaml"), current)), DB, violations);

        assertThat(violations).isEmpty();
        assertThat(database).isNotNull();
        assertThat(bodies(database))
                .containsExactly(
                        declarative(
                                new ChangeLogYamlOperation.AddColumn(
                                        "kekrop_t",
                                        new ColumnShape(
                                                "public_id", ColumnType.UUID, -1, -1, -1, true),
                                        new ChangeLogYamlOperation.Fill.RandomUuid())));
    }

    // Pins DATABASE-HANDLER-YAML-7.
    @Test
    @DisplayName(
            "add-column with fill random-uuid on an INT column is still a violation naming the column type "
                    + "and both accepted types STRING and UUID")
    void addColumnWithRandomUuidFillOnAnIntColumnIsAViolationNamingBothAcceptedTypes() {
        assertThat(
                        violationsOfEntry(
                                """
                                add-column:
                                  table: kekrop_t
                                  column: {name: a, type: INT}
                                  fill: random-uuid
                                """))
                .singleElement()
                .asString()
                .contains("random-uuid")
                .contains("INT")
                .contains("STRING")
                .contains("UUID");
    }

    // Pins DATABASE-HANDLER-YAML-7.
    @Test
    @DisplayName(
            "a fill constant that is not a whole number is a violation naming the entry and the value, and is "
                    + "never truncated")
    void aFillConstantThatIsNotAWholeNumberIsAViolationAndNeverTruncated() {
        String current =
                """
                - id: fractional-fill
                  add-column:
                    table: kekrop_t
                    column: {name: a, type: LONG}
                    fill: {constant: 1.5}
                """;
        List<String> violations = new ArrayList<>();

        ChangeLogYamlDatabase database =
                SchemaChangeLogParser.parseDatabase(
                        source(Map.of(path("current.yaml"), current)), DB, violations);

        assertThat(violations)
                .singleElement()
                .asString()
                .contains("fractional-fill")
                .contains("fill constant value '1.5' is not a whole number");
        if (database != null) {
            assertThat(bodies(database))
                    .doesNotContain(
                            declarative(
                                    new ChangeLogYamlOperation.AddColumn(
                                            "kekrop_t",
                                            new ColumnShape(
                                                    "a", ColumnType.LONG, -1, -1, -1, false),
                                            new ChangeLogYamlOperation.Fill.Constant(1L))));
        }
    }

    // Pins DATABASE-HANDLER-YAML-7.
    @Test
    @DisplayName("a whole-valued floating fill constant is accepted as its long value")
    void aWholeValuedFloatingFillConstantIsAcceptedAsItsLongValue() {
        String current =
                """
                - id: whole-fill
                  add-column:
                    table: kekrop_t
                    column: {name: a, type: LONG}
                    fill: {constant: 1.0}
                """;
        List<String> violations = new ArrayList<>();

        ChangeLogYamlDatabase database =
                SchemaChangeLogParser.parseDatabase(
                        source(Map.of(path("current.yaml"), current)), DB, violations);

        assertThat(violations).isEmpty();
        assertThat(database).isNotNull();
        assertThat(bodies(database))
                .contains(
                        declarative(
                                new ChangeLogYamlOperation.AddColumn(
                                        "kekrop_t",
                                        new ColumnShape("a", ColumnType.LONG, -1, -1, -1, false),
                                        new ChangeLogYamlOperation.Fill.Constant(1L))));
    }

    // Pins DATABASE-HANDLER-YAML-7.
    @Test
    @DisplayName("a fill constant outside the long range is a violation, never wrapped")
    void aFillConstantOutsideTheLongRangeIsAViolation() {
        String current =
                """
                - id: huge-fill
                  add-column:
                    table: kekrop_t
                    column: {name: a, type: LONG}
                    fill: {constant: 9223372036854775808}
                """;
        List<String> violations = new ArrayList<>();

        SchemaChangeLogParser.parseDatabase(
                source(Map.of(path("current.yaml"), current)), DB, violations);

        assertThat(violations)
                .singleElement()
                .asString()
                .contains("huge-fill")
                .contains("fill constant value '9223372036854775808' is not a whole number");
    }

    // Pins DATABASE-HANDLER-YAML-7, DATABASE-HANDLER-YAML-13.
    @Test
    @DisplayName(
            "add-column with a constant fill of the matching YAML type on a BOOL, INT, STRING, TEXT or UUID "
                    + "column parses to a Fill.Constant carrying the column's own Java type")
    void typedFillConstantsOfTheMatchingYamlTypeParseToTheColumnsJavaType() {
        String uuid = "123e4567-e89b-12d3-a456-426614174000";
        String current =
                """
                - id: add-bool
                  add-column:
                    table: kekrop_t
                    column: {name: flag, type: BOOL, notNull: true}
                    fill: {constant: false}
                - id: add-int
                  add-column:
                    table: kekrop_t
                    column: {name: qty, type: INT}
                    fill: {constant: 2147483647}
                - id: add-string
                  add-column:
                    table: kekrop_t
                    column: {name: label, type: STRING, length: 5}
                    fill: {constant: "abcde"}
                - id: add-text
                  add-column:
                    table: kekrop_t
                    column: {name: notes, type: TEXT}
                    fill: {constant: "no"}
                - id: add-uuid
                  add-column:
                    table: kekrop_t
                    column: {name: ref, type: UUID}
                    fill: {constant: "123e4567-e89b-12d3-a456-426614174000"}
                """;
        List<String> violations = new ArrayList<>();

        ChangeLogYamlDatabase database =
                SchemaChangeLogParser.parseDatabase(
                        source(Map.of(path("current.yaml"), current)), DB, violations);

        assertThat(violations).isEmpty();
        assertThat(database).isNotNull();
        List<Object> values =
                bodies(database).stream()
                        .map(body -> ((ChangeLogYamlOperation.AddColumn) operationOf(body)).fill())
                        .map(fill -> ((ChangeLogYamlOperation.Fill.Constant) fill).value())
                        .toList();
        assertThat(values)
                .containsExactly(false, 2147483647, "abcde", "no", java.util.UUID.fromString(uuid));
    }

    // Pins DATABASE-HANDLER-YAML-13.
    @Test
    @DisplayName(
            "a BOOL fill constant that is a string or a number is a violation naming the entry and the value")
    void aBoolFillConstantThatIsNotAYamlBooleanIsAViolation() {
        assertThat(
                        violationsOfEntry(
                                """
                                add-column:
                                  table: kekrop_t
                                  column: {name: a, type: BOOL}
                                  fill: {constant: "false"}
                                """))
                .singleElement()
                .asString()
                .contains("entry-1")
                .contains("false");
        assertThat(
                        violationsOfEntry(
                                """
                                add-column:
                                  table: kekrop_t
                                  column: {name: a, type: BOOL}
                                  fill: {constant: 0}
                                """))
                .singleElement()
                .asString()
                .contains("entry-1")
                .contains("0");
        assertThat(
                        violationsOfEntry(
                                """
                                add-column:
                                  table: kekrop_t
                                  column: {name: a, type: BOOL}
                                  fill: {constant: 1}
                                """))
                .singleElement()
                .asString()
                .contains("entry-1")
                .contains("1");
    }

    // Pins DATABASE-HANDLER-YAML-13.
    @Test
    @DisplayName(
            "an INT fill constant that is out of the int range, fractional, a string or a boolean is a "
                    + "violation naming the entry and the value, never truncated or wrapped")
    void anIntFillConstantOutsideTheIntRangeOrOfAnotherTypeIsAViolation() {
        assertThat(
                        violationsOfEntry(
                                """
                                add-column:
                                  table: kekrop_t
                                  column: {name: a, type: INT}
                                  fill: {constant: 2147483648}
                                """))
                .singleElement()
                .asString()
                .contains("entry-1")
                .contains("2147483648");
        assertThat(
                        violationsOfEntry(
                                """
                                add-column:
                                  table: kekrop_t
                                  column: {name: a, type: INT}
                                  fill: {constant: -2147483649}
                                """))
                .singleElement()
                .asString()
                .contains("entry-1")
                .contains("-2147483649");
        assertThat(
                        violationsOfEntry(
                                """
                                add-column:
                                  table: kekrop_t
                                  column: {name: a, type: INT}
                                  fill: {constant: 1.5}
                                """))
                .singleElement()
                .asString()
                .contains("entry-1")
                .contains("1.5");
        assertThat(
                        violationsOfEntry(
                                """
                                add-column:
                                  table: kekrop_t
                                  column: {name: a, type: INT}
                                  fill: {constant: "5"}
                                """))
                .singleElement()
                .asString()
                .contains("entry-1")
                .contains("5");
        assertThat(
                        violationsOfEntry(
                                """
                                add-column:
                                  table: kekrop_t
                                  column: {name: a, type: INT}
                                  fill: {constant: true}
                                """))
                .singleElement()
                .asString()
                .contains("entry-1")
                .contains("true");
    }

    // Pins DATABASE-HANDLER-YAML-13, DATABASE-HANDLER-YAML-14.
    @Test
    @DisplayName(
            "a number, a boolean (including an unquoted YAML 1.1 no) or a date as the constant of a STRING, "
                    + "TEXT or UUID column is a violation naming the entry and the value and telling the author to quote it")
    void aNonStringFillConstantOnAStringLikeColumnIsAViolationTellingToQuote() {
        for (String type : List.of("STRING", "TEXT", "UUID")) {
            for (String value : List.of("123", "no", "yes", "true", "2024-01-02")) {
                assertThat(
                                violationsOfEntry(
                                        """
                                        add-column:
                                          table: kekrop_t
                                          column: {name: a, type: %s}
                                          fill: {constant: %s}
                                        """
                                                .formatted(type, value)))
                        .as(type + " constant " + value)
                        .singleElement()
                        .asString()
                        .contains("entry-1")
                        .contains(value)
                        .containsIgnoringCase("quote");
            }
        }
    }

    // Pins DATABASE-HANDLER-YAML-15.
    @Test
    @DisplayName(
            "a STRING constant longer than the column length is a violation naming the entry and the value; "
                    + "one of exactly the length is accepted")
    void aStringFillConstantLongerThanTheColumnLengthIsAViolation() {
        assertThat(
                        violationsOfEntry(
                                """
                                add-column:
                                  table: kekrop_t
                                  column: {name: a, type: STRING, length: 3}
                                  fill: {constant: "abcd"}
                                """))
                .singleElement()
                .asString()
                .contains("entry-1")
                .contains("abcd");
        assertThat(
                        violationsOfEntry(
                                """
                                add-column:
                                  table: kekrop_t
                                  column: {name: a, type: STRING, length: 3}
                                  fill: {constant: "abc"}
                                """))
                .isEmpty();
    }

    // Pins DATABASE-HANDLER-YAML-15.
    @Test
    @DisplayName(
            "a STRING, TEXT or UUID constant containing the NUL character is a violation naming the entry")
    void aFillConstantContainingNulIsAViolation() {
        for (String type : List.of("STRING", "TEXT", "UUID")) {
            assertThat(
                            violationsOfEntry(
                                    """
                                    add-column:
                                      table: kekrop_t
                                      column: {name: a, type: %s}
                                      fill: {constant: "ab\\0cd"}
                                    """
                                            .formatted(type)))
                    .as(type + " constant with NUL")
                    .singleElement()
                    .asString()
                    .contains("entry-1")
                    .doesNotContain("only supported for a LONG column");
        }
    }

    // Pins DATABASE-HANDLER-YAML-15.
    @Test
    @DisplayName(
            "a UUID constant that does not parse as a UUID is a violation naming the entry and the value")
    void aUuidFillConstantThatIsNotAUuidIsAViolation() {
        assertThat(
                        violationsOfEntry(
                                """
                                add-column:
                                  table: kekrop_t
                                  column: {name: a, type: UUID}
                                  fill: {constant: "not-a-uuid"}
                                """))
                .singleElement()
                .asString()
                .contains("entry-1")
                .contains("not-a-uuid");
    }

    // Pins DATABASE-HANDLER-YAML-15.
    @Test
    @DisplayName(
            "a STRING constant's length is counted in Unicode code points: N supplementary characters fit "
                    + "a length N column and N+1 do not")
    void aStringFillConstantLengthIsCountedInCodePoints() {
        String threeEmoji = "\uD83D\uDE00".repeat(3);

        assertThat(
                        violationsOfEntry(
                                """
                                add-column:
                                  table: kekrop_t
                                  column: {name: a, type: STRING, length: 3}
                                  fill: {constant: "%s"}
                                """
                                        .formatted(threeEmoji)))
                .isEmpty();
        assertThat(
                        violationsOfEntry(
                                """
                                add-column:
                                  table: kekrop_t
                                  column: {name: a, type: STRING, length: 3}
                                  fill: {constant: "%s"}
                                """
                                        .formatted(threeEmoji + "\uD83D\uDE00")))
                .singleElement()
                .asString()
                .contains("entry-1");
    }

    // Pins DATABASE-HANDLER-YAML-15.
    @Test
    @DisplayName(
            "a UUID constant that is not canonical 8-4-4-4-12 hex, including the lenient 1-1-1-1-1 that "
                    + "UUID.fromString accepts, is a violation naming the entry and the value")
    void aUuidFillConstantThatIsNotCanonicalIsAViolation() {
        for (String lenient :
                List.of(
                        "1-1-1-1-1",
                        "123e4567e89b12d3a456426614174000",
                        "123e4567-e89b-12d3-a456-42661417400",
                        "123e4567-e89b-12d3-a456-4266141740000")) {
            assertThat(
                            violationsOfEntry(
                                    """
                                    add-column:
                                      table: kekrop_t
                                      column: {name: a, type: UUID}
                                      fill: {constant: "%s"}
                                    """
                                            .formatted(lenient)))
                    .as(lenient)
                    .singleElement()
                    .asString()
                    .contains("entry-1")
                    .contains(lenient);
        }
    }

    // Pins DATABASE-HANDLER-YAML-15.
    @Test
    @DisplayName(
            "a STRING or TEXT constant whose modified-UTF-8 encoding exceeds 65535 bytes is a violation "
                    + "naming the entry; one of exactly 65535 bytes is accepted")
    void aFillConstantBeyondTheClassFileStringLimitIsAViolation() {
        String euro = "€";

        for (String type : List.of("STRING", "TEXT")) {
            String length = type.equals("STRING") ? ", length: 30000" : "";
            assertThat(
                            violationsOfEntry(
                                    """
                                    add-column:
                                      table: kekrop_t
                                      column: {name: a, type: %s%s}
                                      fill: {constant: "%s"}
                                    """
                                            .formatted(type, length, euro.repeat(21846))))
                    .as(type + " over the limit")
                    .singleElement()
                    .asString()
                    .contains("entry-1");
            assertThat(
                            violationsOfEntry(
                                    """
                                    add-column:
                                      table: kekrop_t
                                      column: {name: a, type: %s%s}
                                      fill: {constant: "%s"}
                                    """
                                            .formatted(type, length, euro.repeat(21845))))
                    .as(type + " at the limit")
                    .isEmpty();
        }
    }

    // Pins DATABASE-HANDLER-YAML-7.
    @Test
    @DisplayName(
            "a constant fill on a DECIMAL, DATE, TIMESTAMP, ENUM or JSONB column stays a violation naming "
                    + "the entry and the column type")
    void aFillConstantOnAnUnsupportedColumnTypeStaysAViolationNamingTheType() {
        for (String type : List.of("DECIMAL", "DATE", "TIMESTAMP", "JSONB")) {
            assertThat(
                            violationsOfEntry(
                                    """
                                    add-column:
                                      table: kekrop_t
                                      column: {name: a, type: %s}
                                      fill: {constant: 1}
                                    """
                                            .formatted(type)))
                    .as(type)
                    .singleElement()
                    .asString()
                    .contains("entry-1")
                    .contains(type);
        }
    }

    // Pins DATABASE-HANDLER-YAML-7.
    @Test
    @DisplayName(
            "a blank using on a change-type is a violation (narrowing included), and java requires a class "
                    + "and an affects mapping")
    void changeTypeNeedsANonBlankUsingAndJavaNeedsClassAndAffects() {
        assertThat(
                        violationsOfEntry(
                                """
                                change-type:
                                  table: kekrop_t
                                  column: c
                                  to: {type: STRING, length: 5}
                                  using: "   "
                                """))
                .singleElement()
                .asString()
                .contains("missing or blank required 'using' field");
        assertThat(
                        violationsOfEntry(
                                """
                                change-type:
                                  table: kekrop_t
                                  column: c
                                  to: {type: STRING, length: 5}
                                  using: left(c, 5)
                                """))
                .isEmpty();
        assertThat(
                        violationsOfEntry(
                                """
                                java:
                                  affects: {table: kekrop_t, column: c, type: LONG}
                                """))
                .singleElement()
                .asString()
                .contains("missing or blank required 'class' field");
        assertThat(
                        violationsOfEntry(
                                """
                                java:
                                  class: com.acme.M
                                """))
                .singleElement()
                .asString()
                .contains("java requires an 'affects' mapping");
    }

    // ------------------------------------------------------------------------------------------------
    // YAML-8: snapshot
    // ------------------------------------------------------------------------------------------------

    // Pins DATABASE-HANDLER-YAML-8.
    @Test
    @DisplayName(
            "a snapshot index entry records columns, unique and where only: no index method and no "
                    + "operator class")
    void aSnapshotIndexEntryRecordsNoIndexMethodAndNoOperatorClass() {
        assertThat(SnapshotTable.Index.class.getRecordComponents())
                .extracting(java.lang.reflect.RecordComponent::getName)
                .containsExactly("columns", "unique", "where");
    }

    // Pins DATABASE-HANDLER-YAML-8.
    @Test
    @DisplayName(
            "a release snapshot maps each table to a columns list of full shapes with optional indexes "
                    + "and foreignKeys; a table without columns is a violation")
    void aSnapshotTableCarriesFullColumnShapesWithOptionalIndexesAndForeignKeys() {
        Map<String, Object> table = new LinkedHashMap<>();
        table.put(
                "columns",
                List.of(
                        mapOf("name", "id", "type", "LONG", "notNull", true),
                        mapOf("name", "email", "type", "STRING", "length", 120)));
        table.put(
                "indexes",
                List.of(
                        mapOf(
                                "columns",
                                List.of("email"),
                                "unique",
                                true,
                                "where",
                                "email <> ''")));
        table.put(
                "foreignKeys",
                List.of(mapOf("column", "owner_id", "referencedTable", "kekrop_owner")));
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("kekrop_t", table);
        snapshot.put("kekrop_plain", mapOf("columns", List.of(mapOf("name", "x", "type", "BOOL"))));
        List<String> violations = new ArrayList<>();

        ChangeLogYamlDatabase database =
                SchemaChangeLogParser.parseDatabase(
                        source(
                                Map.of(
                                        path("v1.yaml"),
                                        releaseYaml(List.of(), List.of(), snapshot))),
                        DB,
                        violations);

        assertThat(violations).isEmpty();
        assertThat(database).isNotNull();
        Map<String, SnapshotTable> parsed = database.releases().getFirst().snapshot();
        assertThat(parsed.get("kekrop_t").columns())
                .containsExactly(
                        new ColumnShape("id", ColumnType.LONG, -1, -1, -1, true),
                        new ColumnShape("email", ColumnType.STRING, 120, -1, -1, false));
        assertThat(parsed.get("kekrop_t").indexes())
                .containsExactly(new SnapshotTable.Index(List.of("email"), true, "email <> ''"));
        assertThat(parsed.get("kekrop_t").foreignKeys())
                .containsExactly(new SnapshotTable.ForeignKey("owner_id", "kekrop_owner"));
        assertThat(parsed.get("kekrop_plain").indexes()).isEmpty();
        assertThat(parsed.get("kekrop_plain").foreignKeys()).isEmpty();

        assertThat(
                        violationsOfRelease(
                                releaseYaml(
                                        List.of(),
                                        List.of(),
                                        mapOf("kekrop_t", mapOf("indexes", List.of())))))
                .singleElement()
                .asString()
                .contains("snapshot table 'kekrop_t': missing required 'columns' list");
    }

    // ------------------------------------------------------------------------------------------------
    // YAML-10: checksums
    // ------------------------------------------------------------------------------------------------

    // Pins DATABASE-HANDLER-YAML-10.
    @Test
    @DisplayName(
            "the release checksum ignores formatting, comments and key order but not content or list "
                    + "order; an entry's own checksum is a separate lowercase 64-hex SHA-256 over its raw node")
    void theChecksumCoversContentAndListOrderOnlyAndEachEntryHasItsOwn() {
        Map<String, Object> snapshot = snapshot("kekrop_t", "a");
        List<Map<String, Object>> entries =
                List.of(
                        mapOf("id", "e1", "drop-column", mapOf("table", "kekrop_t", "column", "a")),
                        mapOf(
                                "id",
                                "e2",
                                "drop-column",
                                mapOf("table", "kekrop_t", "column", "b")));
        List<String> after = List.of("v1", "v2");
        String checksum = checksumOf(after, entries, snapshot);

        // Same content: block style with comments and a shuffled key order, versus flow style.
        DumperOptions flow = new DumperOptions();
        flow.setDefaultFlowStyle(DumperOptions.FlowStyle.FLOW);
        Map<String, Object> shuffled = new LinkedHashMap<>();
        shuffled.put("snapshot", snapshot);
        shuffled.put("entries", entries);
        shuffled.put("checksum", checksum);
        shuffled.put("after", after);
        String reformatted =
                "# a comment\n" + new Yaml(flow).dump(shuffled) + "\n# another comment\n";
        // Different content: the same two entries in the opposite order, same recorded checksum.
        Map<String, Object> reorderedEntries = new LinkedHashMap<>();
        reorderedEntries.put("after", after);
        reorderedEntries.put("checksum", checksum);
        reorderedEntries.put("snapshot", snapshot);
        reorderedEntries.put("entries", List.of(entries.get(1), entries.get(0)));
        Map<String, Object> reorderedAfter = new LinkedHashMap<>();
        reorderedAfter.put("after", List.of("v2", "v1"));
        reorderedAfter.put("checksum", checksum);
        reorderedAfter.put("snapshot", snapshot);
        reorderedAfter.put("entries", entries);

        assertThat(violationsOfRelease(reformatted)).isEmpty();
        assertThat(violationsOfRelease(YAML.dump(reorderedEntries)))
                .singleElement()
                .asString()
                .contains("does not match its content");
        assertThat(violationsOfRelease(YAML.dump(reorderedAfter)))
                .singleElement()
                .asString()
                .contains("does not match its content");

        List<String> violations = new ArrayList<>();
        ChangeLogYamlDatabase database =
                SchemaChangeLogParser.parseDatabase(
                        source(Map.of(path("current.yaml"), YAML.dump(entries))), DB, violations);
        assertThat(database).isNotNull();
        String first = database.current().getFirst().checksum();
        String second = database.current().get(1).checksum();
        assertThat(first).matches("[0-9a-f]{64}");
        assertThat(first)
                .isEqualTo(CanonicalJson.sha256Hex(CanonicalJson.canonicalize(entries.getFirst())));
        assertThat(second).isNotEqualTo(first);
    }

    // ------------------------------------------------------------------------------------------------
    // A long scalar of supplementary-plane characters must load (SnakeYAML 2.3 threw on the
    // 1024-char buffer)
    // ------------------------------------------------------------------------------------------------

    // Pins DATABASE-HANDLER-CHANGELOG-2.
    @Test
    @DisplayName(
            "a plain scalar of 1100 supplementary-plane characters loads with its full value, never an "
                    + "unaddressed parser exception")
    void aLongPlainScalarOfSupplementaryCharactersLoadsInFull() {
        String longValue = Character.toString(0x1F600).repeat(1100);

        for (int alignment = 0; alignment < 2; alignment++) {
            assertThat(loadChangeTypeUsing("using: " + longValue, alignment).using())
                    .isEqualTo(longValue);
        }
    }

    // Pins DATABASE-HANDLER-CHANGELOG-2.
    @Test
    @DisplayName(
            "a quoted scalar of 1100 supplementary-plane characters on a later line loads with its full "
                    + "value, never an unaddressed parser exception")
    void aLongQuotedScalarOfSupplementaryCharactersLoadsInFull() {
        String longValue = Character.toString(0x1F600).repeat(1100);

        for (int alignment = 0; alignment < 2; alignment++) {
            assertThat(loadChangeTypeUsing("using: \"" + longValue + "\"", alignment).using())
                    .isEqualTo(longValue);
        }
    }

    /**
     * Loads a change-type entry whose {@code using} line is the one given; {@code alignment} (0 or 1) pads a
     * leading comment so the value starts at both parities of the reader's 1024-char buffer, because a surrogate
     * pair straddling the buffer boundary is what the old SnakeYAML mishandled.
     */
    private static @NotNull ChangeLogYamlOperation.ChangeType loadChangeTypeUsing(
            @NotNull String usingLine, int alignment) {
        String current =
                """
                - id: change-ty
                  # %s
                  change-type:
                    table: kekrop_account
                    column: nickname
                    to: {type: STRING, length: 50, notNull: true}
                    %s
                """
                        .formatted("x".repeat(alignment), usingLine);
        List<String> violations = new ArrayList<>();

        ChangeLogYamlDatabase database =
                SchemaChangeLogParser.parseDatabase(
                        source(Map.of(path("current.yaml"), current)), DB, violations);

        assertThat(violations).isEmpty();
        assertThat(database).isNotNull();
        return (ChangeLogYamlOperation.ChangeType) operationOf(bodies(database).getFirst());
    }

    // ------------------------------------------------------------------------------------------------

    private static @NotNull String path(@NotNull String fileName) {
        return ROOT + "/" + DB + "/" + fileName;
    }

    private static @NotNull List<String> violationsOfRelease(@NotNull String releaseYaml) {
        List<String> violations = new ArrayList<>();
        SchemaChangeLogParser.parseDatabase(
                source(Map.of(path("v1.yaml"), releaseYaml)), DB, violations);
        return violations;
    }

    /** The violations parsing one {@code current.yaml} entry (given as the operation lines) reports. */
    private static @NotNull List<String> violationsOfEntry(@NotNull String operationYaml) {
        String indented =
                operationYaml.lines().map(line -> "  " + line).reduce("", (a, b) -> a + b + "\n");
        List<String> violations = new ArrayList<>();
        SchemaChangeLogParser.parseDatabase(
                source(Map.of(path("current.yaml"), "- id: entry-1\n" + indented)), DB, violations);
        return violations;
    }

    private static @NotNull List<ChangeLogYamlEntryBody> bodies(
            @NotNull ChangeLogYamlDatabase database) {
        return database.current().stream().map(ChangeLogYamlEntry::body).toList();
    }

    private static @NotNull ChangeLogYamlEntryBody declarative(
            @NotNull ChangeLogYamlOperation operation) {
        return new ChangeLogYamlEntryBody.Declarative(operation);
    }

    private static @NotNull ChangeLogYamlOperation operationOf(
            @NotNull ChangeLogYamlEntryBody body) {
        return ((ChangeLogYamlEntryBody.Declarative) body).operation();
    }

    private static @NotNull Map<String, Object> mapOf(Object... keyValuePairs) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keyValuePairs.length; i += 2) {
            map.put((String) keyValuePairs[i], keyValuePairs[i + 1]);
        }
        return map;
    }

    private static @NotNull Map<String, Object> snapshot(
            @NotNull String table, @NotNull String... columns) {
        List<Map<String, Object>> shapes = new ArrayList<>();
        for (String column : columns) {
            shapes.add(mapOf("name", column, "type", "STRING", "length", 255, "notNull", false));
        }
        return mapOf(table, mapOf("columns", shapes));
    }

    private static @NotNull String checksumOf(
            @NotNull List<String> after,
            @NotNull List<Map<String, Object>> entries,
            @NotNull Map<String, Object> snapshot) {
        return CanonicalJson.sha256Hex(
                CanonicalJson.canonicalize(
                        mapOf("after", after, "entries", entries, "snapshot", snapshot)));
    }

    private static @NotNull String releaseYaml(
            @NotNull List<String> after,
            @NotNull List<Map<String, Object>> entries,
            @NotNull Map<String, Object> snapshot) {
        return YAML.dump(
                mapOf(
                        "after",
                        after,
                        "checksum",
                        checksumOf(after, entries, snapshot),
                        "snapshot",
                        snapshot,
                        "entries",
                        entries));
    }

    /** An in-memory {@link ChangeLogSource}: a file is a map entry, a directory is any common path prefix. */
    private static @NotNull ChangeLogSource source(@NotNull Map<String, String> files) {
        return new ChangeLogSource() {
            @Override
            public byte @Nullable [] read(@NotNull String path) {
                String content = files.get(path);
                return content == null ? null : content.getBytes(StandardCharsets.UTF_8);
            }

            @Override
            public @NotNull List<@NotNull String> list(@NotNull String path) {
                TreeSet<String> names = new TreeSet<>();
                for (String key : new TreeMap<>(files).keySet()) {
                    if (key.startsWith(path + "/")) {
                        names.add(key.substring(path.length() + 1).split("/")[0]);
                    }
                }
                return List.copyOf(names);
            }
        };
    }
}
