package org.kekrop.it.sample;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.KekropTableController;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.core.metadata.EntityRegistry;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Upsert on a handler-generated entity against a real PostgreSQL. {@link SkuEntity} declares no hook, so the
 * generated access answers {@code false} for all three {@code declaresBefore*()} signals and the upsert
 * takes the single {@code INSERT ... ON CONFLICT} statement; the hand-written-access cases live in
 * {@code kekrop-database-it}.
 */
@ExtendWith(SchemaResetExtension.class)
class UpsertIT {

    // Pins DATABASE-HANDLER-HOOK-11, DATABASE-CORE-ACCESS-6, DATABASE-CORE-UPSERT-1.
    @Test
    void aHookFreeGeneratedEntityDeclaresNoHookAndUpsertsInOneStatement() {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            EntityAccess<SkuEntity> access = EntityRegistry.accessOf(SkuEntity.class);
            assertThat(access.declaresBeforeInsert()).isFalse();
            assertThat(access.declaresBeforeUpdate()).isFalse();
            assertThat(access.declaresBeforeDelete()).isFalse();

            KekropTableController<SkuEntity> table = db.table(SkuEntity.class);
            SkuEntity first = new SkuEntity("a-1", "first");
            assertThat(table.upsert(first).onConflict("code").ignore()).isTrue();
            assertThat(first.id()).isNotNull();
            assertThat(first.externalId()).isNotNull();
            assertThat(table.upsert(new SkuEntity("a-1", "other")).onConflict("code").ignore()).isFalse();

            SkuEntity written = table.upsert(new SkuEntity("a-1", "second")).onConflict("code").replace();

            assertThat(table.count()).isEqualTo(1);
            assertThat(written.id()).isEqualTo(first.id());
            assertThat(written.externalId()).isEqualTo(first.externalId());
            assertThat(written.createdAt()).isEqualTo(first.createdAt());
            assertThat(table.get(first.id()).orElseThrow().getLabel()).isEqualTo("second");
        }
    }
}
