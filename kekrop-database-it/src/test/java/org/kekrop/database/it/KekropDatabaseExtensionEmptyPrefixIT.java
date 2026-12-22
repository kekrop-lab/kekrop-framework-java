package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.testkit.KekropDatabaseExtension;

/**
 * The published testkit fixture with an <b>explicitly empty</b> table-name prefix: the empty string must
 * reach the opened database's configuration as it was written, because that explicit empty value is the
 * framework's own way to say "no ownership marker, no orphan-table dropping". The builder must neither
 * reject it nor replace it with the default prefix.
 *
 * <p>Pins DATABASE-TESTKIT-BUILDER-5.
 */
class KekropDatabaseExtensionEmptyPrefixIT {

    @RegisterExtension
    static final KekropDatabaseExtension DATABASE =
            KekropDatabaseExtension.builder()
                    .jdbcUrlVariable(ItDatabaseSettings.ENV_JDBC_URL)
                    .userVariable(ItDatabaseSettings.ENV_USER)
                    .passwordVariable(ItDatabaseSettings.ENV_PASSWORD)
                    .databaseName("kekrop-it-testkit-no-prefix")
                    .tableNamePrefix("")
                    .build();

    // Pins DATABASE-TESTKIT-BUILDER-5
    @Test
    void anExplicitlyEmptyTableNamePrefixReachesTheOpenedDatabaseAsWritten(
            KekropDatabase database) {
        assertThat(database.config().tableNamePrefix()).isEmpty();
        assertThat(database.config().name()).isEqualTo("kekrop-it-testkit-no-prefix");
    }
}
