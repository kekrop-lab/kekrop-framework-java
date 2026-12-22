package org.kekrop.it.sample;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.core.KekropDatabase;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * assertion 2: schema reconciliation
 * ({@code DATABASE-CORE-RECONCILE-4}) CREATES the {@code Product} table in a genuinely
 * empty schema. {@link SchemaResetExtension} resets the
 * database to an empty {@code public} schema before this test runs; the table's absence is confirmed via
 * an independent raw JDBC connection (never {@code KekropDatabase} itself) BEFORE {@code open(...)} is
 * ever called, then its presence is confirmed the same way immediately.
 */
@ExtendWith(SchemaResetExtension.class)
class SchemaReconciliationIT {

    @Test
    void openingTheDatabaseCreatesTheEntityTableInAnEmptySchema(@NotNull Connection rawConnection)
            throws SQLException {
        String physicalTableName = SampleDatabaseConfigs.productPhysicalTableName();

        // Given: the schema was just reset to empty by the extension - the table genuinely does not exist.
        assertThat(tableExists(rawConnection, physicalTableName)).isFalse();

        // When: opening the database runs schema reconciliation against this empty schema.
        try (KekropDatabase ignored = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {

            // Then: the table now exists, created from nothing - never merely "already there".
            assertThat(tableExists(rawConnection, physicalTableName)).isTrue();
        }
    }

    private static boolean tableExists(@NotNull Connection connection, @NotNull String tableName) throws SQLException {
        String sql = "SELECT EXISTS (SELECT 1 FROM information_schema.tables "
                + "WHERE table_schema = 'public' AND table_name = ?)";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, tableName);
            try (ResultSet resultSet = statement.executeQuery()) {
                resultSet.next();
                return resultSet.getBoolean(1);
            }
        }
    }
}
