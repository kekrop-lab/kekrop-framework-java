package org.kekrop.it.sample;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.KekropConstraintViolationException;
import org.kekrop.database.KekropOptimisticLockException;
import org.kekrop.database.KekropTableController;
import org.kekrop.database.core.KekropDatabase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * QA e2e oracle (execution pass): the real-database round-trip gap this Task's own
 * fix had no coverage for. {@link AttributeInheritanceIT} only inserts and reads — it never
 * calls {@code save} a second time on an already-persisted, donor-extending entity, so it never drove
 * the snapshot-copy path {@code buildKekropRefreshSnapshot} at all; {@code LifecycleHooksIT}
 * exercises {@code changedAttributes}/{@code @BeforeUpdate} thoroughly but on {@link AuditedItem}, an
 * entity with no donor chain. This suite drives {@link TrackedWidgetEntity} (three-level chain, {@code
 * VersionedDonor -> AuditDonor}) and {@link TrackedGadgetEntity} (two-level chain, {@code AuditDonor}
 * directly — the SAME top donor) through real INSERT/UPDATE cycles against PostgreSQL, using each
 * entity's own {@code @BeforeUpdate} hook as the observation point — exactly what a real consumer's own
 * hook would see, never a reflective peek at framework internals.
 */
@ExtendWith(SchemaResetExtension.class)
class SnapshotInheritanceLifecycleIT {

    @Test
    void changedAttributesReportsEmptyThenExactlyTheDonorAttributeAcrossRealUpdatesNeverMaskedByTheVersionColumn() {
        try (KekropDatabase ignored = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            TrackedWidgetEntity widget = new TrackedWidgetEntity("Cog");
            widget.setCreatedAt(Instant.now());
            widget.save(); // INSERT - no @BeforeUpdate fires.

            // A second save() with NOTHING changed since the insert-time snapshot.
            widget.save();
            assertThat(widget.lastOldRevisionCaptured()).isTrue();
            assertThat(widget.lastOldRevision()).isNull();
            assertThat(widget.lastChangedAttributes())
                    .as("nothing changed - the defect this Task fixes made this permanently impossible, "
                            + "and the framework-owned 'version' bookkeeping column must never leak in here")
                    .isEmpty();

            // Change ONLY the donor-contributed attribute.
            widget.setRevision(5);
            widget.save();
            assertThat(widget.lastOldRevision()).isNull();
            assertThat(widget.lastChangedAttributes()).containsExactly("revision");

            // A SECOND update in the same session must compare against the POST-first-update state (5),
            // never the original load (null).
            widget.setRevision(9);
            widget.save();
            assertThat(widget.lastOldRevision())
                    .as("the second update's 'old' must be the post-first-update state, not the original")
                    .isEqualTo(5);
            assertThat(widget.lastChangedAttributes()).containsExactly("revision");

            // No further change: back to the empty set.
            widget.save();
            assertThat(widget.lastOldRevision()).isEqualTo(9);
            assertThat(widget.lastChangedAttributes()).isEmpty();
        }
    }

