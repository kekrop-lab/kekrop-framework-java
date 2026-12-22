package org.kekrop.database.handler.changelog;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.ColumnType;

/**
 * A resolved column shape parsed from the Entry YAML syntax's own {@code column}/{@code to}/{@code affects}
 * sub-mapping — the build-time, {@code kekrop-database-core}-free mirror of
 * {@code org.kekrop.database.core.metadata.AttributeMeta}'s own type/length/precision/scale/notNull fields.
 * {@link SchemaChangeLogCodegen} bakes one of these into a {@code new AttributeMeta(...)} expression by
 * qualified name only (no main-sources dependency on {@code kekrop-database-core}) — this record never
 * imports {@code AttributeMeta} itself. {@link ColumnType} itself is a safe import: it lives in
 * {@code kekrop-database}, the light api module this handler already compile-depends on (only forbids
 * {@code kekrop-database-core}, the runtime module).
 * <p>
 * {@code length}/{@code precision}/{@code scale} are ALWAYS resolved by the time a {@link ColumnShape} is
 * built — never "unspecified" (mirroring {@code AttributeMeta}'s own "resolved values only" contract):
 * {@code -1} means only "inapplicable to {@link #type}" ({@link ColumnType.ParameterKind#NONE}); a
 * length/precision/scale genuinely left out of the YAML is resolved to {@link ColumnType}'s own framework
 * default at parse time ({@link SchemaChangeLogParser}), never carried here as "not yet decided".
 * <p>
 * <b>{@code public}.</b> {@code org.kekrop.database.handler.TableHandler}
 * — a different package — accumulates the CURRENT MODEL's own per-entity column shapes into this exact
 * type across its {@code handle} calls, so {@link ForgottenEntryOracle} can diff "what the model says"
 * against "what an entry declares" using ONE shared currency rather than a second, drifting mirror record.
 * This module never ships into the app runtime (build-time only), so widening this record's visibility
 * carries none of the app-facing API-surface concern a runtime module's own public type would.
 *
 * @param name      the column's physical name (§ "Physical names": the table-name prefix
 *                  included, no prefix added or stripped by this framework when reading an entry)
 * @param type      the closed logical type
 * @param length    the resolved {@code length} parameter, or {@code -1} if {@link #type} does not accept
 *                  one
 * @param precision the resolved {@code precision} parameter, or {@code -1} if {@link #type} does not
 *                  accept one
 * @param scale     the resolved {@code scale} parameter, or {@code -1} if {@link #type} does not accept
 *                  one
 * @param notNull   whether this column rejects {@code null}
 * @param collation the declared database collation name ({@code DATABASE-HANDLER-YAML-6}), or {@code null}
 *                  when none is declared; never empty — an empty or blank YAML value is read as none
 *                  ({@code DATABASE-HANDLER-YAML-12}, mirroring {@code AttributeMeta#collation()})
 */
public record ColumnShape(
        @NotNull String name,
        @NotNull ColumnType type,
        int length,
        int precision,
        int scale,
        boolean notNull,
        @Nullable String collation) {

    /**
     * A shape with no declared collation — the shape every column had before a collation could be
     * declared.
     *
     * @param name      the column's physical name
     * @param type      the closed logical type
     * @param length    the resolved length, or {@code -1}
     * @param precision the resolved precision, or {@code -1}
     * @param scale     the resolved scale, or {@code -1}
     * @param notNull   whether this column rejects {@code null}
     */
    public ColumnShape(
            @NotNull String name,
            @NotNull ColumnType type,
            int length,
            int precision,
            int scale,
            boolean notNull) {
        this(name, type, length, precision, scale, notNull, null);
    }

    /**
     * Rejects an empty collation at construction, so "none declared" has exactly one representation
     * ({@code null}) and the oracle's equality never splits on {@code ""} versus {@code null}.
     *
     * @throws IllegalArgumentException if {@code collation} is empty; a parser reads an empty or blank
     *                                  YAML value as none before it gets here
     *                                  ({@code DATABASE-HANDLER-YAML-12})
     */
    public ColumnShape {
        if (collation != null && collation.isEmpty()) {
            throw new IllegalArgumentException(
                    "ColumnShape '"
                            + name
                            + "': an empty collation is not a collation — none declared is null"
                            + " (DATABASE-HANDLER-YAML-6)");
        }
    }
}
