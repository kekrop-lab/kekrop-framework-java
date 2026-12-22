package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.kekrop.database.it.SchemaIntrospectionColumnsIT.onlyTable;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.IndexMeta;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.database.core.schema.ActualTable;
import org.kekrop.database.core.schema.NamedForeignKey;
import org.kekrop.database.core.schema.SchemaReconciler;
import org.kekrop.database.postgres.PostgresDialect;

/**
 * Live-database coverage of the introspect &rarr; diff &rarr; converge cycle (fact
 * DATABASE-POSTGRES-INTROSPECT-14): {@link SchemaReconciler}'s public {@code reconcile}
 * entry point, driven end-to-end through {@link PostgresDialect}, must reach a fixed point on a {@code
 * where}-carrying index.
 * PostgreSQL normalizes a stored predicate on read-back, so without the {@code COMMENT ON INDEX}
 * round-trip a second reconcile pass would see a definition mismatch against the authored
 * {@code where} text and drop + recreate the index on every single open, forever — a non-convergent
 * diff. This proves the self-healing property directly at the {@link SchemaReconciler} level (a real
 * two-pass reconcile, index identity checked via its {@code pg_catalog} oid), one level above {@link
 * SchemaIntrospectionIndexIT}'s single-pass read-back proof.
 *
 * <p><b>Also covers the A3 interaction:</b> a column
 * carrying a hand-made, modifier-unmatchable index (per-column ordering / opclass / collation /
 * non-btree access method) that is itself planned for a drop + recreate must have that index
 * excluded from {@code SchemaReconciler}'s own index diff — PostgreSQL already cascades the index away as
 * a side effect
 * of {@code DROP COLUMN}, so a stale, separately-planned {@code DropIndex} against it would fail with
 * "does not exist". This is exactly what the key-column slot staying bare ('s amended mechanic)
 * exists to keep working: the A3 exclusion in {@code SchemaReconciler} matches a {@code columns} element
 * against the dropped column's bare name.
 *
 * <p><b>Registers one throwaway entity class per test with {@link EntityRegistry} (static, process-wide,
 * no public reset).</b> Several tests in this file now drive {@link
 * SchemaReconciler#reconcile(org.kekrop.database.core.dialect.Dialect, Connection,
 * KekropDatabaseConfig)}'s public, {@code EntityRegistry}-backed overload — each with its own distinctly
 * named nested entity interface and physical table name, registered exactly once per class, for the
 * lifetime of the test JVM. This is safe: {@link PostgresItExtension} resets the schema before every test,
 * so an earlier test's already-registered entity is simply recreated harmlessly alongside the table under
 * test whenever a later test's {@code reconcile} call walks the (by-then-larger) shared registry — every
 * assertion here stays scoped to its own table via {@link SchemaIntrospectionColumnsIT#onlyTable}.
 */
@ExtendWith(PostgresItExtension.class)
class SchemaReconciliationConvergenceIT {

    private static final PostgresDialect DIALECT = new PostgresDialect();

    private interface ConvergenceEntity extends KekropEntity {}

    private interface DescModifierDroppedColumnEntity extends KekropEntity {}

    private interface AccessMethodDroppedColumnEntity extends KekropEntity {}

    private interface CollationConvergenceEntity extends KekropEntity {}

    private interface NullsNotDistinctConvergenceEntity extends KekropEntity {}

    private interface CollationDroppedColumnEntity extends KekropEntity {}

    private interface FkPrefixOwnerEntity extends KekropEntity {}

    private interface FkPrefixChildEntity extends KekropEntity {}

