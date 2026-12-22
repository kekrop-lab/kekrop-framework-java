package org.kekrop.it.sample;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropRowNotFoundException;
import org.kekrop.database.KekropTableController;
import org.kekrop.database.core.KekropDatabase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * (Bucket-A oracle): {@code deleteIfExists} and the sharpened {@code delete}
 * not-found signal against a real PostgreSQL, on {@link AuditedItem} — a handler-processed {@code @Table}
 * entity that already declares a {@code @BeforeDelete} hook, which point 5 below needs. This
 * cannot live in {@code kekrop-database-core}'s unit suites: the generated {@code public boolean
 * deleteIfExists} override ({@code TableHandler#buildDeleteIfExistsOverride}) only exists on a
 * handler-woven entity, which only this e2e rig produces (the same reasoning as {@link
 * EntityPersistedStateIT}).
 *
 * <p>Every exception assertion below checks the exception's <b>type</b> ({@code
 * KekropRowNotFoundException} vs. a plain {@code KekropDatabaseException}) and its typed {@code
 * entityClass}/{@code id} accessors, never the message text — message text ceasing to be
 * load-bearing is the entire point of.
 */
@ExtendWith(SchemaResetExtension.class)
class DeleteIfExistsIT {

    /**
     * Scope point 1: {@code deleteIfExists()} returns {@code true} for a row that exists, and the row is
     * actually gone afterwards.
     */
    @Test
    void deleteIfExistsReturnsTrueForAnExistingRowAndTheRowIsActuallyGone() {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            KekropTableController<AuditedItem> table = db.table(AuditedItem.class);
            AuditedItem item = new AuditedItem("first");
            item.save();
            Long id = item.id();

            boolean existed = item.deleteIfExists();

            assertThat(existed).isTrue();
            assertThat(table.get(id)).isEmpty();
        }
    }

    /**
     * Scope point 2 — the finding that matters most: the filing consumer's own lost-race scenario,
     * reproduced end to end. {@code deleteIfExists()} on a row already deleted by someone else returns
     * {@code false} and throws NOTHING at all.
     */
    @Test
    void deleteIfExistsReturnsFalseWithoutThrowingWhenTheRowWasAlreadyDeleted() {
        try (KekropDatabase ignored = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            AuditedItem item = new AuditedItem("lost the race");
            item.save();
            // Simulates a concurrent winner: the row is genuinely gone before this instance's own
            // deleteIfExists() call runs.
            item.delete();

            boolean existedOnSecondAttempt = item.deleteIfExists();

            assertThat(existedOnSecondAttempt).isFalse();
        }
    }

    /**
     * Scope point 3: plain {@code delete()} on an already-deleted row throws {@link
     * KekropRowNotFoundException} specifically — not a bare {@link KekropDatabaseException} — and the
     * caught exception's {@code entityClass()}/{@code id()} carry the right values.
     */
    @Test
    void deleteOnAnAlreadyDeletedRowThrowsKekropRowNotFoundExceptionWithTheRightEntityClassAndId() {
        try (KekropDatabase ignored = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            AuditedItem item = new AuditedItem("to be deleted twice");
            item.save();
            Long id = item.id();
            item.delete();

            assertThatThrownBy(item::delete)
                    .isInstanceOfSatisfying(KekropRowNotFoundException.class, exception -> {
                        assertThat(exception.entityClass()).isEqualTo(AuditedItem.class);
                        assertThat(exception.id()).isEqualTo(id);
                    });
        }
    }

    /**
     * Scope point 4: both {@code delete} and {@code deleteIfExists} throw on a never-persisted entity
     * ({@code id == null}) —. Neither call returns {@code false}: "never saved" is a
     * programming error at the call site, distinct from "the row is gone", so the never-persisted case
     * throws a plain {@link KekropDatabaseException}, never {@link KekropRowNotFoundException}.
     */
    @Test
    void bothDeleteAndDeleteIfExistsThrowOnANeverPersistedEntity() {
        try (KekropDatabase ignored = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            AuditedItem neverSaved1 = new AuditedItem("never saved 1");
            AuditedItem neverSaved2 = new AuditedItem("never saved 2");

            assertThatThrownBy(neverSaved1::delete)
                    .isInstanceOf(KekropDatabaseException.class)
                    .isNotInstanceOf(KekropRowNotFoundException.class);
            assertThatThrownBy(neverSaved2::deleteIfExists)
                    .isInstanceOf(KekropDatabaseException.class)
                    .isNotInstanceOf(KekropRowNotFoundException.class);
        }
    }

    /**
     * Scope point 5 (the one easiest to under-test): the {@code @BeforeDelete} hook fires on the {@code
     * deleteIfExists()} path exactly as it does on {@code delete()}.
     */
    @Test
    void beforeDeleteHookFiresOnTheDeleteIfExistsPathTooExactlyAsOnDelete() {
        try (KekropDatabase ignored = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            AuditedItem item = new AuditedItem("hook must fire on this path too");
            item.save();

            assertThat(item.deleteHookRan()).isFalse();
            boolean existed = item.deleteIfExists();

            assertThat(existed).isTrue();
            assertThat(item.deleteHookRan()).isTrue();
        }
    }
}
