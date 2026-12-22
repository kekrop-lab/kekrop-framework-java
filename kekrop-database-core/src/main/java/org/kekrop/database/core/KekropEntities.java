package org.kekrop.database.core;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.core.crud.CrudExecutor;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.TableMeta;

/**
 * Entity-level utilities that need no more than the pieces the runtime already carries ({@code
 * DATABASE-CORE-HOOKS-9}): {@link EntityAccess#attributeValue} for values and the entity's {@link
 * TableMeta} (registered alongside it in {@link EntityRegistry}) for the attribute-name set.
 *
 * <p>Not instantiable — every member is static.
 */
public final class KekropEntities {

    /**
     * The implicit, framework-owned optimistic-locking version column's fixed logical/column name —
     * the same literal {@code "version"} {@link CrudExecutor} special-cases for the identical reason.
     * Duplicated rather than shared: it is a single framework-baked literal that needs no shared
     * constant to stay in sync.
     */
    private static final String VERSION_ATTRIBUTE_NAME = "version";

    private KekropEntities() {}

    /**
     * The logical attribute names whose value differs between {@code old} and {@code current}, compared
     * one attribute at a time via {@link EntityAccess#attributeValue} and {@link Objects#deepEquals}, so a
     * {@code BYTES} value is compared by content ({@code Arrays.equals} semantics), never by array
     * identity ({@code DATABASE-CORE-HOOKS-9}). Typical caller: a {@code @BeforeUpdate} hook body, which
     * receives its last-synchronized snapshot as its single parameter and can pass it here alongside
     * {@code this}.
     *
     * <p><b>The implicit {@code "version"} column is never reported.</b> Unlike every other entry
     * of {@link TableMeta#attributes()}, it is framework-owned bookkeeping the consumer never declared and
     * cannot set. {@link CrudExecutor#save} changes it on every UPDATE, so reporting it would make every
     * {@code @BeforeUpdate} hook see it as changed on every save.
     *
     * @param <T>     the entity type
     * @param old     the earlier state to compare from (e.g. a hook's own snapshot parameter)
     * @param current the later state to compare to (e.g. {@code this}, inside a hook body)
     * @return an unmodifiable set of attribute names whose value differs, in {@link TableMeta#attributes()}
     *         order, never including the implicit {@code "version"} column; empty if nothing else differs
     * @throws KekropDatabaseException if {@code old} and {@code current} are not the same concrete entity
     *                                  class, addressed by naming both classes
     * @throws NullPointerException     if {@code old} or {@code current} is {@code null}
     */
    public static <T extends KekropEntity> @NotNull Set<@NotNull String> changedAttributes(
            @NotNull T old, @NotNull T current) {
        Objects.requireNonNull(old, "old");
        Objects.requireNonNull(current, "current");

        if (old.getClass() != current.getClass()) {
            throw new KekropDatabaseException(
                    "KekropEntities.changedAttributes() requires both arguments to be the same concrete "
                            + "entity class, but got '"
                            + old.getClass().getName()
                            + "' and '"
                            + current.getClass().getName()
                            + "'.");
        }

        @SuppressWarnings(
                "unchecked") // just verified above: old and current share the same runtime class
        Class<T> entityClass = (Class<T>) old.getClass();
        TableMeta meta = EntityRegistry.metaOf(entityClass);
        EntityAccess<T> access = EntityRegistry.accessOf(entityClass);

        Set<String> changed = new LinkedHashSet<>();
        for (AttributeMeta attribute : meta.attributes()) {
            String name = attribute.name();
            if (VERSION_ATTRIBUTE_NAME.equals(name)) {
                // Framework-owned bookkeeping column — see the method Javadoc.
                continue;
            }
            // deepEquals: a BYTES value is compared by content (Arrays.equals semantics), never by
            // array identity (DATABASE-CORE-HOOKS-9); for every other value it is Objects.equals.
            if (!Objects.deepEquals(
                    access.attributeValue(old, name), access.attributeValue(current, name))) {
                changed.add(name);
            }
        }
        return Collections.unmodifiableSet(changed);
    }
}