    @Test
    void reconcileReachesAFixedPointOnAWhereCarryingIndexAcrossTwoPasses(Connection connection)
            throws SQLException {
        AttributeMeta statusAttribute =
                new AttributeMeta("status", ColumnType.STRING, 20, -1, -1, false, null);
        IndexMeta whereIndex = new IndexMeta(List.of("status"), false, "status = 'active'");
        TableMeta desired =
                new TableMeta(
                        "reconcile_convergence",
                        SchemaMode.MANAGED,
                        List.of(statusAttribute),
                        List.of(whereIndex));
        EntityRegistry.register(ConvergenceEntity.class, desired);

        KekropDatabaseConfig config =
                new KekropDatabaseConfig(
                        "jdbc:postgresql://unused",
                        null,
                        null,
                        PostgresDialect.NAME,
                        "reconcile-convergence-it",
                        "",
                        1,
                        true,
                        SchemaChangesMode.AUTO);

        // First pass: the table and its where-carrying index (plus the authored-where COMMENT) do
        // not
        // exist yet — this pass creates them.
        SchemaReconciler.reconcile(DIALECT, connection, config);
        long indexOidAfterFirstPass = indexOid(connection, "reconcile_convergence");

        // Second pass: everything already matches the model. Without the COMMENT ON INDEX
        // round-trip,
        // introspect() would read back PostgreSQL's own normalized predicate text instead of the
        // authored "status = 'active'", the diff would see a changed definition, and this pass
        // would
        // drop + recreate the index — observable as a different index oid.
        SchemaReconciler.reconcile(DIALECT, connection, config);
        long indexOidAfterSecondPass = indexOid(connection, "reconcile_convergence");

        assertThat(indexOidAfterSecondPass)
                .as("a converged reconcile pass must not drop + recreate the where-carrying index")
                .isEqualTo(indexOidAfterFirstPass);

        List<ActualTable> tables = DIALECT.introspect(connection, "");
        ActualTable table = onlyTable(tables, "reconcile_convergence");
        assertThat(table.indexes()).hasSize(1);
        assertThat(table.indexes().getFirst().definition().where()).isEqualTo("status = 'active'");
    }

    @Test
    void
            modifierMarkedIndexOnAColumnPlannedForDropAndRecreateIsCascadedAwayAndReconcileConvergesWithoutError(
                    Connection connection) throws SQLException {
        // The actual table is set up directly (bypassing the reconciler): "email" is physically an
        // integer, but the model below desires it as STRING — a hard type mismatch that plans
        // a DropColumn + AddColumn for "email". The hand-made index below carries a DESC ordering
        // modifier the neutral model cannot express — before the amended mechanic
        // its rewritten "email DESC" key-column slot no longer matched the
        // dropped column's bare name "email", so SchemaReconciler's A3 exclusion missed it, planned
        // a
        // stray DropIndex against an index PostgreSQL had already cascade-dropped along with the
        // column,
        // and reconcile() failed with "index ... does not exist".
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE desc_modifier_drop (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, email integer)");
            statement.execute(
                    "CREATE INDEX desc_modifier_drop_ix_email ON desc_modifier_drop (email DESC)");
        }

        AttributeMeta emailAttribute =
                new AttributeMeta("email", ColumnType.STRING, 50, -1, -1, false, null);
        TableMeta desired =
                new TableMeta(
                        "desc_modifier_drop",
                        SchemaMode.MANAGED,
                        List.of(emailAttribute),
                        List.of());
        EntityRegistry.register(DescModifierDroppedColumnEntity.class, desired);

        KekropDatabaseConfig config =
                new KekropDatabaseConfig(
                        "jdbc:postgresql://unused",
                        null,
                        null,
                        PostgresDialect.NAME,
                        "desc-modifier-drop-it",
                        "",
                        1,
                        true,
                        SchemaChangesMode.AUTO);

        // The proof is that this does not throw: a stray DropIndex against an already-cascaded-away
        // index would surface as a KekropDatabaseException wrapping a PostgreSQL "does not exist"
        // error.
        SchemaReconciler.reconcile(DIALECT, connection, config);

