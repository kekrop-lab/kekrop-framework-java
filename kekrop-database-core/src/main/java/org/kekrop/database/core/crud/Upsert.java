package org.kekrop.database.core.crud;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.jetbrains.annotations.NotNull;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.KekropUpsert;
import org.kekrop.database.KekropUpsertOnConflict;
import org.kekrop.database.core.dialect.BindSlot;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.IndexMeta;
import org.kekrop.database.core.metadata.TableMeta;

/**
 * The core-side first upsert step: holds the validated candidate and turns the field names of {@link
 * #onConflict} into the physical key columns of one declared, non-partial unique index. Immutable.
 *
 * @param <T> the entity type
 */
final class Upsert<T extends KekropEntity> implements KekropUpsert<T> {

    private final @NotNull Class<T> entityClass;
    private final @NotNull CrudExecutor executor;
    private final @NotNull T candidate;

    private Upsert(
            @NotNull Class<T> entityClass, @NotNull CrudExecutor executor, @NotNull T candidate) {
        this.entityClass = entityClass;
        this.executor = executor;
        this.candidate = candidate;
    }

    /**
     * Starts an upsert of {@code candidate}.
     *
     * @throws KekropDatabaseException if {@code candidate} is {@code null} or already persisted
     */
    static <T extends KekropEntity> @NotNull Upsert<T> start(
            @NotNull Class<T> entityClass, @NotNull CrudExecutor executor, @NotNull T candidate) {
        Objects.requireNonNull(entityClass, "entityClass");
        Objects.requireNonNull(executor, "executor");
        // Not NPE: a null candidate is a contract violation of upsert(...) itself, reported like
        // the
        // persisted case so the caller sees one exception type for a bad candidate.
        //noinspection ConstantValue
        if (candidate == null) {
            throw new KekropDatabaseException(
                    "upsert(...) on entity class '"
                            + entityClass.getName()
                            + "' needs a candidate, got null.");
        }
        if (candidate.id() != null) {
            throw new KekropDatabaseException(
                    "upsert(...) on entity class '"
                            + entityClass.getName()
                            + "' needs a candidate that is not "
                            + "persisted, but its id() is "
                            + candidate.id()
                            + ".");
        }
        return new Upsert<>(entityClass, executor, candidate);
    }

    @Override
    public @NotNull KekropUpsertOnConflict<T> onConflict(@NotNull String @NotNull ... fields) {
        Objects.requireNonNull(fields, "fields");
        if (fields.length == 0) {
            throw new KekropDatabaseException(
                    "onConflict(...) on entity class '"
                            + entityClass.getName()
                            + "' needs at least one field. "
                            + eligibleIndexesMessage());
        }
        Map<String, String> fieldToColumn = EntityRegistry.fieldNamesOf(entityClass);
        Set<String> columns = new LinkedHashSet<>();
        for (String field : fields) {
            Objects.requireNonNull(field, "fields must not contain null");
            String column =
                    BindSlot.Id.COLUMN_NAME.equals(field)
                            ? BindSlot.Id.COLUMN_NAME
                            : fieldToColumn.get(field);
            if (column == null) {
                throw new KekropDatabaseException(
                        "Entity class '"
                                + entityClass.getName()
                                + "' has no field named '"
                                + field
                                + "' usable in onConflict(...). Known fields: "
                                + new TreeSet<>(fieldToColumn.keySet())
                                + ". "
                                + eligibleIndexesMessage());
            }
            columns.add(column);
        }
        TableMeta meta = EntityRegistry.metaOf(entityClass);
        for (IndexMeta index : meta.indexes()) {
            if (isEligible(index) && Set.copyOf(index.columns()).equals(columns)) {
                // The index's own column order, so ON CONFLICT (...) reads like the declaration.
                return new UpsertOnConflict<>(entityClass, executor, candidate, index.columns());
            }
        }
        throw new KekropDatabaseException(
                "onConflict("
                        + String.join(", ", fields)
                        + ") on entity class '"
                        + entityClass.getName()
                        + "' does not match the columns of a declared unique index without a where "
                        + "predicate (a non-unique or partial index is not accepted). "
                        + eligibleIndexesMessage());
    }

    private static boolean isEligible(@NotNull IndexMeta index) {
        return index.unique() && index.where().isEmpty();
    }

    private @NotNull String eligibleIndexesMessage() {
        TableMeta meta = EntityRegistry.metaOf(entityClass);
        Map<String, String> columnToField = new TreeMap<>();
        for (Map.Entry<String, String> entry :
                EntityRegistry.fieldNamesOf(entityClass).entrySet()) {
            columnToField.put(entry.getValue(), entry.getKey());
        }
        List<String> eligible = new ArrayList<>();
        for (IndexMeta index : meta.indexes()) {
            if (isEligible(index)) {
                eligible.add(
                        index.columns().stream()
                                .map(column -> columnToField.getOrDefault(column, column))
                                .toList()
                                .toString());
            }
        }
        return eligible.isEmpty()
                ? "The entity declares no unique index without a where predicate."
                : "Eligible unique indexes (by field): " + String.join(", ", eligible) + ".";
    }
}
