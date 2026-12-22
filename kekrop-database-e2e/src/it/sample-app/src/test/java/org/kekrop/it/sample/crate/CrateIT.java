package org.kekrop.it.sample.crate;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.KekropTableController;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;
import org.kekrop.it.sample.SampleItConnectionConfig;
import org.kekrop.it.sample.SchemaResetExtension;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * (e2e for; migrated for per-entity registrar
 * rework): the standing link-time + behavioral oracle for a package-private {@code @Table} entity
 * ({@link Crate}) reached through the real weave &rarr; {@code kekrop-maven-plugin}'s {@code
 * META-INF/services} emission (Part C) &rarr; {@link KekropDatabase#open}'s {@code ServiceLoader}
 * discovery (Part A) &rarr; the discovered {@code CrateKekropRegistrar}'s own {@code registerAll}
 * &rarr; CRUD path, against a real PostgreSQL.
 *
 * <p>Deliberately lives in {@link Crate}'s OWN sub-package (not {@code org.kekrop.it.sample}) so it can
 * legally see the package-private class under test, mirroring the reported consumer layout. Cannot reuse
 * {@code org.kekrop.it.sample.SampleDatabaseConfigs} (package-private to its own package); this suite
 * builds its own {@link KekropDatabaseConfig} from the public {@link SampleItConnectionConfig} instead,
 * matching {@code SampleDatabaseConfigs.fromEnvironment}'s parameters exactly.
 *
 * <p>If {@link KekropDatabase#open} could not discover/instantiate {@code CrateKekropRegistrar} via
 * {@code ServiceLoader} (a missing or stale {@code META-INF/services} entry — exactly what Part C's own
 * emission step exists to get right), or the per-entity registrar could not reach {@link Crate}'s {@link
 * Class} without an {@code IllegalAccessError} (the ORIGINAL defect, now closed by construction —
 * see {@link Crate}'s own Javadoc), this suite would fail at {@code open(...)} time before any CRUD
 * assertion runs — that is the oracle's whole point, migrated to the new mechanism but otherwise
 * unchanged: the assertions below are identical to before this migration.
 */
@ExtendWith(SchemaResetExtension.class)
class CrateIT {

    // Pins DATABASE-E2E-SAMPLE-16
    @Test
    void packagePrivateEntityInsertFindUpdateDeleteRoundTrip() {
        try (KekropDatabase db = KekropDatabase.open(databaseConfig())) {
            KekropTableController<Crate> table = db.table(Crate.class);
            assertThat(table.count()).isZero();

            // Create (insert).
            Crate crate = new Crate("spare-parts", 12);
            crate.save();
            Long id = crate.id();
            assertThat(id).isNotNull();
            assertThat(table.count()).isEqualTo(1L);

            // Find by id.
            Crate loaded = table.get(id).orElseThrow();
            assertThat(loaded.getLabel()).isEqualTo("spare-parts");
            assertThat(loaded.getCapacity()).isEqualTo(12);

            // Update (save on an entity whose id is already non-null - the UPDATE branch).
            loaded.setLabel("spare-parts-annex");
            loaded.setCapacity(20);
            loaded.save();
            Crate reloaded = table.get(id).orElseThrow();
            assertThat(reloaded.getLabel()).isEqualTo("spare-parts-annex");
            assertThat(reloaded.getCapacity()).isEqualTo(20);
            assertThat(table.count()).isEqualTo(1L);

            // Delete.
            reloaded.delete();
            assertThat(table.get(id)).isEmpty();
            assertThat(table.count()).isZero();
        }
    }

    private static @NotNull KekropDatabaseConfig databaseConfig() {
        SampleItConnectionConfig env = SampleItConnectionConfig.fromEnvironment();
        return new KekropDatabaseConfig(
                env.jdbcUrl(),
                env.user(),
                env.password(),
                null,
                KekropDatabaseConfig.DEFAULT_NAME,
                KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX,
                KekropDatabaseConfig.DEFAULT_POOL_SIZE,
                KekropDatabaseConfig.DEFAULT_SCHEMA_DROP_ORPHANS,
                // A throwaway e2e sandbox database — never one holding data nobody can afford to lose
                // Named explicitly, never left to the deprecated 8-arg
                // constructor's own silent AUTO default.
                SchemaChangesMode.AUTO);
    }
}
