package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;
import java.util.List;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.testkit.KekropDatabaseExtension;

/**
 * A test that changes the schema must never leave the next one a stale schema: each case is a pair of
 * tests, one that changes the schema one way and one that sees the full current schema and none of
 * the change.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class DataResetSchemaChangeIT {

    private static final String PREFIX = "drchg_";
    private static final String TABLE = PREFIX + DataResetItSupport.ENTITY;

    @RegisterExtension
    static final KekropDatabaseExtension DATABASE =
            DataResetItSupport.fixture("kekrop-it-datareset-schemachange", PREFIX);

    private static void assertFullCurrentSchema() throws SQLException {
        assertThat(DataResetItSupport.columns(DATABASE, TABLE))
                .as("the entity table has every column of the model, id included")
                .containsExactly("id", "code", DataResetItSupport.DROPPABLE_COLUMN);
    }

    // Pins DATABASE-TESTKIT-FINGERPRINT-1
    // Pins DATABASE-TESTKIT-FIXTURE-15
    @Test
    @Order(1)
    void aTestDropsAColumn(KekropDatabase database) {
        database.execute(
                "ALTER TABLE " + TABLE + " DROP COLUMN " + DataResetItSupport.DROPPABLE_COLUMN);
    }

    // Pins DATABASE-TESTKIT-FINGERPRINT-1
    // Pins DATABASE-TESTKIT-FIXTURE-15
    @Test
    @Order(2)
    void afterADroppedColumnTheNextTestSeesTheColumnAgain() throws SQLException {
        assertFullCurrentSchema();
    }

    // Pins DATABASE-TESTKIT-FINGERPRINT-1
    // Pins DATABASE-TESTKIT-FIXTURE-15
    @Test
    @Order(3)
    void aTestRenamesTheEntityTable(KekropDatabase database) {
        database.execute("ALTER TABLE " + TABLE + " RENAME TO " + PREFIX + "renamed");
    }

    // Pins DATABASE-TESTKIT-FINGERPRINT-1
    // Pins DATABASE-TESTKIT-FIXTURE-15
    @Test
    @Order(4)
    void afterARenamedTableTheNextTestSeesTheOriginalNameAndNotTheNewOne() throws SQLException {
        assertFullCurrentSchema();
        assertThat(DataResetItSupport.tables(DATABASE)).doesNotContain(PREFIX + "renamed");
    }

    // Pins DATABASE-TESTKIT-FINGERPRINT-1
    // Pins DATABASE-TESTKIT-FIXTURE-15
    @Test
    @Order(5)
    void aTestCreatesAnExtraTableWithoutThePrefix(KekropDatabase database) {
        database.execute("CREATE TABLE data_reset_unprefixed_extra (id int)");
    }

    // Pins DATABASE-TESTKIT-FINGERPRINT-1
    // Pins DATABASE-TESTKIT-FIXTURE-15
    @Test
    @Order(6)
    void afterAnExtraUnprefixedTableTheNextTestSeesNoSuchTable() throws SQLException {
        assertFullCurrentSchema();
        assertThat(DataResetItSupport.tables(DATABASE))
                .doesNotContain("data_reset_unprefixed_extra");
    }

    // Pins DATABASE-TESTKIT-FINGERPRINT-1
    // Pins DATABASE-TESTKIT-FIXTURE-15
    @Test
    @Order(7)
    void aTestCreatesAFunction(KekropDatabase database) {
        database.execute(
                "CREATE FUNCTION data_reset_extra_function() RETURNS int LANGUAGE sql AS 'SELECT 1'");
    }

    // Pins DATABASE-TESTKIT-FINGERPRINT-1
    // Pins DATABASE-TESTKIT-FIXTURE-15
    @Test
    @Order(8)
    void afterACreatedFunctionTheNextTestSeesNoSuchFunction() throws SQLException {
        assertFullCurrentSchema();
        assertThat(DataResetItSupport.functions(DATABASE)).isEqualTo(List.of());
    }
}
