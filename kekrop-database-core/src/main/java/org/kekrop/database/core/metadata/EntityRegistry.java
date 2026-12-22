package org.kekrop.database.core.metadata;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.NotNull;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropEntity;

/**
 * The core-owned static registry of every entity class the kekrop build has processed ({@code
 * DATABASE-CORE-REGISTRY-1}): {@link Class} → {@link TableMeta}, plus {@link Class}
 * → {@link EntityAccess}, plus {@link Class} → its field-to-column map.
 *
 * <p><b>Filled by generated code, not by hand.</b> The runtime never reads annotations (retention
 * {@code CLASS}); a dedicated generated registrar class calls {@link #register(Class, TableMeta)}
 * and {@link #registerAccess(Class, EntityAccess)} once per entity, enumerated eagerly rather than left
 * to lazy class loading — lazy loading would leave schema reconciliation blind to entities nobody has
 * touched yet. This class is only the door that registrar walks through.
 *
 * <p><b>Independent doors, not one combined call.</b> {@link #register}/{@link #registerAccess}/{@link
 * #registerFieldNames} are separate calls (mirrored by separate {@link #metaOf}/{@link #accessOf}/{@link
 * #fieldNamesOf} lookups) rather than one combined registration, so adding a door leaves every
 * existing signature and caller untouched.
 *
 * <p><b>The field-to-column map lives here, deliberately NOT inside {@link AttributeMeta}.
 * </b> {@link AttributeMeta} is the shared desired/actual schema shape: dialect
 * introspection produces it too, and introspection has no Java field names to fill in. A Java field name
 * component on that record would therefore break the reconciler's equality-based diff (an introspected
 * {@code AttributeMeta} could never equal its desired counterpart). The field-to-column map is instead a
 * standalone per-entity map, registered beside {@link TableMeta}, a third independent door beside {@link
 * #register} and {@link #registerAccess}.
 *
 * <p><b>Static, process-wide state, thread-safe.</b> Backed by {@link ConcurrentHashMap}s; concurrent
 * registration calls for distinct classes never interfere with each other, and a duplicate registration
 * of the same class on any door always fails fast rather than silently overwriting.
 *
 * <p>Not instantiable — every member is static.
 */
public final class EntityRegistry {

    private static final Map<Class<? extends KekropEntity>, TableMeta> REGISTRY =
            new ConcurrentHashMap<>();
    private static final Map<Class<? extends KekropEntity>, EntityAccess<?>> ACCESS_REGISTRY =
            new ConcurrentHashMap<>();
    private static final Map<Class<? extends KekropEntity>, Map<String, String>>
            FIELD_NAME_REGISTRY = new ConcurrentHashMap<>();

    private EntityRegistry() {}

    /**
     * Registers {@code entityClass}'s resolved {@link TableMeta}, called by the generated registrar
     * once per processed entity class.
     *
     * @param entityClass the entity class being registered
     * @param meta        its resolved table metadata
     * @throws KekropDatabaseException if {@code entityClass} is already registered
     * @throws NullPointerException    if {@code entityClass} or {@code meta} is {@code null}
     */
    public static void register(
            @NotNull Class<? extends KekropEntity> entityClass, @NotNull TableMeta meta) {
        Objects.requireNonNull(entityClass, "entityClass");
        Objects.requireNonNull(meta, "meta");

        TableMeta previous = REGISTRY.putIfAbsent(entityClass, meta);
        if (previous != null) {
            throw new KekropDatabaseException(
                    "Entity class '"
                            + entityClass.getName()
                            + "' is already registered in "
                            + "EntityRegistry: duplicate registration (was the generated registrar "
                            + "invoked twice, or the class registered by hand as well as by codegen?)");
        }
    }

    /**
     * The resolved {@link TableMeta} for {@code entityClass}.
     *
     * @param entityClass the entity class to look up
     * @return the entity's table metadata, never {@code null}
     * @throws KekropDatabaseException if {@code entityClass} is not a registered entity — never an NPE
     *                                 (fail-fast stance)
     * @throws NullPointerException    if {@code entityClass} itself is {@code null}
     */
    public static @NotNull TableMeta metaOf(@NotNull Class<? extends KekropEntity> entityClass) {
        Objects.requireNonNull(entityClass, "entityClass");

        TableMeta meta = REGISTRY.get(entityClass);
        if (meta == null) {
            throw new KekropDatabaseException(
                    "Entity class '"
                            + entityClass.getName()
                            + "' is not a registered entity — not "
                            + "processed by the kekrop build? Ensure the kekrop-database-handler runs "
                            + "over this class during compilation.");
        }
        return meta;
    }

    /**
     * An unmodifiable snapshot of every {@link TableMeta} currently registered, for reconciliation.
     * A snapshot, not a live view: later registrations are not reflected in a list already returned.
     *
     * @return every currently registered entity's table metadata
     */
    public static @NotNull List<@NotNull TableMeta> all() {
        return List.copyOf(REGISTRY.values());
    }

