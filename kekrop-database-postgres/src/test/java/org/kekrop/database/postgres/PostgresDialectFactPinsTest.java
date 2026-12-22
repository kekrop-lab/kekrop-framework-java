package org.kekrop.database.postgres;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.GinOperatorClass;
import org.kekrop.database.IndexMethod;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.IndexMeta;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.database.core.schema.SchemaOperation;

/**
 * Pins of the {@code docs/kekrop-database-postgres} facts that no scenario in {@link PostgresDialectTest}
 * pins whole: the ENUM column type mapping, the shape of {@code CreateTable}, and each rule of the
 * deterministic index and foreign-key naming, one fingerprint condition per test. SQL-text level only; no
 * live database.
 */
@DisplayName("PostgresDialect fact pins")
class PostgresDialectFactPinsTest {

    private static final PostgresDialect DIALECT = new PostgresDialect();

    private enum Status {
        ACTIVE,
        BLOCKED
    }

    // ------------------------------------------------------------------------------------------------
    // Type mapping
    // ------------------------------------------------------------------------------------------------

    // Pins DATABASE-POSTGRES-TYPES-1, DATABASE-POSTGRES-TYPES-3.
    @Test
    @DisplayName(
            "ENUM renders byte-for-byte like STRING (varchar(length)), with no database enum type and "
                    + "no CHECK constraint, in AddColumn, AlterColumnLength and CreateTable")
    void enumRendersByteForByteLikeStringWithNoEnumTypeAndNoCheckConstraint() {
        AttributeMeta enumColumn =
                new AttributeMeta("status", ColumnType.ENUM, 20, -1, -1, true, null, Status.class);
        AttributeMeta stringColumn =
                new AttributeMeta("status", ColumnType.STRING, 20, -1, -1, true, null);

        List<String> enumAdd = DIALECT.ddl(new SchemaOperation.AddColumn("app_t", enumColumn));
        List<String> stringAdd = DIALECT.ddl(new SchemaOperation.AddColumn("app_t", stringColumn));
        List<String> enumAlter =
                DIALECT.ddl(new SchemaOperation.AlterColumnLength("app_t", enumColumn));
        List<String> stringAlter =
                DIALECT.ddl(new SchemaOperation.AlterColumnLength("app_t", stringColumn));
        List<String> enumCreate =
                DIALECT.ddl(
                        new SchemaOperation.CreateTable(
                                new TableMeta(
                                        "app_t",
                                        SchemaMode.MANAGED,
                                        List.of(enumColumn),
                                        List.of())));
        List<String> stringCreate =
                DIALECT.ddl(
                        new SchemaOperation.CreateTable(
                                new TableMeta(
                                        "app_t",
                                        SchemaMode.MANAGED,
                                        List.of(stringColumn),
                                        List.of())));

        assertThat(enumAdd)
                .containsExactly("ALTER TABLE app_t ADD COLUMN status varchar(20) NOT NULL");
        assertThat(enumAdd).isEqualTo(stringAdd);
        assertThat(enumAlter)
                .containsExactly("ALTER TABLE app_t ALTER COLUMN status TYPE varchar(20)");
        assertThat(enumAlter).isEqualTo(stringAlter);
        assertThat(enumCreate).isEqualTo(stringCreate);
        assertThat(
                        String.join("\n", enumAdd)
                                + String.join("\n", enumAlter)
                                + String.join("\n", enumCreate))
                .doesNotContain("CHECK")
                .doesNotContain("CREATE TYPE")
                .doesNotContain("ENUM");
    }

    // ------------------------------------------------------------------------------------------------
    // CreateTable shape
    // ------------------------------------------------------------------------------------------------

    // Pins DATABASE-POSTGRES-DDL-4.
    @Test
    @DisplayName(
            "CreateTable embeds no index and no foreign key: a reference column and a model index "
                    + "render as plain column text, with indexes and foreign keys left to their own operations")
    void createTableEmbedsNoIndexAndNoForeignKey() {
        AttributeMeta reference =
                new AttributeMeta("owner_id", ColumnType.LONG, -1, -1, -1, true, "app_users");
        AttributeMeta email =
                new AttributeMeta("email", ColumnType.STRING, 80, -1, -1, false, null);
        TableMeta table =
                new TableMeta(
                        "app_orders",
                        SchemaMode.MANAGED,
                        List.of(reference, email),
                        List.of(new IndexMeta(List.of("email"), true, "")));

        List<String> rendered = DIALECT.ddl(new SchemaOperation.CreateTable(table));

        assertThat(rendered)
                .containsExactly(
                        "CREATE TABLE app_orders (id bigint GENERATED ALWAYS AS IDENTITY "
                                + "PRIMARY KEY, owner_id bigint NOT NULL, email varchar(80))");
    }