    @Test
    void aPlainReadAlreadyRefreshesTheDonorInheritedSnapshotValue(@NotNull Connection rawConnection)
            throws SQLException {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            KekropTableController<TrackedWidgetEntity> table = db.table(TrackedWidgetEntity.class);

            TrackedWidgetEntity widget = new TrackedWidgetEntity("Sprocket");
            widget.setCreatedAt(Instant.now());
            widget.setRevision(1);
            widget.save();
            Long id = widget.id();

            // Snapshot refresh point 1/3: after a READ - a freshly loaded instance's OWN snapshot must
            // already carry the donor's revision, so an update on it with nothing else changed reports
            // the empty set.
            TrackedWidgetEntity reloaded = table.get(id).orElseThrow();
            reloaded.save();
            assertThat(reloaded.lastOldRevision()).isEqualTo(1);
            assertThat(reloaded.lastChangedAttributes())
                    .as("a plain read must already refresh the donor-inherited snapshot value")
                    .isEmpty();

            String physicalTable = SampleDatabaseConfigs.trackedWidgetEntityPhysicalTableName();
            assertThat(readInt(rawConnection, physicalTable, id, "revision")).isEqualTo(1);
        }
    }

    @Test
    void failedUpdateDoesNotRefreshTheSnapshotForTheInheritedAttribute(@NotNull Connection rawConnection)
            throws SQLException {
        try (KekropDatabase ignored = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            TrackedWidgetEntity widget = new TrackedWidgetEntity("Original");
            widget.setCreatedAt(Instant.now());
            widget.setRevision(1);
            widget.save();
            Long id = widget.id();

            // Break the entity's OWN notNull attribute AND change the donor-inherited one in the SAME
            // in-memory mutation, then attempt an update - it must fail before ever reaching SQL.
            widget.setName(null);
            widget.setRevision(99);
            assertThatThrownBy(widget::save).isInstanceOf(KekropConstraintViolationException.class);

            // Fix the broken field back to its ORIGINAL value, leaving 'revision' at the failed attempt's
            // own in-memory value (99) - exactly as a real caller's live instance would be, since nothing
            // was ever synced by the failed attempt.
            widget.setName("Original");
            widget.save();

            assertThat(widget.lastOldRevision())
                    .as("the failed attempt must NEVER have refreshed the snapshot - 'old' here must "
                            + "still be the value from BEFORE the failed attempt (1), not its own "
                            + "in-memory 99 the failed attempt never persisted")
                    .isEqualTo(1);
            assertThat(widget.lastChangedAttributes())
                    .as("only 'revision' actually changed relative to the last successfully-synced state "
                            + "- 'name' is back to its original value, so it must not appear here")
                    .containsExactly("revision");

            String physicalTable = SampleDatabaseConfigs.trackedWidgetEntityPhysicalTableName();
            assertThat(readInt(rawConnection, physicalTable, id, "revision"))
                    .as("the second, successful update actually persisted 99")
                    .isEqualTo(99);
        }
    }

    @Test
    void optimisticLockFailureLeavesTheDatabaseUntouchedByTheStaleWriter(@NotNull Connection rawConnection)
            throws SQLException {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            KekropTableController<TrackedWidgetEntity> table = db.table(TrackedWidgetEntity.class);

            TrackedWidgetEntity original = new TrackedWidgetEntity("Stale");
            original.setCreatedAt(Instant.now());
            original.setRevision(1);
            original.save();
            Long id = original.id();

            // Two independent, both-synchronised instances of the SAME row.
            TrackedWidgetEntity instanceA = table.get(id).orElseThrow();
            TrackedWidgetEntity instanceB = table.get(id).orElseThrow();

            instanceA.setRevision(2);
            instanceA.save(); // succeeds - version now 2, revision now 2.

            instanceB.setRevision(3); // instanceB is now stale: its own version predicate no longer matches.
            assertThatThrownBy(instanceB::save).isInstanceOf(KekropOptimisticLockException.class);

            String physicalTable = SampleDatabaseConfigs.trackedWidgetEntityPhysicalTableName();
            assertThat(readInt(rawConnection, physicalTable, id, "revision"))
                    .as("the stale writer's failed UPDATE must never have reached the database at all")
                    .isEqualTo(2);

            // A fresh reload sees the WINNER's value, never the stale writer's attempted one.
            assertThat(table.get(id).orElseThrow().getRevision()).isEqualTo(2);
        }
    }

    @Test
    void twoUnrelatedEntitiesSharingTheSameTopDonorMaintainIndependentSnapshotsAgainstARealDatabase() {
        try (KekropDatabase ignored = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            TrackedWidgetEntity widget = new TrackedWidgetEntity("Widget");
            widget.setCreatedAt(Instant.now());
            widget.save();

            TrackedGadgetEntity gadget = new TrackedGadgetEntity("Gadget");
            gadget.setCreatedAt(Instant.now());
            gadget.save();

            // Update ONLY the widget's donor-inherited createdAt (VersionedDonor -> AuditDonor).
            widget.setCreatedAt(Instant.now().plusSeconds(60));
            widget.save();
            assertThat(widget.lastChangedAttributes()).containsExactly("created_at");

            // The GADGET - a completely unrelated entity sharing the SAME top donor - must be untouched:
            // updating it now with nothing changed must report the empty set, never "created_at" leaking
            // in from the widget's own update above.
            gadget.save();
            assertThat(gadget.lastChangedAttributes())
                    .as("two unrelated entities sharing one donor must never share snapshot state")
                    .isEmpty();
        }
    }

    private static int readInt(@NotNull Connection connection, @NotNull String table, @NotNull Long id,
                                @NotNull String column) throws SQLException {
        PreparedStatement statement = connection.prepareStatement(
                "SELECT " + column + " FROM " + table + " WHERE id = ?");
        statement.setLong(1, id);
        try (ResultSet resultSet = statement.executeQuery()) {
            assertThat(resultSet.next()).isTrue();
            return resultSet.getInt(column);
        }
    }
}
