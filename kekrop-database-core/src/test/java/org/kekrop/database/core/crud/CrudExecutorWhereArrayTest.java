package org.kekrop.database.core.crud;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropCondition;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.connection.TransactionContext;
import org.kekrop.database.core.dialect.WherePredicate;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.TableMeta;

// Pins DATABASE-CORE-WHERE-11, DATABASE-CORE-WHERE-12.
/**
 * Bucket-A coverage for {@code CrudExecutor.bindSlots}'s {@code BindSlot.WhereArray} bind path:
 * this branch — {@code connection.createArrayOf(sqlTypeName,
 * elements)} plus {@code ps.setArray(index, sqlArray)}, each array element converted via {@code
 * bindableValueOf} — previously had zero coverage anywhere in the reactor. {@link TestDialect}'s
 * opt-in array constructor lets this suite drive it end-to-end, through the REAL {@link
 * WhereResolver}/{@link CrudExecutor} production code, exactly the way a real {@code Dialect} would (the
 * actual {@code ColumnType}-to-array-type-name mapping decision itself is {@code
 * kekrop-database-postgres}'s own concern, already covered by {@code PostgresDialectTest}'s regression
 * test over every {@code ColumnType}) — never a hand-built {@link org.kekrop.database.core.dialect.DmlStatement}
 * that would bypass {@code WhereResolver}/{@code Dialect} entirely.
 */
@DisplayName("CrudExecutor BindSlot.WhereArray bind path")
class CrudExecutorWhereArrayTest {

    /** A minimal {@link KekropEntity} — only {@link #id()} is ever read; no attributes are needed since
     * every scenario below filters on the special {@code "id"} field ({@code ColumnType.LONG}), which
     * {@link WhereResolver} resolves without consulting the entity's own registered attributes at all. */
    private static final class WhereArrayProbeEntity implements KekropEntity {
        @Override
        public @Nullable Long id() {
            return null;
        }
    }

    private static final TableMeta META =
            new TableMeta("where_array_probe", SchemaMode.MANAGED, List.of(), List.of());

    @BeforeAll
    static void registerEntity() {
        EntityRegistry.register(WhereArrayProbeEntity.class, META);
    }

    private static @NotNull CrudExecutor executor(
            @NotNull TestDialect dialect, @NotNull Script script) {
        TransactionContext transactionContext =
                new TransactionContext(FakeConnection.dataSource(script));
        return new CrudExecutor(dialect, transactionContext, "");
    }

    @Test
    @DisplayName(
            "a bare In on an array-mapped ColumnType binds ONE array parameter via createArrayOf, "
                    + "never one placeholder per value")
    void inOnArrayMappedTypeBindsOneArrayParameterViaCreateArrayOf() {
        Script script = new Script();
        script.queryRows.add(Map.of("count", 2L));
        ResolvedWhere resolvedWhere =
                WhereResolver.resolve(
                        WhereArrayProbeEntity.class, KekropCondition.field("id").in(10L, 20L));
        CrudExecutor executor = executor(new TestDialect(ColumnType.LONG, "int8"), script);

        long count = executor.count(WhereArrayProbeEntity.class, resolvedWhere);

        assertThat(count).isEqualTo(2L);
        assertThat(script.executedSql)
                .containsExactly("SELECT COUNT(*) FROM where_array_probe WHERE id = ANY(?)");
        // The createArrayOf call itself: the right type name, and every one of the In's own values,
        // in
        // order — proves the array actually carries the filter's own values, not something else.
        assertThat(script.arrayCreations)
                .containsExactly(new ArrayCreation("int8", List.of(10L, 20L)));
        // ps.setArray was called exactly once, at placeholder 1, with the array createArrayOf
        // returned —
        // never one setObject call per value.
        assertThat(script.lastBinds()).containsExactly(new ArrayBind("int8", 2));
    }

    @Test
    @DisplayName(
            "a leading scalar Comparison followed by an array-mapped In binds each at its own "
                    + "correct index — valueIndexes.get(i) reads the right slice of the flattened value list "
                    + "even when the array is not the first bind slot")
    void comparisonFollowedByArrayInBindsEachAtCorrectIndex() {
        Script script = new Script();
        script.queryRows.add(Map.of("count", 1L));
        ResolvedWhere resolvedWhere =
                WhereResolver.resolve(
                        WhereArrayProbeEntity.class,
                        KekropCondition.and(
                                KekropCondition.field("id").eq(99L),
                                KekropCondition.field("id").in(10L, 20L, 30L)));
        CrudExecutor executor = executor(new TestDialect(ColumnType.LONG, "int8"), script);

        executor.count(WhereArrayProbeEntity.class, resolvedWhere);

        assertThat(script.executedSql)
                .containsExactly(
                        "SELECT COUNT(*) FROM where_array_probe WHERE (id = ? AND id = ANY(?))");
        // The array must carry values [10, 20, 30] (indexes 1..3 of the flattened list), never the
        // leading Comparison's own value (index 0, 99) — the off-by-one this thread's finding
        // named.
        assertThat(script.arrayCreations)
                .containsExactly(new ArrayCreation("int8", List.of(10L, 20L, 30L)));
        assertThat(script.lastBinds()).containsExactly(99L, new ArrayBind("int8", 3));
    }

    @Test
    @DisplayName(
            "each array element is converted via the same bindableValueOf an ordinary scalar bind "
                    + "of that ColumnType would use — TIMESTAMP's Instant -> java.sql.Timestamp conversion "
                    + "applies inside the array too, not only on the scalar bind path")
    void arrayElementsAreConvertedViaBindableValueOf() {
        Script script = new Script();
        script.queryRows.add(Map.of("count", 1L));
        Instant first = Instant.parse("2026-01-01T00:00:00Z");
        Instant second = Instant.parse("2026-06-15T12:30:00Z");
        // "id" is always ColumnType.LONG in WhereResolver; TIMESTAMP conversion is exercised
        // directly
        // against a WherePredicate.In built by hand instead, since this test's own concern is
        // CrudExecutor's bind-time conversion, not WhereResolver's field typing.
        WherePredicate predicate =
                new WherePredicate.In("occurred_at", ColumnType.TIMESTAMP, List.of(0, 1));
        ResolvedWhere resolvedWhere = new ResolvedWhere(predicate, List.of(first, second));
        CrudExecutor executor =
                executor(new TestDialect(ColumnType.TIMESTAMP, "timestamptz"), script);

        executor.count(WhereArrayProbeEntity.class, resolvedWhere);

        assertThat(script.arrayCreations).hasSize(1);
        ArrayCreation created = script.arrayCreations.getFirst();
        assertThat(created.typeName()).isEqualTo("timestamptz");
        // Converted to java.sql.Timestamp, never left as the raw Instant
        // CrudExecutor.bindableValueOf
        // would otherwise pass straight through to createArrayOf, which PgJDBC's own contract
        // rejects
        // for a JSR-310 type (original scalar-path motivation, now proven for the array path
        // too).
        assertThat(created.elements())
                .containsExactly(java.sql.Timestamp.from(first), java.sql.Timestamp.from(second));
    }
}