    // ------------------------------------------------------------------------------------------------
    // Index naming
    // ------------------------------------------------------------------------------------------------

    // Pins DATABASE-POSTGRES-NAMING-1.
    @Test
    @DisplayName("A readable index name is <table>_ix_<col1>_<col2> with a _u suffix when unique")
    void readableIndexNameJoinsTableAndColumnsWithUniqueSuffix() {
        assertThat(indexName("app_users", new IndexMeta(List.of("last", "first"), false, "")))
                .isEqualTo("app_users_ix_last_first");
        assertThat(indexName("app_users", new IndexMeta(List.of("last", "first"), true, "")))
                .isEqualTo("app_users_ix_last_first_u");
    }

    // Pins DATABASE-POSTGRES-NAMING-3, DATABASE-POSTGRES-NAMING-11.
    @Test
    @DisplayName(
            "An index with a where predicate takes <table>_ix_<%08x of table|columns|unique|where>[_u], "
                    + "whether unique or not")
    void indexWithWherePredicateTakesTheFingerprintOfItsFullDefinition() {
        assertThat(
                        indexName(
                                "app_users",
                                new IndexMeta(List.of("email"), true, "deleted_at IS NULL")))
                .isEqualTo("app_users_ix_" + hex("app_users|email|true|deleted_at IS NULL") + "_u");
        assertThat(indexName("t", new IndexMeta(List.of("a", "b"), false, "x > 1")))
                .isEqualTo("t_ix_" + hex("t|a,b|false|x > 1"));
    }

    // Pins DATABASE-POSTGRES-NAMING-13, DATABASE-POSTGRES-NAMING-11.
    @Test
    @DisplayName(
            "A GIN index always takes <table>_ix_<8 hex>, with no where predicate and no column "
                    + "guard involved, and never the readable name its BTREE twin keeps")
    void ginIndexAlwaysTakesTheFingerprintNameWhileTheBtreeTwinStaysReadable() {
        IndexMeta btree = new IndexMeta(List.of("doc"), false, "");
        IndexMeta gin =
                new IndexMeta(
                        List.of("doc"), false, "", IndexMethod.GIN, GinOperatorClass.JSONB_OPS);

        String btreeName = indexName("app_docs", btree);
        String ginName = indexName("app_docs", gin);

        assertThat(btreeName).isEqualTo("app_docs_ix_doc");
        assertThat(ginName).matches("app_docs_ix_[0-9a-f]{8}");
        assertThat(ginName).isNotEqualTo(btreeName);
    }

    // Pins DATABASE-POSTGRES-NAMING-13, DATABASE-POSTGRES-NAMING-11.
    @Test
    @DisplayName(
            "Two GIN indexes over the same columns differing only in operator class, or only in where, "
                    + "render different names; equal but distinct instances render the same name")
    void ginIndexFingerprintCoversTheOperatorClassAndIsStableAcrossInstances() {
        IndexMeta defaultOps =
                new IndexMeta(
                        List.of("doc"), false, "", IndexMethod.GIN, GinOperatorClass.JSONB_OPS);
        IndexMeta pathOps =
                new IndexMeta(
                        List.of("doc"),
                        false,
                        "",
                        IndexMethod.GIN,
                        GinOperatorClass.JSONB_PATH_OPS);
        IndexMeta partialPathOps =
                new IndexMeta(
                        List.of("doc"),
                        false,
                        "doc IS NOT NULL",
                        IndexMethod.GIN,
                        GinOperatorClass.JSONB_PATH_OPS);
        IndexMeta pathOpsAgain =
                new IndexMeta(
                        List.of("doc"),
                        false,
                        "",
                        IndexMethod.GIN,
                        GinOperatorClass.JSONB_PATH_OPS);

        assertThat(indexName("app_docs", defaultOps)).isNotEqualTo(indexName("app_docs", pathOps));
        assertThat(indexName("app_docs", pathOps))
                .isNotEqualTo(indexName("app_docs", partialPathOps));
        assertThat(indexName("app_docs", pathOps)).isEqualTo(indexName("app_docs", pathOpsAgain));
    }