    /**
     * Registers {@code entityClass}'s {@link EntityAccess}, called by the generated
     * registrar once per processed entity class, alongside {@link
     * #register(Class, TableMeta)}.
     *
     * @param <T>         the entity type
     * @param entityClass the entity class being registered
     * @param access      its {@link EntityAccess} implementation
     * @throws KekropDatabaseException if {@code entityClass} already has an {@link EntityAccess}
     *                                 registered
     * @throws NullPointerException    if {@code entityClass} or {@code access} is {@code null}
     */
    public static <T extends KekropEntity> void registerAccess(
            @NotNull Class<T> entityClass, @NotNull EntityAccess<T> access) {
        Objects.requireNonNull(entityClass, "entityClass");
        Objects.requireNonNull(access, "access");

        EntityAccess<?> previous = ACCESS_REGISTRY.putIfAbsent(entityClass, access);
        if (previous != null) {
            throw new KekropDatabaseException(
                    "Entity class '"
                            + entityClass.getName()
                            + "' already has an EntityAccess registered "
                            + "in EntityRegistry: duplicate registration (was the generated registrar "
                            + "invoked twice, or the class registered by hand as well as by codegen?)");
        }
    }

    /**
     * The {@link EntityAccess} registered for {@code entityClass}.
     *
     * @param <T>         the entity type
     * @param entityClass the entity class to look up
     * @return the entity's {@link EntityAccess}, never {@code null}
     * @throws KekropDatabaseException if {@code entityClass} has no {@link EntityAccess} registered —
     *                                 never an NPE (fail-fast stance)
     * @throws NullPointerException    if {@code entityClass} itself is {@code null}
     */
    @SuppressWarnings("unchecked")
    public static <T extends KekropEntity> @NotNull EntityAccess<T> accessOf(
            @NotNull Class<T> entityClass) {
        Objects.requireNonNull(entityClass, "entityClass");

        EntityAccess<?> access = ACCESS_REGISTRY.get(entityClass);
        if (access == null) {
            throw new KekropDatabaseException(
                    "Entity class '"
                            + entityClass.getName()
                            + "' has no EntityAccess registered in "
                            + "EntityRegistry — not processed by the kekrop build? Ensure the "
                            + "kekrop-database-handler runs over this class during compilation.");
        }
        return (EntityAccess<T>) access;
    }

    /**
     * Registers {@code entityClass}'s Java-field-name → physical-column-name map, called
     * by the generated registrar once per processed entity class, alongside
     * {@link #register(Class, TableMeta)}. The special sort key {@code "id"} is never a member of this
     * map — it is a framework-owned key every entity supports uniformly (resolved by the read-chain
     * implementation without consulting this registry at all), and a user-declared attribute named
     * {@code id} is itself a build error, so {@code "id"} can never collide with a genuine entry
     * here.
     *
     * @param entityClass   the entity class being registered
     * @param fieldToColumn the entity's Java field name → column name map, stored as an immutable copy
     *                      (may be empty, for an entity with no {@code @Attribute} fields)
     * @throws KekropDatabaseException if {@code entityClass} already has a field-name map registered
     * @throws NullPointerException    if {@code entityClass} or {@code fieldToColumn} is {@code null},
     *                                 or if {@code fieldToColumn} holds a {@code null} key or value
     */
    public static void registerFieldNames(
            @NotNull Class<? extends KekropEntity> entityClass,
            @NotNull Map<@NotNull String, @NotNull String> fieldToColumn) {
        Objects.requireNonNull(entityClass, "entityClass");
        Objects.requireNonNull(fieldToColumn, "fieldToColumn");

        // Map.copyOf() throws NullPointerException on a null key/value, giving per-entry
        // null-safety for
        // free alongside the defensive copy (precedent: TableMeta's List.copyOf() of its own
        // components).
        Map<String, String> previous =
                FIELD_NAME_REGISTRY.putIfAbsent(entityClass, Map.copyOf(fieldToColumn));
        if (previous != null) {
            throw new KekropDatabaseException(
                    "Entity class '"
                            + entityClass.getName()
                            + "' already has a field-name map registered "
                            + "in EntityRegistry: duplicate registration (was the generated registrar "
                            + "invoked twice, or the class registered by hand as well as by codegen?)");
        }
    }

    /**
     * The Java-field-name → physical-column-name map registered for {@code entityClass}.
     *
     * @param entityClass the entity class to look up
     * @return the entity's field-to-column map, never {@code null} (may be empty)
     * @throws KekropDatabaseException if {@code entityClass} has no field-name map registered — never an
     *                                 NPE (fail-fast stance)
     * @throws NullPointerException    if {@code entityClass} itself is {@code null}
     */
    public static @NotNull Map<@NotNull String, @NotNull String> fieldNamesOf(
            @NotNull Class<? extends KekropEntity> entityClass) {
        Objects.requireNonNull(entityClass, "entityClass");

        Map<String, String> fieldToColumn = FIELD_NAME_REGISTRY.get(entityClass);
        if (fieldToColumn == null) {
            throw new KekropDatabaseException(
                    "Entity class '"
                            + entityClass.getName()
                            + "' has no field-name map registered in "
                            + "EntityRegistry — not processed by the kekrop build? Ensure the "
                            + "kekrop-database-handler runs over this class during compilation.");
        }
        return fieldToColumn;
    }

    /**
     * Clears every registry. Package-private: a test-visible reset hook only, since the registries are
     * static, process-wide state that would otherwise leak between test classes.
     */
    static void reset() {
        REGISTRY.clear();
        ACCESS_REGISTRY.clear();
        FIELD_NAME_REGISTRY.clear();
    }
}
