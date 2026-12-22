package org.kekrop.it.sample;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.KekropTableController;
import org.kekrop.database.core.KekropDatabase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * assertion 5: the transaction primitive ({@code DATABASE-CORE-TRANSACTION-1}) -
 * the default auto-commit-per-operation behavior AND the explicit {@code db.transaction(work)} grouping
 * (commit on normal return, rollback on any exception, plus the value-returning overload).
 */
@ExtendWith(SchemaResetExtension.class)
class TransactionPrimitiveIT {

    @Test
    void defaultModeCommitsEachOperationImmediatelyWithNoExplicitTransaction(@NotNull Connection rawConnection)
            throws SQLException {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            Product product = new Product("Widget", new BigDecimal("19.99"), 3, true);

            // No db.transaction(...) anywhere here: one generated save() is one atomic, immediately
            // committed action (default). Proven via an INDEPENDENT physical connection/session
            // (the extension's own raw JDBC connection, never a KekropDatabase-borrowed one) - if the
            // write were left uncommitted on some hidden bound connection, this second session could
            // never observe it under PostgreSQL's read-committed isolation.
            product.save();

            assertThat(countRowsVia(rawConnection)).isEqualTo(1L);
        }
    }

    @Test
    void explicitTransactionCommitsGroupedWorkOnNormalReturnAndReturnsAValue(@NotNull Connection ignoredRawConnection) {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            KekropTableController<Product> table = db.table(Product.class);

            Long id = db.transaction(() -> {
                Product product = new Product("Widget", new BigDecimal("19.99"), 3, true);
                product.save();
                Product other = new Product("Gadget", new BigDecimal("29.99"), 1, false);
                other.save();
                return product.id();
            });

            // Value-returning overload: the id produced inside the callback is handed back by
            // transaction(Supplier<T>) itself.
            assertThat(id).isNotNull();
            // Both saves grouped inside the one transaction were committed together on normal return.
            assertThat(table.count()).isEqualTo(2L);
            assertThat(table.get(id)).isPresent();
        }
    }

    @Test
    void explicitTransactionRollsBackEveryGroupedWriteOnException(@NotNull Connection ignoredRawConnection) {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            KekropTableController<Product> table = db.table(Product.class);
            RuntimeException failure = new IllegalStateException("deliberate mid-transaction failure");

            // Cast to Runnable explicitly: a no-return, always-throwing block lambda is BOTH
            // value-compatible and void-compatible (JLS 15.27.2), which is genuinely ambiguous between
            // the Supplier<T> and Runnable overloads without a target-type hint.
            assertThatThrownBy(() -> db.transaction((Runnable) () -> {
                Product product = new Product("Widget", new BigDecimal("19.99"), 3, true);
                product.save();
                throw failure;
            })).isSameAs(failure);

            // Rethrown unchanged AND rolled back: the save() inside the failed callback never persisted.
            assertThat(table.count()).isZero();
        }
    }

    @Test
    void theRunnableOverloadGroupsVoidWorkTheSameWay(@NotNull Connection ignoredRawConnection) {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            KekropTableController<Product> table = db.table(Product.class);

            db.transaction(() -> {
                Product product = new Product("Widget", new BigDecimal("19.99"), 3, true);
                product.save();
            });

            assertThat(table.count()).isEqualTo(1L);
        }
    }

    private static long countRowsVia(@NotNull Connection connection) throws SQLException {
        String sql = "SELECT count(*) FROM " + SampleDatabaseConfigs.productPhysicalTableName();
        try (PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet resultSet = statement.executeQuery()) {
            resultSet.next();
            return resultSet.getLong(1);
        }
    }
}