    // Pins DATABASE-POSTGRES-NAMING-13.
    @Test
    @DisplayName("The name of a BTREE index is unchanged whether its method is stated or defaulted")
    void btreeIndexNameIsUnchangedByTheMethodMembers() {
        IndexMeta defaulted = new IndexMeta(List.of("last", "first"), true, "");
        IndexMeta stated =
                new IndexMeta(
                        List.of("last", "first"),
                        true,
                        "",
                        IndexMethod.BTREE,
                        GinOperatorClass.JSONB_OPS);

        assertThat(indexName("app_users", stated)).isEqualTo("app_users_ix_last_first_u");
        assertThat(indexName("app_users", stated)).isEqualTo(indexName("app_users", defaulted));
    }

    // Pins DATABASE-POSTGRES-NAMING-14, DATABASE-POSTGRES-NAMING-11.
    @Test
    @DisplayName(
            "A unique index with nullsNotDistinct takes <table>_ix_<%08x of table|columns|unique|where"
                    + "|nullsnotdistinct>_u, with an empty where as well as with a predicate")
    void flaggedUniqueIndexTakesTheFingerprintOfItsDefinitionWithTheFlagAppended() {
        IndexMeta plain = new IndexMeta(List.of("last", "first"), true, "");
        IndexMeta flagged =
                new IndexMeta(
                        List.of("last", "first"),
                        true,
                        "",
                        IndexMethod.BTREE,
                        GinOperatorClass.JSONB_OPS,
                        true);
        IndexMeta flaggedPartial =
                new IndexMeta(
                        List.of("email"),
                        true,
                        "deleted_at IS NULL",
                        IndexMethod.BTREE,
                        GinOperatorClass.JSONB_OPS,
                        true);

        assertThat(indexName("app_users", flagged))
                .isEqualTo(
                        "app_users_ix_"
                                + hex("app_users|last,first|true||nullsnotdistinct")
                                + "_u");
        assertThat(indexName("app_users", flaggedPartial))
                .isEqualTo(
                        "app_users_ix_"
                                + hex("app_users|email|true|deleted_at IS NULL|nullsnotdistinct")
                                + "_u");
        assertThat(indexName("app_users", plain)).isEqualTo("app_users_ix_last_first_u");
    }

    // Pins DATABASE-POSTGRES-NAMING-14.
    @Test
    @DisplayName(
            "The flagged unique index never takes the name of the plain unique index over the same "
                    + "columns, with or without a where predicate, while the plain one keeps its current name")
    void flaggedUniqueIndexNeverCollidesWithThePlainUniqueIndexOverTheSameColumns() {
        IndexMeta plain = new IndexMeta(List.of("email"), true, "");
        IndexMeta flagged =
                new IndexMeta(
                        List.of("email"),
                        true,
                        "",
                        IndexMethod.BTREE,
                        GinOperatorClass.JSONB_OPS,
                        true);
        IndexMeta plainPartial = new IndexMeta(List.of("email"), true, "deleted_at IS NULL");
        IndexMeta flaggedPartial =
                new IndexMeta(
                        List.of("email"),
                        true,
                        "deleted_at IS NULL",
                        IndexMethod.BTREE,
                        GinOperatorClass.JSONB_OPS,
                        true);

        assertThat(indexName("app_users", flagged)).isNotEqualTo(indexName("app_users", plain));
        assertThat(indexName("app_users", flaggedPartial))
                .isNotEqualTo(indexName("app_users", plainPartial));
        assertThat(indexName("app_users", plain)).isEqualTo("app_users_ix_email_u");
        assertThat(indexName("app_users", plainPartial))
                .isEqualTo("app_users_ix_" + hex("app_users|email|true|deleted_at IS NULL") + "_u");
    }

    // Pins DATABASE-POSTGRES-NAMING-14, DATABASE-POSTGRES-NAMING-11.
    @Test
    @DisplayName(
            "Equal but distinct flagged IndexMeta instances render the identical name, and an explicit "
                    + "false flag renders the readable name the plain index has")
    void flaggedIndexNameIsStableAcrossInstancesAndAnExplicitFalseFlagKeepsTheReadableName() {
        IndexMeta first =
                new IndexMeta(
                        List.of("email"),
                        true,
                        "",
                        IndexMethod.BTREE,
                        GinOperatorClass.JSONB_OPS,
                        true);
        IndexMeta second =
                new IndexMeta(
                        List.of("email"),
                        true,
                        "",
                        IndexMethod.BTREE,
                        GinOperatorClass.JSONB_OPS,
                        true);
        IndexMeta explicitFalse =
                new IndexMeta(
                        List.of("email"),
                        true,
                        "",
                        IndexMethod.BTREE,
                        GinOperatorClass.JSONB_OPS,
                        false);

        assertThat(indexName("app_users", first)).isEqualTo(indexName("app_users", second));
        assertThat(indexName("app_users", explicitFalse)).isEqualTo("app_users_ix_email_u");
    }

