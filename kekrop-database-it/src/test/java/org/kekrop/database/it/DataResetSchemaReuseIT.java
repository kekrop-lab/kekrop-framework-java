package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.kekrop.database.testkit.KekropDatabaseExtension;

/**
 * The schema is built once and survives the per-test reset: an entity table keeps its {@code pg_class}
 * oid across tests (a table that is dropped and created again gets a new one).
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class DataResetSchemaReuseIT {

    private static final String PREFIX = "drreuse_";
    private static final String TABLE = PREFIX + DataResetItSupport.ENTITY;

    @RegisterExtension
    static final KekropDatabaseExtension DATABASE =
            DataResetItSupport.fixture("kekrop-it-datareset-reuse", PREFIX);

    private static long firstOid;

    // Pins DATABASE-TESTKIT-FIXTURE-14
    // Pins DATABASE-TESTKIT-FIXTURE-15
    // Pins DATABASE-TESTKIT-FIXTURE-2
    @Test
    @Order(1)
    void firstTestOfAKeyBuildsTheSchemaAndOpensIt() throws SQLException {
        firstOid = DataResetItSupport.oid(DATABASE, TABLE);

        assertThat(firstOid).as("the entity table exists after the first open").isPositive();
    }

    // Pins DATABASE-TESTKIT-FIXTURE-15
    // Pins DATABASE-TESTKIT-DATARESET-1
    @Test
    @Order(2)
    void secondTestFindsTheSameEntityTableNotATableCreatedAgain() throws SQLException {
        assertThat(firstOid).as("test 1 must have recorded the oid").isPositive();

        long oid = DataResetItSupport.oid(DATABASE, TABLE);

        assertThat(oid)
                .as("the schema is reused: a data reset changes no object")
                .isEqualTo(firstOid);
    }

    // Pins DATABASE-TESTKIT-FIXTURE-15
    // Pins DATABASE-TESTKIT-DATARESET-1
    @Test
    @Order(3)
    void thirdTestStillFindsTheSameEntityTable() throws SQLException {
        assertThat(firstOid).as("test 1 must have recorded the oid").isPositive();

        long oid = DataResetItSupport.oid(DATABASE, TABLE);

        assertThat(oid).as("the schema is reused across every following test").isEqualTo(firstOid);
    }
}
