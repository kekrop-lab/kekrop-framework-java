package org.kekrop.database.postgres;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.GinOperatorClass;
import org.kekrop.database.IndexMethod;
import org.kekrop.database.core.metadata.IndexMeta;
import org.kekrop.database.core.schema.SchemaOperation;

/**
 * Pins the DDL {@link PostgresDialect} renders for a GIN index with the {@code TRGM_OPS} operator class, with
 * and without a {@code where} predicate, and the physical name such an index takes.
 */
@DisplayName("PostgresDialect: GIN index with TRGM_OPS")
class PostgresDialectTrgmIndexTest {

    private static final PostgresDialect DIALECT = new PostgresDialect();

    // Pins DATABASE-POSTGRES-DDL-23.
    @Test
    @DisplayName(
            "CreateIndex of a TRGM_OPS GIN index renders gin_trgm_ops after every column and never UNIQUE")
    void createTrgmIndexRendersTheOperatorClassOnEveryColumn() {
        IndexMeta single =
                new IndexMeta(
                        List.of("name"), false, "", IndexMethod.GIN, GinOperatorClass.TRGM_OPS);
        IndexMeta multi =
                new IndexMeta(
                        List.of("title", "body"),
                        false,
                        "",
                        IndexMethod.GIN,
                        GinOperatorClass.TRGM_OPS);

        List<String> renderedSingle =
                DIALECT.ddl(new SchemaOperation.CreateIndex("app_docs", single));
        List<String> renderedMulti =
                DIALECT.ddl(new SchemaOperation.CreateIndex("app_docs", multi));

        assertThat(renderedSingle).hasSize(1);
        assertThat(renderedSingle.getFirst())
                .matches(
                        "CREATE INDEX app_docs_ix_[0-9a-f]{8} ON app_docs USING gin \\(name gin_trgm_ops\\)");
        assertThat(renderedSingle.getFirst()).doesNotContain("UNIQUE");
        assertThat(renderedMulti).hasSize(1);
        assertThat(renderedMulti.getFirst())
                .matches(
                        "CREATE INDEX app_docs_ix_[0-9a-f]{8} ON app_docs "
                                + "USING gin \\(title gin_trgm_ops, body gin_trgm_ops\\)");
    }

    // Pins DATABASE-POSTGRES-DDL-23, DATABASE-POSTGRES-DDL-14.
    @Test
    @DisplayName(
            "CreateIndex of a partial TRGM_OPS GIN index renders WHERE after the USING gin part, plus "
                    + "the COMMENT ON INDEX statement carrying the authored predicate")
    void createTrgmIndexWithWherePredicateRendersWhereAndComment() {
        IndexMeta partial =
                new IndexMeta(
                        List.of("name"),
                        false,
                        "name IS NOT NULL",
                        IndexMethod.GIN,
                        GinOperatorClass.TRGM_OPS);

        List<String> rendered = DIALECT.ddl(new SchemaOperation.CreateIndex("app_docs", partial));

        assertThat(rendered).hasSize(2);
        assertThat(rendered.getFirst())
                .matches(
                        "CREATE INDEX app_docs_ix_[0-9a-f]{8} ON app_docs "
                                + "USING gin \\(name gin_trgm_ops\\) WHERE name IS NOT NULL");
        String name =
                rendered.getFirst()
                        .substring("CREATE INDEX ".length(), rendered.getFirst().indexOf(" ON "));
        assertThat(rendered.get(1))
                .isEqualTo("COMMENT ON INDEX " + name + " IS 'name IS NOT NULL'");
    }

    // Pins DATABASE-POSTGRES-NAMING-13.
    @Test
    @DisplayName(
            "A TRGM_OPS GIN index takes <table>_ix_<8 hex>, a different name from its JSONB_OPS twin over "
                    + "the same column, and the same name across equal instances")
    void trgmIndexFingerprintCoversTheOperatorClass() {
        IndexMeta trgm =
                new IndexMeta(
                        List.of("name"), false, "", IndexMethod.GIN, GinOperatorClass.TRGM_OPS);
        IndexMeta trgmAgain =
                new IndexMeta(
                        List.of("name"), false, "", IndexMethod.GIN, GinOperatorClass.TRGM_OPS);
        IndexMeta jsonbOps =
                new IndexMeta(
                        List.of("name"), false, "", IndexMethod.GIN, GinOperatorClass.JSONB_OPS);

        String trgmName = indexName("app_docs", trgm);

        assertThat(trgmName).matches("app_docs_ix_[0-9a-f]{8}");
        assertThat(trgmName).isEqualTo(indexName("app_docs", trgmAgain));
        assertThat(trgmName).isNotEqualTo(indexName("app_docs", jsonbOps));
    }

    private static String indexName(String table, IndexMeta index) {
        String sql = DIALECT.ddl(new SchemaOperation.CreateIndex(table, index)).getFirst();
        return sql.substring("CREATE INDEX ".length(), sql.indexOf(" ON "));
    }
}