    // Pins DATABASE-POSTGRES-NAMING-4.
    @Test
    @DisplayName(
            "An index whose table name contains _ix_ takes the fingerprint name, independently of the "
                    + "column guards, and no longer collides with the pair that would read the same")
    void indexOnTableContainingTheJoinTokenTakesTheFingerprintName() {
        String fingerprinted = indexName("a_ix_b", new IndexMeta(List.of("c"), false, ""));
        String readablePartner = indexName("a", new IndexMeta(List.of("b", "ix", "c"), false, ""));

        assertThat(fingerprinted).isEqualTo("a_ix_b_ix_" + hex("a_ix_b|c|false|"));
        assertThat(readablePartner).isEqualTo("a_ix_b_ix_c");
        assertThat(fingerprinted).isNotEqualTo(readablePartner);
    }

    // Pins DATABASE-POSTGRES-NAMING-5.
    @Test
    @DisplayName(
            "An index with a column name containing an underscore takes the fingerprint name, while "
                    + "the column split it could be confused with stays readable")
    void indexWithUnderscoreInAColumnNameTakesTheFingerprintName() {
        assertThat(indexName("app_users", new IndexMeta(List.of("user_name"), false, "")))
                .isEqualTo("app_users_ix_" + hex("app_users|user_name|false|"));
        assertThat(indexName("app_users", new IndexMeta(List.of("user", "name"), false, "")))
                .isEqualTo("app_users_ix_user_name");
    }

    // Pins DATABASE-POSTGRES-NAMING-6.
    @Test
    @DisplayName(
            "An index with a column named u takes the fingerprint name whether or not it is unique, "
                    + "and the unique single-column partner keeps the readable name")
    void indexWithAColumnNamedUTakesTheFingerprintNameWhetherOrNotUnique() {
        assertThat(indexName("t", new IndexMeta(List.of("a", "u"), false, "")))
                .isEqualTo("t_ix_" + hex("t|a,u|false|"));
        assertThat(indexName("t", new IndexMeta(List.of("a", "u"), true, "")))
                .isEqualTo("t_ix_" + hex("t|a,u|true|") + "_u");
        assertThat(indexName("t", new IndexMeta(List.of("u"), false, "")))
                .isEqualTo("t_ix_" + hex("t|u|false|"));
        assertThat(indexName("t", new IndexMeta(List.of("a"), true, ""))).isEqualTo("t_ix_a_u");
    }

    // Pins DATABASE-POSTGRES-NAMING-7.
    @Test
    @DisplayName(
            "A readable index name of exactly 63 UTF-8 bytes stays readable, and one byte more takes "
                    + "the fingerprint name; the length is counted in bytes, not characters")
    void indexNameLengthLimitIsSixtyThreeUtf8Bytes() {
        String exact = "a".repeat(58);
        String over = "a".repeat(59);
        String cyrillicTable = "т".repeat(25);

        assertThat(indexName("t", new IndexMeta(List.of(exact), false, "")))
                .isEqualTo("t_ix_" + exact);
        assertThat(indexName("t", new IndexMeta(List.of(over), false, "")))
                .isEqualTo("t_ix_" + hex("t|" + over + "|false|"));
        // 25 two-byte characters + "_ix_c" = 30 characters and 55 bytes: readable. 30 of them = 35
        // characters (under 63) but 65 bytes: over the byte limit, so not readable.
        assertThat(indexName(cyrillicTable, new IndexMeta(List.of("c"), false, "")))
                .isEqualTo(cyrillicTable + "_ix_c");
        String longCyrillicTable = "т".repeat(30);
        assertThat(indexName(longCyrillicTable, new IndexMeta(List.of("c"), false, "")))
                .isNotEqualTo(longCyrillicTable + "_ix_c");
    }

    // Pins DATABASE-POSTGRES-NAMING-10, DATABASE-POSTGRES-NAMING-11.
    @Test
    @DisplayName(
            "A fingerprint name keeps only as much of the table as fits 63 bytes, while the untruncated "
                    + "table still feeds the fingerprint, so two tables sharing the kept prefix get different names")
    void fingerprintNameTruncatesOnlyTheReadableTablePrefixAndFingerprintsTheFullTable() {
        String tableA = "t".repeat(200) + "a";
        String tableB = "t".repeat(200) + "b";
        IndexMeta plain = new IndexMeta(List.of("email"), false, "");
        IndexMeta unique = new IndexMeta(List.of("email"), true, "");

        String nameA = indexName(tableA, plain);
        String nameB = indexName(tableB, plain);

        // "_ix_" (4) + 8 hex (8) leaves a 51 byte table budget; with the "_u" suffix, 49.
        assertThat(nameA).isEqualTo("t".repeat(51) + "_ix_" + hex(tableA + "|email|false|"));
        assertThat(nameB).isEqualTo("t".repeat(51) + "_ix_" + hex(tableB + "|email|false|"));
        assertThat(nameA).isNotEqualTo(nameB);
        assertThat(indexName(tableA, unique))
                .isEqualTo("t".repeat(49) + "_ix_" + hex(tableA + "|email|true|") + "_u");
        assertThat(nameA.getBytes(StandardCharsets.UTF_8)).hasSizeLessThanOrEqualTo(63);
    }

