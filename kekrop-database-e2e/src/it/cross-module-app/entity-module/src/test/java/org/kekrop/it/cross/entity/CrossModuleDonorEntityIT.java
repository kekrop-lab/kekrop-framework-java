package org.kekrop.it.cross.entity;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropTableController;
import org.kekrop.database.core.KekropDatabase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The standing end-to-end oracle for — the LOAD-BEARING cross-module case: {@code
 * Player}/{@code Monster} (this module, {@code entity-module}) extend {@code Creature}/{@code Base}
 * (a SIBLING reactor module, {@code donor-module}) that is woven at ITS OWN build and reached here purely
 * as a jar dependency. A same-module donor/entity pair (like {@code sample-app}'s own {@code
 * AttributeInheritanceIT}/{@code HookStampedAttributeIT}) proves the composition machinery works; this
 * suite is the only place in the whole repository proving the SAME machinery still works when the donor's
 * generated members are read back from a compiled jar rather than the same compilation unit — the
 * classpath-jar neighbor-resolution fallback, exercised for real.
 *
 * <p>Every column asserted is read back through an INDEPENDENT raw JDBC connection, never merely from the
 * in-memory instance — so a write-side regression that silently drops or misroutes a donor-declared column
 * or index is caught here, exactly like {@code sample-app}'s own suites.
 */
@ExtendWith(CrossModuleSchemaResetExtension.class)
class CrossModuleDonorEntityIT {

    // --- Scope items 1/2/6: both tables carry their own copy of every donor level's column -------------

    // Pins DATABASE-E2E-CROSS-6
    @Test
    void bothTablesCarryTheirOwnCopyOfEveryDonorLevelsColumnAndNoDonorTableExists(
            @NotNull Connection rawConnection) throws SQLException {
        try (KekropDatabase db = KekropDatabase.open(CrossModuleDatabaseConfigs.fromEnvironment())) {
            // Opening reconciles (MANAGED schema mode) both @Table entities' schemas, including the
            // donor-chain-contributed columns and the donor-declared unique index — no manual save
            // needed to prove the tables/columns themselves exist.
            db.table(Player.class);
            db.table(Monster.class);

            String playerTable = CrossModuleDatabaseConfigs.playerPhysicalTableName();
            String monsterTable = CrossModuleDatabaseConfigs.monsterPhysicalTableName();

            for (String table : new String[] {playerTable, monsterTable}) {
                assertThat(columnExists(rawConnection, table, "tag"))
                        .as(table + " must carry its OWN copy of Base's donor-declared column").isTrue();
                assertThat(columnExists(rawConnection, table, "hook_order"))
                        .as(table + " must carry its OWN copy of Base's donor-declared column").isTrue();
                assertThat(columnExists(rawConnection, table, "hook_fire_count"))
                        .as(table + " must carry its OWN copy of Creature's donor-declared column").isTrue();
                assertThat(columnExists(rawConnection, table, "name"))
                        .as(table + " must carry its own entity-declared column").isTrue();
            }
            assertThat(columnExists(rawConnection, playerTable, "greeting"))
                    .as("Player's own attribute, absent from Monster").isTrue();
            assertThat(columnExists(rawConnection, monsterTable, "greeting"))
                    .as("Monster never declared this attribute").isFalse();

            // No table exists for either donor — "not an entity: no table of its own" (design).
            assertThat(tableExists(rawConnection, "kekrop_base")).isFalse();
            assertThat(tableExists(rawConnection, "kekrop_creature")).isFalse();
        }
    }

    // --- Scope items 2/3/4: three-level chain, base-first hooks, private donor attribute hydration ------

