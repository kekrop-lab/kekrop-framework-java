package org.kekrop.it.sample;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.KekropCondition;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropTableController;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.core.metadata.EntityRegistry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@code where(...).delete()} on a handler-generated entity against a real PostgreSQL. {@link SkuEntity}
 * declares no hook, so its generated access answers {@code false} for {@code declaresBeforeDelete()} and the
 * delete takes the single {@code DELETE} statement; the hooked, batched and rollback cases live in
 * {@code kekrop-database-it}.
 */
@ExtendWith(SchemaResetExtension.class)
class DeleteByConditionIT {

    // Pins DATABASE-HANDLER-HOOK-11, DATABASE-CORE-ACCESS-6, DATABASE-CORE-DELETE-1, DATABASE-QUERY-20.
    @Test
    void aHookFreeGeneratedEntityDeletesEveryMatchingRowInOneStatement() {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            assertThat(EntityRegistry.accessOf(SkuEntity.class).declaresBeforeDelete()).isFalse();
            KekropTableController<SkuEntity> table = db.table(SkuEntity.class);
            table.upsert(new SkuEntity("old-1", "x")).onConflict("code").ignore();
            table.upsert(new SkuEntity("old-2", "x")).onConflict("code").ignore();
            table.upsert(new SkuEntity("keep-1", "y")).onConflict("code").ignore();

            long deleted = table.where(KekropCondition.field("label").eq("x")).delete();

            assertThat(deleted).isEqualTo(2);
            assertThat(table.count()).isEqualTo(1);
            assertThat(table.fetch().getFirst().getCode()).isEqualTo("keep-1");
        }
    }

    // Pins DATABASE-QUERY-21.
    @Test
    void deleteWithoutWhereIsRefusedOnAGeneratedEntity() {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            KekropTableController<SkuEntity> table = db.table(SkuEntity.class);
            table.upsert(new SkuEntity("a-1", "x")).onConflict("code").ignore();

            assertThatThrownBy(table::delete).isInstanceOf(KekropDatabaseException.class);

            assertThat(table.count()).isEqualTo(1);
        }
    }
}
