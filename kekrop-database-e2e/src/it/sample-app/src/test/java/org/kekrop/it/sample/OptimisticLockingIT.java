package org.kekrop.it.sample;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.KekropOptimisticLockException;
import org.kekrop.database.KekropTableController;
import org.kekrop.database.core.KekropDatabase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The end-to-end oracle for the implicit optimistic-locking version check
 * against a real PostgreSQL — {@link Product}, an ordinary {@code @Table} entity that
 * carries the hidden, framework-owned {@code version} column on every row, driven through the real
 * handler-generated glue and {@code CrudExecutor}'s write path.
 *
 * <p>Covers what a fake-JDBC unit test cannot honestly stand in for: the actual {@code UPDATE ... AND
 * version = ?} / {@code AND version IS NULL} conflict check racing against a genuinely concurrent
 * writer on a real connection — the in-memory version advance across two back-to-back {@code save}
 * calls, a real conflicting write detected on the next {@code save}, and the {@code NULL}-version
 * predicate for a row that predates the column, both updated and conflict-detected.
 *
 * <p><b>scenario map (standing oracle for , as scoped by the Task description):</b>
 * <ol>
 *     <li>Lost update, in full (two independently loaded copies, first wins, second raises, first
 *     writer's values survive in the row) — {@link
 *     #aConcurrentWriteThatAdvancedTheVersionIsDetectedOnTheNextSave}, already present.</li>
 *     <li>Re-read and retry after a conflict succeeds — {@link
 *     #reReadingAfterAConflictAndRetryingTheSaveSucceeds}, added.</li>
 *     <li>Version set on insert and advancing on every successful update, asserted against the database
 *     after every single step — {@link #versionIsSetOnInsertAndAdvancesOnEverySuccessfulUpdate(Connection)},
 *     added by (narrower than the pre-existing {@link
 *     #twoConsecutiveSavesOnTheSameInstanceWithNoReReadBothSucceed(Connection)}, which only asserts the
 *     final value after two updates).</li>
 *     <li>The {@code NULL}-version pre-upgrade row, updatable and still conflict-detected — {@link
 *     #aNullVersionRowIsStillUpdatableAndStillConflictDetectedAgainstAConcurrentWriter(Connection)},
 *     already present.</li>
 *     <li>{@code DELETE} unaffected by the version — covered inside {@link
 *     #twoConsecutiveSavesOnTheSameInstanceWithNoReReadBothSucceed(Connection)}, on a row already
 *     through two version bumps, already present.</li>
 * </ol>
 * The falsification requirement in the Task's Definition of Done (scenario 1 must fail if the version
 * predicate is removed from the update statement) was verified manually against {@code CrudExecutor}
 * and is not itself a committed test — see the Task's closing report.
 */
@ExtendWith(SchemaResetExtension.class)
class OptimisticLockingIT {

    /**
     * The in-memory version advance is the claim most worth attacking: two consecutive {@code save()}
     * calls on the SAME entity instance, in one session, with no re-read between them. If the advance
     * were wrong (e.g. a no-op {@code writeVersion}), the second {@code save()} would throw a spurious
     * {@link KekropOptimisticLockException}. Also confirms {@code DELETE} stays unaffected by the
     * version column even after two version bumps.
     */
    @Test
    void twoConsecutiveSavesOnTheSameInstanceWithNoReReadBothSucceed(@NotNull Connection rawConnection)
            throws SQLException {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            Product product = new Product("Widget", new BigDecimal("19.99"), 3, true);
            product.save();
            Long id = product.id();

            product.setQuantity(5);
            assertThatCode(product::save).doesNotThrowAnyException();
            product.setQuantity(7);
            assertThatCode(product::save).doesNotThrowAnyException();

            assertThat(readVersion(rawConnection, id)).isEqualTo(3L);

            KekropTableController<Product> table = db.table(Product.class);
            assertThat(table.get(id).orElseThrow().getQuantity()).isEqualTo(7);

            // DELETE deliberately does not check the version — proven here on a row that has already
            // been through two version bumps, not merely on a freshly-inserted one.
            product.delete();
            assertThat(table.get(id)).isEmpty();
        }
    }

    /**
     * A genuine conflict: two independent in-memory handles to the same row (standing in for two
     * concurrent sessions). The first save() wins and advances the version; the second, still holding
     * the stale version, must be rejected with {@link KekropOptimisticLockException} carrying the right
     * entity class and id, and its write must never land.
     */
    @Test
    void aConcurrentWriteThatAdvancedTheVersionIsDetectedOnTheNextSave() {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            KekropTableController<Product> table = db.table(Product.class);
            Product product = new Product("Widget", new BigDecimal("19.99"), 3, true);
            product.save();
            Long id = product.id();

            Product staleHandle = table.get(id).orElseThrow();
            Product winner = table.get(id).orElseThrow();

            winner.setQuantity(10);
            winner.save(); // the "concurrent" write: version advances 1 -> 2 in the database.

            staleHandle.setQuantity(99);
            assertThatThrownBy(staleHandle::save)
                    .isInstanceOfSatisfying(KekropOptimisticLockException.class, exception -> {
                        assertThat(exception.entityClass()).isEqualTo(Product.class);
                        assertThat(exception.id()).isEqualTo(id);
                    });

            // The losing write never landed.
            assertThat(table.get(id).orElseThrow().getQuantity()).isEqualTo(10);
        }
    }

    /**
     * A row that predates (physical {@code version} column forced back to {@code NULL}) must
     * still be updatable through the {@code AND version IS NULL} predicate, AND still be
     * conflict-detected against a concurrent writer that already stamped it: a second, independent
     * handle that read the row while it was still {@code NULL} must be rejected once another writer has
     * moved it to version 1.
     */
    @Test
    void aNullVersionRowIsStillUpdatableAndStillConflictDetectedAgainstAConcurrentWriter(
            @NotNull Connection rawConnection) throws SQLException {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            KekropTableController<Product> table = db.table(Product.class);
            Product product = new Product("Widget", new BigDecimal("19.99"), 3, true);
            product.save();
            Long id = product.id();

            // Simulate an earlier row: force the physical version column back to NULL.
            setVersionToNull(rawConnection, id);

            Product staleHandle = table.get(id).orElseThrow();
            Product other = table.get(id).orElseThrow();

            // The NULL-version predicate must still let a legitimate update through and stamp version =
            // 1 as the first versioned write.
            other.setQuantity(11);
            assertThatCode(other::save).doesNotThrowAnyException();
            assertThat(readVersion(rawConnection, id)).isEqualTo(1L);

            // staleHandle still carries the NULL version it read before the write above: the row it
            // thinks is still NULL has already been stamped, so this must now be conflict-detected.
            staleHandle.setQuantity(22);
            assertThatThrownBy(staleHandle::save)
                    .isInstanceOfSatisfying(KekropOptimisticLockException.class, exception -> {
                        assertThat(exception.entityClass()).isEqualTo(Product.class);
                        assertThat(exception.id()).isEqualTo(id);
                    });

            assertThat(table.get(id).orElseThrow().getQuantity()).isEqualTo(11);
        }
    }

    /**
     * Scenario 2: the behaviour {@link KekropOptimisticLockException} exists to make possible —
     * a writer that loses a race does not have to give up. It re-reads the row (getting the winner's
     * already-advanced version), reapplies its intended change on top of the fresh state, and retries
     * {@code save}, which must now succeed.
     */
    @Test
    void reReadingAfterAConflictAndRetryingTheSaveSucceeds(@NotNull Connection rawConnection) throws SQLException {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            KekropTableController<Product> table = db.table(Product.class);
            Product product = new Product("Widget", new BigDecimal("19.99"), 3, true);
            product.save();
            Long id = product.id();

            Product staleHandle = table.get(id).orElseThrow();
            Product winner = table.get(id).orElseThrow();

            winner.setQuantity(10);
            winner.save(); // version 1 -> 2, the "concurrent" write.

            staleHandle.setQuantity(99);
            assertThatThrownBy(staleHandle::save).isInstanceOf(KekropOptimisticLockException.class);

            // The retry: re-read the current row (now at version 2, quantity 10), reapply the intended
            // change, and save again.
            Product retried = table.get(id).orElseThrow();
            assertThat(retried.getQuantity()).isEqualTo(10);
            retried.setQuantity(99);
            assertThatCode(retried::save).doesNotThrowAnyException();

            assertThat(table.get(id).orElseThrow().getQuantity()).isEqualTo(99);
            assertThat(readVersion(rawConnection, id)).isEqualTo(3L);
        }
    }

    /**
     * Scenario 3, asserted at every single step against the database rather than only after the
     * fact: {@code version} is set on {@code INSERT} and advances by exactly one on every successful
     * {@code UPDATE}. Narrower than {@link
     * #twoConsecutiveSavesOnTheSameInstanceWithNoReReadBothSucceed(Connection)}, which only checks the
     * value after two updates have already happened — this test checks the insert-time value on its own,
     * before any update has run.
     */
    @Test
    void versionIsSetOnInsertAndAdvancesOnEverySuccessfulUpdate(@NotNull Connection rawConnection)
            throws SQLException {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            Product product = new Product("Widget", new BigDecimal("19.99"), 3, true);
            product.save();
            Long id = product.id();

            assertThat(readVersion(rawConnection, id)).as("version is set on insert").isEqualTo(1L);

            product.setQuantity(5);
            product.save();
            assertThat(readVersion(rawConnection, id))
                    .as("version advances on the first successful update")
                    .isEqualTo(2L);

            product.setQuantity(7);
            product.save();
            assertThat(readVersion(rawConnection, id))
                    .as("version advances on the second successful update")
                    .isEqualTo(3L);
        }
    }

    private static @Nullable Long readVersion(@NotNull Connection connection, @NotNull Long id) throws SQLException {
        String sql = "SELECT version FROM " + SampleDatabaseConfigs.productPhysicalTableName() + " WHERE id = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, id);
            try (ResultSet resultSet = statement.executeQuery()) {
                assertThat(resultSet.next()).isTrue();
                long value = resultSet.getLong("version");
                return resultSet.wasNull() ? null : value;
            }
        }
    }

    private static void setVersionToNull(@NotNull Connection connection, @NotNull Long id) throws SQLException {
        String sql = "UPDATE " + SampleDatabaseConfigs.productPhysicalTableName() + " SET version = NULL WHERE id = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, id);
            statement.executeUpdate();
        }
    }
}