    // Pins DATABASE-E2E-CROSS-8
    @Test
    void insertAppliesEveryLevelsHookBaseFirstAndHydratesThePrivateDonorAttributeOnRead(
            @NotNull Connection rawConnection) throws SQLException {
        try (KekropDatabase db = KekropDatabase.open(CrossModuleDatabaseConfigs.fromEnvironment())) {
            KekropTableController<Player> table = db.table(Player.class);

            Player player = new Player("Aria");
            player.setTag("aria-tag");
            player.save();
            Long id = player.id();
            assertThat(id).isNotNull();

            // Base-first ordering across the THREE-level chain (Base -> Creature -> Player), spanning the
            // donor-module/entity-module boundary: Base's own hook first, then Creature's, then Player's
            // own SEPARATELY NAMED hook last (Player.stampGreeting() does not override Creature.onSpawn()).
            assertThat(player.getHookOrder()).isEqualTo("base,creature,player");
            // Player's own hook read Creature's hookFireCount AFTER Creature's own hook had already run.
            assertThat(player.getGreeting()).isEqualTo("hookCount-1");
            assertThat(player.getHookFireCount()).isEqualTo(1);

            // Read back through the framework itself: every level's own field hydrated in one call,
            // including Base's PRIVATE tag field (scope item 3: "a read hydrates the donor-declared
            // private attribute back").
            Player reloaded = table.get(id).orElseThrow();
            assertThat(reloaded.getTag()).isEqualTo("aria-tag");
            assertThat(reloaded.getHookOrder()).isEqualTo("base,creature,player");
            assertThat(reloaded.getGreeting()).isEqualTo("hookCount-1");
            assertThat(reloaded.getHookFireCount()).isEqualTo(1);
            assertThat(reloaded.getName()).isEqualTo("Aria");

            // Read back through an INDEPENDENT raw connection: every donor-declared column genuinely
            // landed in Player's OWN table, not a separate donor table.
            String physicalTable = CrossModuleDatabaseConfigs.playerPhysicalTableName();
            assertThat(readString(rawConnection, physicalTable, id, "tag")).isEqualTo("aria-tag");
            assertThat(readString(rawConnection, physicalTable, id, "hook_order")).isEqualTo("base,creature,player");
            assertThat(readInt(rawConnection, physicalTable, id, "hook_fire_count")).isEqualTo(1);
            assertThat(readString(rawConnection, physicalTable, id, "greeting")).isEqualTo("hookCount-1");
            assertThat(readString(rawConnection, physicalTable, id, "name")).isEqualTo("Aria");
        }
    }

    // --- Scope item 5: an overridden hook fires exactly once, observed through the stored row ------------

    // Pins DATABASE-E2E-CROSS-10
    @Test
    void overriddenHookOnMonsterFiresExactlyOnceObservedThroughTheStoredRow(
            @NotNull Connection rawConnection) throws SQLException {
        try (KekropDatabase db = KekropDatabase.open(CrossModuleDatabaseConfigs.fromEnvironment())) {
            KekropTableController<Monster> table = db.table(Monster.class);

            Monster monster = new Monster("Wraith");
            monster.setTag("wraith-tag");
            monster.save();
            Long id = monster.id();
            assertThat(id).isNotNull();

            // Monster.onSpawn() genuinely OVERRIDES Creature.onSpawn() (same name, zero-argument
            // descriptor, non-private, across a MODULE boundary). A broken double-fire suppression would
            // apply Monster's own +10 TWICE (hookFireCount == 20) and repeat "monster-override" in
            // hookOrder — neither Base's donor hook (fires once, unrelated) nor Creature's own body
            // (never reached at all — the override replaces it, no super call) contribute a SECOND marker.
            assertThat(monster.getHookOrder())
                    .as("the override must fire exactly once — a double-fire would repeat its own marker")
                    .isEqualTo("base,monster-override");
            assertThat(monster.getHookFireCount())
                    .as("Monster's own override applies +10 exactly once, never Creature's own +1 body")
                    .isEqualTo(10);

            // Read back through an INDEPENDENT raw connection: the same proof against the persisted row,
            // not merely the in-memory instance the hook mutated directly.
            String physicalTable = CrossModuleDatabaseConfigs.monsterPhysicalTableName();
            assertThat(readString(rawConnection, physicalTable, id, "hook_order")).isEqualTo("base,monster-override");
            assertThat(readInt(rawConnection, physicalTable, id, "hook_fire_count")).isEqualTo(10);
            assertThat(readString(rawConnection, physicalTable, id, "name")).isEqualTo("Wraith");
        }
    }

