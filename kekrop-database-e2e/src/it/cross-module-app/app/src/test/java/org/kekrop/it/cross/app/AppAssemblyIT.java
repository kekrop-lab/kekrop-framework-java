package org.kekrop.it.cross.app;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.KekropCondition;
import org.kekrop.database.KekropTableController;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.it.cross.entity.Player;
import org.kekrop.it.cross.second.Note;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * <b>own regression oracle — the assembly-module case, mirroring the reporting consumer's
 * {@code app/AppAssemblyIT} shape (own report).</b> A later reader must not mistake this
 * for an ordinary CRUD suite and weaken it: its whole point is that {@code entity-module} and {@code
 * second-entity-module} are two INDEPENDENT entity-declaring modules, and this module — {@code app} —
 * is the only place in this sandbox that puts BOTH of their generated registrars on the SAME classpath
 * and calls {@link KekropDatabase#open}. Neither module's own {@code *IT} suite (run against its own,
 * separate classpath) can catch this defect at all.
 *
 * <p>Before fix, every entity-declaring module's codegen emitted the identical fixed name
 * {@code org.kekrop.database.generated.KekropRegistrar}, resolved through a single {@code
 * Class.forName} invoked at most once per JVM: on a classpath carrying both modules, only whichever
 * one the classloader found first would ever load — the other module's entities would be silently
 * never registered, with no exception, no warning, and no table ever created for them. Since
 * the generated registrar is per-entity, discovered via {@code ServiceLoader}, so every registrar on
 * the classpath is invoked, not merely the first one found.
 *
 * <p>Every assertion below is checked directly against what {@link KekropDatabase#open} itself does
 * (schema reconciliation runs unconditionally at {@code open(...)} time, before any {@code
 * db.table(...)} call, against every entity {@link EntityRegistry} then holds) — never merely against
 * whether a later {@code db.table(...)} call happens to succeed, since {@link EntityRegistry}'s own
 * fail-fast ("not processed by the kekrop build?") would surface a missing registration anyway; the
 * point here is to name what SHOULD have been silently missing before the fix, not merely to trip over
 * it accidentally.
 */
@ExtendWith(AppSchemaResetExtension.class)
class AppAssemblyIT {

    // --- The actual regression assertion: BOTH modules' registrars discovered, BOTH tables ------

    // Pins DATABASE-E2E-CROSS-18
    @Test
    void bothEntityDeclaringModulesAreRegisteredAndReconciledOnTheCombinedClasspath(
            @NotNull Connection rawConnection) throws SQLException {
        try (KekropDatabase ignored = KekropDatabase.open(AppDatabaseConfigs.fromEnvironment())) {
            // Registration outcome first — the assertion that fails independently of whether either
            // table exists at all (a future change that created tables by some other route would still
            // leave THIS assertion able to catch a dropped registrar). EntityRegistry.metaOf() fails
            // fast ("not processed by the kekrop build?") if entity-module's or second-entity-module's
            // own generated registrar was never invoked.
            assertThat(EntityRegistry.metaOf(Player.class))
                    .as("entity-module's own registrar must have been discovered and invoked")
                    .isNotNull();
            assertThat(EntityRegistry.metaOf(Note.class))
                    .as("second-entity-module's own registrar must have been discovered and invoked")
                    .isNotNull();

            // The measured count, not merely "at least one of each": exactly one KekropEntityRegistrar
            // provider per @Table entity on this module's OWN combined classpath (per-entity
            // shape) — Player/Monster/Beacon/Vault from entity-module, Note from second-entity-module.
            // Before fix, this count would have reflected only whichever module's
            // fixed-name registrar the classloader found first — 4 or 1, never both together.
            List<TableMeta> registered = EntityRegistry.all();
            assertThat(registered)
                    .as("both entity-declaring modules' entities must ALL be registered together: "
                            + "Player/Monster/Beacon/Vault (entity-module) plus Note "
                            + "(second-entity-module) — five, never only one module's worth")
                    .hasSize(5);

            // Now the tables the reconciliation this same open(...) call already ran must actually
            // exist — read back through an INDEPENDENT raw JDBC connection, never merely trusted because
            // registration succeeded above.
            String playerTable = AppDatabaseConfigs.playerPhysicalTableName();
            String noteTable = AppDatabaseConfigs.notePhysicalTableName();

            assertThat(tableExists(rawConnection, playerTable))
                    .as(playerTable + " (entity-module) must exist after schema reconciliation")
                    .isTrue();
            assertThat(tableExists(rawConnection, noteTable))
                    .as(noteTable + " (second-entity-module) must exist after schema reconciliation")
                    .isTrue();
        }
    }

    // --- entity-module's own entity round-trips on the combined classpath ------------------------------

    // Pins DATABASE-E2E-CROSS-19
    @Test
    void playerFromEntityModuleSavesReadsByIdAndIsFoundByQueryOnTheCombinedClasspath() {
        try (KekropDatabase db = KekropDatabase.open(AppDatabaseConfigs.fromEnvironment())) {
            KekropTableController<Player> table = db.table(Player.class);

            Player player = new Player("Aria");
            player.setTag("app-aria");
            player.save();
            Long id = player.id();
            assertThat(id).isNotNull();

            Player reloaded = table.get(id).orElseThrow();
            assertThat(reloaded.getName()).isEqualTo("Aria");
            assertThat(reloaded.getTag()).isEqualTo("app-aria");

            List<Player> found = table.where(KekropCondition.field("name").eq("Aria")).fetch();
            assertThat(found).extracting(Player::id).containsExactly(id);
        }
    }

    // --- second-entity-module's own entity round-trips on the combined classpath ------------------------

    // Pins DATABASE-E2E-CROSS-20
    @Test
    void noteFromSecondEntityModuleSavesReadsByIdAndIsFoundByQueryOnTheCombinedClasspath() {
        try (KekropDatabase db = KekropDatabase.open(AppDatabaseConfigs.fromEnvironment())) {
            KekropTableController<Note> table = db.table(Note.class);

            Note note = new Note("app-note-slug", "written by the assembly oracle");
            note.save();
            Long id = note.id();
            assertThat(id).isNotNull();

            Note reloaded = table.get(id).orElseThrow();
            assertThat(reloaded.getSlug()).isEqualTo("app-note-slug");
            assertThat(reloaded.getBody()).isEqualTo("written by the assembly oracle");

            List<Note> found = table.where(KekropCondition.field("slug").eq("app-note-slug")).fetch();
            assertThat(found).extracting(Note::id).containsExactly(id);
        }
    }

    // --- Raw JDBC verification helper --------------------------------------------------------------------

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
