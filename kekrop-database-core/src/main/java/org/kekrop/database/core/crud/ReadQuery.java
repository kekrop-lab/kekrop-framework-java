package org.kekrop.database.core.crud;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropCondition;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.KekropQuery;
import org.kekrop.database.SortDirection;
import org.kekrop.database.core.dialect.BindSlot;
import org.kekrop.database.core.dialect.SortKey;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.paging.KekropPage;

/**
 * The core-side {@link KekropQuery} implementation ({@code
 * DATABASE-CORE-QUERY-1}): an immutable step in the paged read chain. Every method returns
 * a NEW {@code ReadQuery} rather than mutating the receiver, matching {@link KekropQuery}'s own
 * contract; {@link TableController} is the chain's starting point, obtaining its first {@code
 * ReadQuery} via {@link #start}.
 *
 * <p><b>Field-name resolution and duplicate-key/unknown-field validation happen eagerly, right here
 * in {@link #sortedBy} — never deferred to {@link #fetch}.</b> A caller gets immediate feedback on
 * a typo'd field name or a repeated sort key, at the exact chain step that introduced it. {@link
 * #where} eagerly resolves and validates its whole {@link KekropCondition} tree the same way, via
 * {@link WhereResolver#resolve}.
 *
 * <p><b>Two ways to name a page, never both on one chain.</b> {@link #page} stores a {@link PageSpec}
 * for the later {@link #fetch}; {@link #fetchPage} builds its own {@link PageSpec} from its
 * arguments and executes at once, returning a {@link KekropPage}. Either raises a {@link
 * KekropDatabaseException} if {@link #page} was already called, and a bad {@code page}/{@code size}
 * raises {@link org.kekrop.paging.KekropPagingException} via {@link PageSpec}.
 *
 * <p><b>Null arguments.</b> A {@code null} field name, direction or condition is rejected with {@link
 * NullPointerException}.
 *
 * <p><b>The {@code id}-append determinism rule is NOT applied here.</b> It is {@link
 * CrudExecutor#list}'s job, at the point the final SQL is built — this class only ever exposes
 * exactly the sort keys the caller asked for.
 *
 * @param <T> the entity type this query lists
 */
final class ReadQuery<T extends KekropEntity> implements KekropQuery<T> {

    private final @NotNull Class<T> entityClass;
    private final @NotNull CrudExecutor executor;
    private final @NotNull List<@NotNull SortKey> sortKeys;
    private final @Nullable PageSpec page;
    private final @Nullable ResolvedWhere where;

    private ReadQuery(
            @NotNull Class<T> entityClass,
            @NotNull CrudExecutor executor,
            @NotNull List<@NotNull SortKey> sortKeys,
            @Nullable PageSpec page,
            @Nullable ResolvedWhere where) {
        this.entityClass = entityClass;
        this.executor = executor;
        this.sortKeys = sortKeys;
        this.page = page;
        this.where = where;
    }

    /**
     * The chain's starting point: no sort keys, no page, no filter — {@link #fetch()} on this instance
     * directly would list the whole table, sorted by {@code id} only (the determinism rule applied
     * inside {@link CrudExecutor#list}).
     */
    static <T extends KekropEntity> @NotNull ReadQuery<T> start(
            @NotNull Class<T> entityClass, @NotNull CrudExecutor executor) {
        return new ReadQuery<>(entityClass, executor, List.of(), null, null);
    }

    @Override
    public @NotNull KekropQuery<T> sortedBy(@NotNull String fieldName) {
        return sortedBy(fieldName, SortDirection.ASC);
    }

    @Override
    public @NotNull KekropQuery<T> sortedBy(
            @NotNull String fieldName, @NotNull SortDirection direction) {
        Objects.requireNonNull(fieldName, "fieldName");
        Objects.requireNonNull(direction, "direction");

        String column = resolveColumn(fieldName);
        for (SortKey existing : sortKeys) {
            if (existing.column().equals(column)) {
                throw new KekropDatabaseException(
                        "Entity class '"
                                + entityClass.getName()
                                + "' is already sorted by field '"
                                + fieldName
                                + "' — a repeated sortedBy() call on the same key is not "
                                + "allowed (each key may only be added once; call order is sort-key "
                                + "priority).");
            }
        }
        List<SortKey> next = new ArrayList<>(sortKeys);
        next.add(new SortKey(column, direction));
        return new ReadQuery<>(entityClass, executor, List.copyOf(next), page, where);
    }

    @Override
    public @NotNull KekropQuery<T> page(int pageNumber, int size) {
        if (page != null) {
            throw new KekropDatabaseException(
                    "page(...) was already called on this query (page "
                            + page.page()
                            + ", size "
                            + page.size()
                            + ") — a second page(...) call on the same chain is not "
                            + "allowed.");
        }
        return new ReadQuery<>(
                entityClass, executor, sortKeys, new PageSpec(pageNumber, size), where);
    }