    // --- Scope item 7: donor-declared unique index, materialized independently per entity table ---

    // Pins DATABASE-E2E-CROSS-11
    @Test
    void donorDeclaredUniqueIndexIsMaterializedIndependentlyOnEachEntitysOwnTableAndRejectsADuplicateRow() {
        try (KekropDatabase db = KekropDatabase.open(CrossModuleDatabaseConfigs.fromEnvironment())) {
            db.table(Player.class);
            db.table(Monster.class);

            Player firstPlayer = new Player("Bram");
            firstPlayer.setTag("shared-tag");
            firstPlayer.save();

            // Same tag value on Monster's OWN, independent index: NOT a collision — the index is
            // materialized separately per table, no cross-table uniqueness (design).
            Monster firstMonster = new Monster("Ghoul");
            firstMonster.setTag("shared-tag");
            firstMonster.save();

            // A SECOND row on Player's OWN table with the SAME tag: rejected by Player's own copy of the
            // donor-declared unique index.
            Player secondPlayer = new Player("Cato");
            secondPlayer.setTag("shared-tag");
            assertThatThrownBy(secondPlayer::save)
                    .as("a duplicate 'tag' on Player's own table must be rejected by its own unique index")
                    .isInstanceOf(KekropDatabaseException.class)
                    .hasCauseInstanceOf(SQLException.class);

            // A SECOND row on Monster's OWN table with the SAME tag: rejected by Monster's own,
            // INDEPENDENT copy of the SAME donor-declared index — proving each entity's copy enforces on
            // its own table, not shared with Player's.
            Monster secondMonster = new Monster("Wight");
            secondMonster.setTag("shared-tag");
            assertThatThrownBy(secondMonster::save)
                    .as("a duplicate 'tag' on Monster's own table must be rejected by its own unique index")
                    .isInstanceOf(KekropDatabaseException.class)
                    .hasCauseInstanceOf(SQLException.class);

            assertThat(db.table(Player.class).count()).isEqualTo(1L);
            assertThat(db.table(Monster.class).count()).isEqualTo(1L);
        }
    }

    // --- Raw JDBC verification helpers -------------------------------------------------------------------

    private static @Nullable String readString(@NotNull Connection connection, @NotNull String table,
                                                 @NotNull Long id, @NotNull String column) throws SQLException {
        try (ResultSet resultSet = selectColumn(connection, table, id, column)) {
            return resultSet.getString(column);
        }
    }

    private static @Nullable Integer readInt(@NotNull Connection connection, @NotNull String table,
                                              @NotNull Long id, @NotNull String column) throws SQLException {
        try (ResultSet resultSet = selectColumn(connection, table, id, column)) {
            int value = resultSet.getInt(column);
            return resultSet.wasNull() ? null : value;
        }
    }

    private static @NotNull ResultSet selectColumn(@NotNull Connection connection, @NotNull String table,
                                                     @NotNull Long id, @NotNull String column) throws SQLException {
        PreparedStatement statement = connection.prepareStatement(
                "SELECT " + column + " FROM " + table + " WHERE id = ?");
        statement.setLong(1, id);
        ResultSet resultSet = statement.executeQuery();
        assertThat(resultSet.next()).isTrue();
        return resultSet;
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

    private static boolean columnExists(@NotNull Connection connection, @NotNull String tableName,
                                         @NotNull String columnName) throws SQLException {
        String sql = "SELECT EXISTS (SELECT 1 FROM information_schema.columns "
                + "WHERE table_schema = 'public' AND table_name = ? AND column_name = ?)";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, tableName);
            statement.setString(2, columnName);
            try (ResultSet resultSet = statement.executeQuery()) {
                resultSet.next();
                return resultSet.getBoolean(1);
            }
        }
    }
}
