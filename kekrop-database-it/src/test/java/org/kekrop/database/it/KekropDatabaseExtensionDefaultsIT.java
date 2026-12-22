package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.testkit.KekropDatabaseExtension;

/**
 * The published testkit fixture with <b>nothing but the variable names configured</b>: no database name,
 * no table-name prefix, no mode and no image. What the opened {@link KekropDatabase} carries then is the
 * builder's own defaults, observable only on a live database because the values land in the
 * {@code KekropDatabaseConfig} the fixture builds for each test.
 *
 * <p>Pins DATABASE-TESTKIT-BUILDER-5.
 */
class KekropDatabaseExtensionDefaultsIT {

    @RegisterExtension
    static final KekropDatabaseExtension DATABASE =
            KekropDatabaseExtension.builder()
                    .jdbcUrlVariable(ItDatabaseSettings.ENV_JDBC_URL)
                    .userVariable(ItDatabaseSettings.ENV_USER)
                    .passwordVariable(ItDatabaseSettings.ENV_PASSWORD)
                    .build();

    // Pins DATABASE-TESTKIT-BUILDER-5
    @Test
    void
            theOpenedDatabaseCarriesTheFrameworksOwnNameAndTablePrefixWhenTheBuilderWasNotAskedForOthers(
                    KekropDatabase database) {
        KekropDatabaseConfig config = database.config();

        assertThat(config.name()).isEqualTo(KekropDatabaseConfig.DEFAULT_NAME);
        assertThat(config.tableNamePrefix())
                .isEqualTo(KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX);
    }
}