    @Override
    public @NotNull KekropQuery<T> where(@NotNull KekropCondition condition) {
        Objects.requireNonNull(condition, "condition");
        if (where != null) {
            throw new KekropDatabaseException(
                    "where(...) was already called on this query — a second where(...) call on the same "
                            + "chain is not allowed (composition of several conditions lives inside the "
                            + "KekropCondition tree itself, via and()/or(), not in repeated where(...) "
                            + "calls).");
        }
        ResolvedWhere resolved = WhereResolver.resolve(entityClass, condition);
        return new ReadQuery<>(entityClass, executor, sortKeys, page, resolved);
    }

    @Override
    public @NotNull List<T> fetch() {
        return executor.list(entityClass, sortKeys, page, where);
    }

    @Override
    public long count() {
        if (page != null) {
            throw new KekropDatabaseException(
                    "count() must be called before page(...) on this chain — counting one page is "
                            + "meaningless. Call count() on the chain before adding page(...), or drop "
                            + "count() if you only need page(...).fetch().");
        }
        return executor.count(entityClass, where);
    }

    @Override
    public long delete() {
        // Refused before any SQL: wiping a table must be spelled where(all()), and an order or a
        // page has no
        // meaning for a delete of every match (DATABASE-QUERY-21).
        if (where == null) {
            throw new KekropDatabaseException(
                    "delete() on entity class '"
                            + entityClass.getName()
                            + "' needs a where(...) on the chain "
                            + "— to delete every row, say so explicitly with where(KekropCondition.all()).");
        }
        if (page != null) {
            throw new KekropDatabaseException(
                    "delete() cannot be combined with page(...) on this chain (page "
                            + page.page()
                            + ", size "
                            + page.size()
                            + ") — a delete removes every row the where(...) matches.");
        }
        if (!sortKeys.isEmpty()) {
            throw new KekropDatabaseException(
                    "delete() cannot be combined with sortedBy(...) on this chain — an order has no meaning "
                            + "for a delete of every matching row.");
        }
        return executor.deleteWhere(entityClass, where);
    }

    @Override
    public @NotNull KekropPage<T> fetchPage(int pageNumber, int size) {
        if (page != null) {
            throw new KekropDatabaseException(
                    "fetchPage(...) cannot be combined with an earlier page(...) call on this chain (page "
                            + page.page()
                            + ", size "
                            + page.size()
                            + ") — fetchPage(page, size) takes its "
                            + "own page/size arguments directly and is a terminal call, mirroring how "
                            + "count() must be called before page(...) on the same chain.");
        }
        // PageSpec's own compact constructor applies the shared kekrop-paging rule (page >= 0, size
        // >= 1,
        // KekropPagingException) — the identical guard page(...) itself applies, so both entry
        // points
        // reject a bad argument the same way. The chain-state check above deliberately runs first.
        PageSpec spec = new PageSpec(pageNumber, size);
        return executor.fetchPage(entityClass, sortKeys, spec, where);
    }

    /**
     * Resolves {@code fieldName} to its physical column: the special key {@code "id"} always resolves
     * to the framework-owned surrogate id column ({@link BindSlot.Id#COLUMN_NAME}) without consulting
     * the registry — a user-declared attribute named {@code id} is itself a build error, so
     * {@code "id"} can never collide with a real registered field. Every other key is looked up in the
     * entity's field-to-column map, registered beside {@code TableMeta} in {@link EntityRegistry} — an
     * unknown key fails fast, naming every known key.
     */
    private @NotNull String resolveColumn(@NotNull String fieldName) {
        if ("id".equals(fieldName)) {
            return BindSlot.Id.COLUMN_NAME;
        }
        Map<String, String> fieldToColumn = EntityRegistry.fieldNamesOf(entityClass);
        String column = fieldToColumn.get(fieldName);
        if (column == null) {
            Set<String> known = new TreeSet<>(fieldToColumn.keySet());
            known.add("id");
            throw new KekropDatabaseException(
                    "Entity class '"
                            + entityClass.getName()
                            + "' has no sortable field named '"
                            + fieldName
                            + "'. Known sort keys: "
                            + known
                            + ".");
        }
        // A JSONB document has no meaningful order (DATABASE-QUERY-25): refused here, before any
        // SQL.
        for (AttributeMeta attribute : EntityRegistry.metaOf(entityClass).attributes()) {
            if (attribute.name().equals(column) && attribute.type() == ColumnType.BYTES) {
                throw new KekropDatabaseException(
                        "Entity class '"
                                + entityClass.getName()
                                + "', field '"
                                + fieldName
                                + "' is of type "
                                + "BYTES — sortedBy(...) has no meaningful order on a BYTES attribute.");
            }
            if (attribute.name().equals(column) && attribute.type() == ColumnType.JSONB) {
                throw new KekropDatabaseException(
                        "Entity class '"
                                + entityClass.getName()
                                + "', field '"
                                + fieldName
                                + "' is of type "
                                + "JSONB — sortedBy(...) has no meaningful order on a JSONB attribute.");
            }
        }
        return column;
    }
}