    // ------------------------------------------------------------------------------------------------
    // Foreign-key naming
    // ------------------------------------------------------------------------------------------------

    // Pins DATABASE-POSTGRES-NAMING-2.
    @Test
    @DisplayName("A foreign-key constraint is named <table>_fk_<column>, snake_case names included")
    void readableForeignKeyNameJoinsTableAndColumn() {
        assertThat(foreignKeyName("app_orders", "owner_id")).isEqualTo("app_orders_fk_owner_id");
    }

    // Pins DATABASE-POSTGRES-NAMING-8, DATABASE-POSTGRES-NAMING-11.
    @Test
    @DisplayName(
            "A foreign key whose table or column contains _fk_ takes <table>_fk_<%08x of table|column>")
    void foreignKeyContainingTheJoinTokenTakesTheFingerprintName() {
        String columnWithToken = foreignKeyName("orders", "user_fk_id");
        String tableWithToken = foreignKeyName("orders_fk_user", "id");

        assertThat(columnWithToken).isEqualTo("orders_fk_" + hex("orders|user_fk_id"));
        assertThat(tableWithToken).isEqualTo("orders_fk_user_fk_" + hex("orders_fk_user|id"));
        assertThat(columnWithToken).isNotEqualTo(tableWithToken);
    }

    // Pins DATABASE-POSTGRES-NAMING-9.
    @Test
    @DisplayName(
            "A readable foreign-key name of exactly 63 UTF-8 bytes stays readable, one byte more takes "
                    + "the fingerprint name")
    void foreignKeyNameLengthLimitIsSixtyThreeUtf8Bytes() {
        String table = "t".repeat(50);
        String exactColumn = "c".repeat(9);
        String overColumn = "c".repeat(10);

        assertThat(foreignKeyName(table, exactColumn)).isEqualTo(table + "_fk_" + exactColumn);
        assertThat(foreignKeyName(table, overColumn))
                .isEqualTo(table + "_fk_" + hex(table + "|" + overColumn));
    }

    // Pins DATABASE-POSTGRES-NAMING-10.
    @Test
    @DisplayName(
            "A foreign-key fingerprint name keeps the table prefix that fits 63 bytes, and the "
                    + "untruncated table still feeds the fingerprint")
    void foreignKeyFingerprintNameTruncatesOnlyTheReadableTablePrefix() {
        String tableA = "t".repeat(200) + "a";
        String tableB = "t".repeat(200) + "b";

        String nameA = foreignKeyName(tableA, "owner_id");
        String nameB = foreignKeyName(tableB, "owner_id");

        assertThat(nameA).isEqualTo("t".repeat(51) + "_fk_" + hex(tableA + "|owner_id"));
        assertThat(nameA).isNotEqualTo(nameB);
    }

    // ------------------------------------------------------------------------------------------------

    private static @NotNull String hex(@NotNull String definition) {
        return String.format("%08x", definition.hashCode());
    }

    private static @NotNull String indexName(@NotNull String table, @NotNull IndexMeta index) {
        String sql = DIALECT.ddl(new SchemaOperation.CreateIndex(table, index)).getFirst();
        String afterKeyword = sql.substring(sql.indexOf("INDEX ") + "INDEX ".length());
        return afterKeyword.substring(0, afterKeyword.indexOf(" ON "));
    }

    private static @NotNull String foreignKeyName(@NotNull String table, @NotNull String column) {
        AttributeMeta reference =
                new AttributeMeta(column, ColumnType.LONG, -1, -1, -1, true, "users");
        String sql = DIALECT.ddl(new SchemaOperation.AddForeignKey(table, reference)).getFirst();
        String afterKeyword =
                sql.substring(sql.indexOf("ADD CONSTRAINT ") + "ADD CONSTRAINT ".length());
        return afterKeyword.substring(0, afterKeyword.indexOf(" FOREIGN KEY"));
    }
}