        ActualTable afterFirstPass =
                onlyTable(DIALECT.introspect(connection, ""), "desc_modifier_drop");
        assertThat(afterFirstPass.meta().attributes()).containsExactly(emailAttribute);
        assertThat(afterFirstPass.indexes())
                .as(
                        "the model desires no index on email — the hand-made modified one must not survive")
                .isEmpty();

        // Second pass: everything already matches the model — must stay a no-op, no error, no
        // drift.
        SchemaReconciler.reconcile(DIALECT, connection, config);
        ActualTable afterSecondPass =
                onlyTable(DIALECT.introspect(connection, ""), "desc_modifier_drop");
        assertThat(afterSecondPass.meta().attributes()).containsExactly(emailAttribute);
        assertThat(afterSecondPass.indexes()).isEmpty();
    }

    @Test
    void
            nonBtreeAccessMethodIndexOnAColumnPlannedForDropAndRecreateIsCascadedAwayAndReconcileConvergesWithoutError(
                    Connection connection) throws SQLException {
        // Same A3 shape as the DESC-modifier test above, but for the index-wide USING(<amname>)
        // marker
        // a hash-access-method index has no per-column key text to rewrite in the first
        // place, but the same cascade-vs-stray-DropIndex risk applies to its OWN column slot once
        // "email"
        // is dropped.
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE hash_index_drop (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, email integer)");
            statement.execute(
                    "CREATE INDEX hash_index_drop_ix_email ON hash_index_drop USING hash (email)");
        }

        AttributeMeta emailAttribute =
                new AttributeMeta("email", ColumnType.STRING, 50, -1, -1, false, null);
        TableMeta desired =
                new TableMeta(
                        "hash_index_drop", SchemaMode.MANAGED, List.of(emailAttribute), List.of());
        EntityRegistry.register(AccessMethodDroppedColumnEntity.class, desired);

        KekropDatabaseConfig config =
                new KekropDatabaseConfig(
                        "jdbc:postgresql://unused",
                        null,
                        null,
                        PostgresDialect.NAME,
                        "hash-index-drop-it",
                        "",
                        1,
                        true,
                        SchemaChangesMode.AUTO);

        SchemaReconciler.reconcile(DIALECT, connection, config);

        ActualTable afterFirstPass =
                onlyTable(DIALECT.introspect(connection, ""), "hash_index_drop");
        assertThat(afterFirstPass.meta().attributes()).containsExactly(emailAttribute);
        assertThat(afterFirstPass.indexes()).isEmpty();

        SchemaReconciler.reconcile(DIALECT, connection, config);
        ActualTable afterSecondPass =
                onlyTable(DIALECT.introspect(connection, ""), "hash_index_drop");
        assertThat(afterSecondPass.meta().attributes()).containsExactly(emailAttribute);
        assertThat(afterSecondPass.indexes()).isEmpty();
    }

    // --------------------------------------------------------------------------------------------
    // The same drop + recreate + reconverge cycle as the DESC/hash-access-
    // method tests above, but for the two new unmatchable-modifier kinds — a non-default per-column
    // collation and index-wide NULLS NOT DISTINCT.
    // --------------------------------------------------------------------------------------------

    @Test
    void collationModifiedIndexIsDroppedAndReplacedByThePlainModelIndexAndReconcileConverges(
            Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE collation_convergence (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, email text)");
            statement.execute(
                    "CREATE INDEX collation_convergence_ix_email ON collation_convergence (email COLLATE \"C\")");
        }

        AttributeMeta emailAttribute =
                new AttributeMeta("email", ColumnType.TEXT, -1, -1, -1, false, null);
        IndexMeta plainIndex = new IndexMeta(List.of("email"), false, "");
        TableMeta desired =
                new TableMeta(
                        "collation_convergence",
                        SchemaMode.MANAGED,
                        List.of(emailAttribute),
                        List.of(plainIndex));
        EntityRegistry.register(CollationConvergenceEntity.class, desired);

        KekropDatabaseConfig config =
                new KekropDatabaseConfig(
                        "jdbc:postgresql://unused",
                        null,
                        null,
                        PostgresDialect.NAME,
                        "collation-convergence-it",
                        "",
                        1,
                        true,
                        SchemaChangesMode.AUTO);

        // First pass: the hand-made COLLATE-modified index is unmatchable against the model's plain
        // index over the same column ('s exact-match policy), so the reconciler must drop it
        // and create the plain one instead.
        SchemaReconciler.reconcile(DIALECT, connection, config);

        ActualTable afterFirstPass =
                onlyTable(DIALECT.introspect(connection, ""), "collation_convergence");
        assertThat(afterFirstPass.indexes()).hasSize(1);
        assertThat(afterFirstPass.indexes().getFirst().definition()).isEqualTo(plainIndex);
        long indexOidAfterFirstPass = indexOid(connection, "collation_convergence");

        // Second pass: everything already matches the model — must be a no-op, no further drop +
        // recreate, no drift.
        SchemaReconciler.reconcile(DIALECT, connection, config);
        long indexOidAfterSecondPass = indexOid(connection, "collation_convergence");

        assertThat(indexOidAfterSecondPass)
                .as("a converged reconcile pass must not drop + recreate the now-plain index")
                .isEqualTo(indexOidAfterFirstPass);
    }

    @Test
    void nullsNotDistinctIndexIsDroppedAndReplacedByThePlainUniqueModelIndexAndReconcileConverges(
            Connection connection) throws SQLException {
        Assumptions.assumeTrue(
                connection.getMetaData().getDatabaseMajorVersion() >= 15,
                "NULLS NOT DISTINCT requires PostgreSQL >= 15 (pg_index.indnullsnotdistinct)");
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE nulls_not_distinct_convergence (id bigint GENERATED ALWAYS AS "
                            + "IDENTITY PRIMARY KEY, email varchar(50))");
            statement.execute(
                    "CREATE UNIQUE INDEX nulls_not_distinct_convergence_ix_email ON "
                            + "nulls_not_distinct_convergence (email) NULLS NOT DISTINCT");
        }

        AttributeMeta emailAttribute =
                new AttributeMeta("email", ColumnType.STRING, 50, -1, -1, false, null);
        IndexMeta plainUniqueIndex = new IndexMeta(List.of("email"), true, "");
        TableMeta desired =
                new TableMeta(
                        "nulls_not_distinct_convergence",
                        SchemaMode.MANAGED,
                        List.of(emailAttribute),
                        List.of(plainUniqueIndex));
        EntityRegistry.register(NullsNotDistinctConvergenceEntity.class, desired);

        KekropDatabaseConfig config =
                new KekropDatabaseConfig(
                        "jdbc:postgresql://unused",
                        null,
                        null,
                        PostgresDialect.NAME,
                        "nulls-not-distinct-convergence-it",
                        "",
                        1,
                        true,
                        SchemaChangesMode.AUTO);

        SchemaReconciler.reconcile(DIALECT, connection, config);

        ActualTable afterFirstPass =
                onlyTable(DIALECT.introspect(connection, ""), "nulls_not_distinct_convergence");
        assertThat(afterFirstPass.indexes()).hasSize(1);
        assertThat(afterFirstPass.indexes().getFirst().definition()).isEqualTo(plainUniqueIndex);
        long indexOidAfterFirstPass = indexOid(connection, "nulls_not_distinct_convergence");

        SchemaReconciler.reconcile(DIALECT, connection, config);
        long indexOidAfterSecondPass = indexOid(connection, "nulls_not_distinct_convergence");

        assertThat(indexOidAfterSecondPass)
                .as(
                        "a converged reconcile pass must not drop + recreate the now-plain unique index")
                .isEqualTo(indexOidAfterFirstPass);
    }

    @Test
    void
            collationModifiedIndexOnAColumnPlannedForDropAndRecreateIsCascadedAwayAndReconcileConvergesWithoutError(
                    Connection connection) throws SQLException {
        // Same A3 shape as the DESC-modifier and hash-access-method tests above, but for the
        // collation marker: "email" is physically text here (COLLATE is only legal on a collatable
        // type), while the model below desires it as INT — a hard type mismatch that plans a
        // DropColumn + AddColumn for "email".
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE collation_modifier_drop (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, email text)");
            statement.execute(
                    "CREATE INDEX collation_modifier_drop_ix_email ON collation_modifier_drop (email COLLATE \"C\")");
        }

        AttributeMeta emailAttribute =
                new AttributeMeta("email", ColumnType.INT, -1, -1, -1, false, null);
        TableMeta desired =
                new TableMeta(
                        "collation_modifier_drop",
                        SchemaMode.MANAGED,
                        List.of(emailAttribute),
                        List.of());
        EntityRegistry.register(CollationDroppedColumnEntity.class, desired);

        KekropDatabaseConfig config =
                new KekropDatabaseConfig(
                        "jdbc:postgresql://unused",
                        null,
                        null,
                        PostgresDialect.NAME,
                        "collation-modifier-drop-it",
                        "",
                        1,
                        true,
                        SchemaChangesMode.AUTO);

        // The proof is that this does not throw: a stray DropIndex against an already-cascaded-away
        // index would surface as a KekropDatabaseException wrapping a PostgreSQL "does not exist"
        // error.
        SchemaReconciler.reconcile(DIALECT, connection, config);

        ActualTable afterFirstPass =
                onlyTable(DIALECT.introspect(connection, ""), "collation_modifier_drop");
        assertThat(afterFirstPass.meta().attributes()).containsExactly(emailAttribute);
        assertThat(afterFirstPass.indexes())
                .as(
                        "the model desires no index on email — the hand-made collation-modified one must not survive")
                .isEmpty();

        // Second pass: everything already matches the model — must stay a no-op, no error, no
        // drift.
        SchemaReconciler.reconcile(DIALECT, connection, config);
        ActualTable afterSecondPass =
                onlyTable(DIALECT.introspect(connection, ""), "collation_modifier_drop");
        assertThat(afterSecondPass.meta().attributes()).containsExactly(emailAttribute);
        assertThat(afterSecondPass.indexes()).isEmpty();
    }

    @Test
    // A cross-entity references() foreign key is rendered against the PREFIXED physical target
    // table,
    // converging on re-open with a
    // non-empty tableNamePrefix must not leave AddForeignKey pointing at the unprefixed logical
    // name).
    void referencesForeignKeyTargetsThePrefixedPhysicalTableAndConverges(Connection connection)
            throws SQLException {
        TableMeta ownerDesired =
                new TableMeta("fk_prefix_owner", SchemaMode.MANAGED, List.of(), List.of());
        EntityRegistry.register(FkPrefixOwnerEntity.class, ownerDesired);

        // referenceTable() carries the logical (prefix-free) owner table name, exactly as the
        // handler
        // bakes it — the reconciler, not the caller, is responsible for turning it into the
        // physical name the dialect renders into the FOREIGN KEY ... REFERENCES clause.
        AttributeMeta ownerIdAttribute =
                new AttributeMeta("owner_id", ColumnType.LONG, -1, -1, -1, true, "fk_prefix_owner");
        TableMeta childDesired =
                new TableMeta(
                        "fk_prefix_child",
                        SchemaMode.MANAGED,
                        List.of(ownerIdAttribute),
                        List.of());
        EntityRegistry.register(FkPrefixChildEntity.class, childDesired);

        KekropDatabaseConfig config =
                new KekropDatabaseConfig(
                        "jdbc:postgresql://unused",
                        null,
                        null,
                        PostgresDialect.NAME,
                        "fk-prefix-regression-it",
                        "regress_",
                        1,
                        true,
                        SchemaChangesMode.AUTO);

        // First pass: creates both physical tables ("regress_fk_prefix_owner",
        // "regress_fk_prefix_child") plus the foreign key. Before the fix this failed with
        // "relation
        // 'fk_prefix_owner' does not exist" — the FK was rendered against the unprefixed logical
        // name.
        SchemaReconciler.reconcile(DIALECT, connection, config);

        ActualTable childAfterFirstPass =
                onlyTable(DIALECT.introspect(connection, "regress_"), "regress_fk_prefix_child");
        assertThat(childAfterFirstPass.foreignKeys()).hasSize(1);
        NamedForeignKey foreignKey = childAfterFirstPass.foreignKeys().getFirst();
        assertThat(foreignKey.column()).isEqualTo("owner_id");
        assertThat(foreignKey.referencedTable())
                .as("introspection strips the prefix back off — the comparison side stays logical")
                .isEqualTo("fk_prefix_owner");

        // Second pass: everything already matches the model — must be a no-op (the diff converges),
        // never re-planning the same AddForeignKey (or worse, a doomed drop + recreate loop).
        SchemaReconciler.reconcile(DIALECT, connection, config);
        ActualTable childAfterSecondPass =
                onlyTable(DIALECT.introspect(connection, "regress_"), "regress_fk_prefix_child");
        assertThat(childAfterSecondPass.foreignKeys()).hasSize(1);
    }

    @Test
    // Two orphan tables (never registered with any entity) where one's actual foreign key still
    // points
    // at the other must both be dropped in a SINGLE reconcile pass, regardless of which order the
    // catalog scan happens to return them in.
    // Drops stay plain, no CASCADE, so relying on drop order alone would fail against the
    // still-live
    // constraint on whichever of the two is dropped first).
    void orphanTablesWithAnInterForeignKeyAreBothDroppedInOneReconcilePass(Connection connection)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE regress2_orphan_parent (id bigint GENERATED ALWAYS AS "
                            + "IDENTITY PRIMARY KEY)");
            statement.execute(
                    "CREATE TABLE regress2_orphan_child (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, owner_id bigint REFERENCES regress2_orphan_parent (id))");
        }

        KekropDatabaseConfig config =
                new KekropDatabaseConfig(
                        "jdbc:postgresql://unused",
                        null,
                        null,
                        PostgresDialect.NAME,
                        "orphan-fk-regression-it",
                        "regress2_",
                        1,
                        true,
                        SchemaChangesMode.AUTO);

        // Neither table is registered with any entity — both are orphans under the "regress2_"
        // prefix.
        // The proof is that this does not throw: a naive catalog-order drop could fail with "cannot
        // drop
        // table regress2_orphan_parent because other objects depend on it". reconcile() runs
        // against the
        // FULL shared EntityRegistry (this file's own class Javadoc — other tests' registered
        // entities may
        // also get (harmlessly) created under this "regress2_" prefix), so the assertion below
        // checks the
        // two orphan tables specifically, rather than asserting the whole introspected list is
        // empty.
        SchemaReconciler.reconcile(DIALECT, connection, config);

        List<String> physicalNames =
                DIALECT.introspect(connection, "regress2_").stream()
                        .map(ActualTable::physicalName)
                        .toList();
        assertThat(physicalNames).doesNotContain("regress2_orphan_parent", "regress2_orphan_child");
    }

    private static long indexOid(Connection connection, String tableName) throws SQLException {
        String sql =
                "SELECT indexrelid FROM pg_catalog.pg_index "
                        + "WHERE indrelid = ?::regclass AND NOT indisprimary";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, tableName);
            try (ResultSet rs = statement.executeQuery()) {
                assertThat(rs.next())
                        .as("expected exactly one non-primary index on " + tableName)
                        .isTrue();
                return rs.getLong("indexrelid");
            }
        }
    }
}
