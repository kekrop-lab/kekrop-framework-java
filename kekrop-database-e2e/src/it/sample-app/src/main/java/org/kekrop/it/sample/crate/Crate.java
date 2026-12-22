package org.kekrop.it.sample.crate;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * (e2e for; migrated for per-entity registrar
 * rework): a **package-private** {@code @Table} entity, deliberately living in its OWN sub-package
 * rather than in {@code org.kekrop.it.sample} — every other fixture entity in this sandbox lives there.
 * The separate package is the point: it reproduces the reported consumer layout (a per-concept package
 * whose entity is deliberately not visible outside it) instead of a case the registrar could satisfy by
 * accident by sharing a package with the framework-generated {@code CrateKekropRegistrar}/{@code
 * CrateKekropAccess} shell.
 *
 * <p>Before the (then module-wide, fixed-name) generated registrar reached an entity's {@link
 * Class} through a class literal ({@code Crate.class}) emitted directly into the registrar's own body —
 * a class literal to a package-private type from a DIFFERENT package fails to link ({@code
 * IllegalAccessError}) the moment the registrar is loaded. routed that reach through the
 * co-located, package-visible {@code CrateKekropAccess} shell instead. Since the
 * generated registrar is per-entity — {@code CrateKekropRegistrar}, discovered via {@code ServiceLoader}
 * (Part A) through the {@code META-INF/services} resource the plugin now emits (Part C) — and lives in
 * the SAME package as the entity it registers, the same convention the shell already followed; the
 * per-entity registrar therefore builds its own {@code Crate.class} literal directly (no shell
 * indirection needed any more), and it links precisely because the literal and the entity now always sit
 * in the same package regardless of the entity's own visibility — the identical guarantee provided,
 * reached a different way.
 */
@Table
class Crate implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 100, notNull = true)
    private String label;

    @Attribute(type = ColumnType.INT, notNull = true)
    private Integer capacity;

    /**
     * The no-arg constructor {@code kekropFromRow} instantiates through when hydrating a
     * row read back from the database.
     */
    Crate() {
    }

    Crate(@NotNull String label, @NotNull Integer capacity) {
        this.label = label;
        this.capacity = capacity;
    }

    @Nullable String getLabel() {
        return label;
    }

    void setLabel(@Nullable String label) {
        this.label = label;
    }

    @Nullable Integer getCapacity() {
        return capacity;
    }

    void setCapacity(@Nullable Integer capacity) {
        this.capacity = capacity;
    }
}
