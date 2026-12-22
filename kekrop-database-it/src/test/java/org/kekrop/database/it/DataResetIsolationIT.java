package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.testkit.KekropDatabaseExtension;

/**
 * Per-test isolation as consumers rely on it: every test starts with empty tables and the identity of
 * every table starting again from its first value.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class DataResetIsolationIT {

    private static final String PREFIX = "drisol_";

    @RegisterExtension
    static final KekropDatabaseExtension DATABASE =
            DataResetItSupport.fixture("kekrop-it-datareset-isolation", PREFIX);

    private static long firstIdOfTestOne;

    // Pins DATABASE-TESTKIT-FIXTURE-2
    @Test
    @Order(1)
    void firstTestInsertsRowsAndSeesTheFirstGeneratedId(KekropDatabase database) {
        firstIdOfTestOne = DataResetItSupport.insertAndReadId(database, PREFIX, "a");
        DataResetItSupport.insertAndReadId(database, PREFIX, "b");

        assertThat(DataResetItSupport.count(database, PREFIX)).isEqualTo(2);
    }

    // Pins DATABASE-TESTKIT-DATARESET-1
    // Pins DATABASE-TESTKIT-FIXTURE-15
    @Test
    @Order(2)
    void rowsOfTheEarlierTestAreAbsentAndTheIdentityStartsAgain(KekropDatabase database) {
        assertThat(firstIdOfTestOne).as("test 1 must have run").isPositive();

        assertThat(DataResetItSupport.count(database, PREFIX))
                .as("rows of test 1 are gone")
                .isZero();
        long firstId = DataResetItSupport.insertAndReadId(database, PREFIX, "c");

        assertThat(firstId)
                .as("the first generated id is the same in every test")
                .isEqualTo(firstIdOfTestOne);
    }

    // Pins DATABASE-TESTKIT-DATARESET-1
    // Pins DATABASE-TESTKIT-FIXTURE-15
    @Test
    @Order(3)
    void theThirdTestAgainStartsEmptyWithTheSameFirstId(KekropDatabase database) {
        assertThat(firstIdOfTestOne).as("test 1 must have run").isPositive();

        assertThat(DataResetItSupport.count(database, PREFIX))
                .as("rows of tests 1 and 2 are gone")
                .isZero();
        long firstId = DataResetItSupport.insertAndReadId(database, PREFIX, "d");

        assertThat(firstId).isEqualTo(firstIdOfTestOne);
    }
}
