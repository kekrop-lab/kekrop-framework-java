package org.kekrop.database.handler.changelog;

import org.jetbrains.annotations.NotNull;

/**
 * The build-time, {@code kekrop-database-core}-free mirror of
 * {@code org.kekrop.database.core.changelog.ChangeLogOperation} — parsed directly
 * from the Entry YAML syntax by {@link SchemaChangeLogParser}, never importing the runtime
 * type itself. {@link SchemaChangeLogCodegen} bakes each member into the equivalent
 * {@code new ChangeLogOperation.<Kind>(...)} expression by qualified name only. Field shapes mirror the
 * runtime sealed hierarchy exactly — see that type's own Javadoc for the "physical names" convention every
 * {@code table}/{@code column} here also follows, and for why {@link Fill} is sealed to exactly two shapes.
 */
sealed interface ChangeLogYamlOperation {

    record RenameColumn(@NotNull String table, @NotNull String from, @NotNull String to)
            implements ChangeLogYamlOperation {}

    record RenameTable(@NotNull String from, @NotNull String to)
            implements ChangeLogYamlOperation {}

    record DropColumn(@NotNull String table, @NotNull String column)
            implements ChangeLogYamlOperation {}

    record DropTable(@NotNull String table) implements ChangeLogYamlOperation {}

    /**
     * Mirrors {@code ChangeLogOperation.Fill}: a shared literal ({@link Constant}) or a fresh per-row
     * database-generated value ({@link RandomUuid}). {@link SchemaChangeLogParser} restricts
     * {@link Constant#value()} to the column's own Java type ({@code Long}, {@code Integer},
     * {@code Boolean}, {@code String} or {@code java.util.UUID}, facts {@code DATABASE-HANDLER-YAML-7},
     * {@code DATABASE-HANDLER-YAML-13}), so a build-time YAML author never bakes a value the column's
     * runtime type check would only reject later.
     */
    sealed interface Fill {

        /**
         * A shared literal for every existing row.
         *
         * @param value the constant in the Java type of its column's {@code ColumnType}: {@code Long} for
         *              {@code LONG}, {@code Integer} for {@code INT}, {@code Boolean} for {@code BOOL},
         *              {@code String} for {@code STRING} and {@code TEXT}, {@code java.util.UUID} for
         *              {@code UUID}; never {@code null}. The record does not check this: the parser
         *              guarantees it, and {@code SchemaChangeLogCodegen} throws {@code IllegalStateException}
         *              on any other type.
         */
        record Constant(@NotNull Object value) implements Fill {}

        /** A fresh database-generated UUID for each existing row; carries no state. */
        record RandomUuid() implements Fill {}
    }

    record AddColumn(@NotNull String table, @NotNull ColumnShape column, @NotNull Fill fill)
            implements ChangeLogYamlOperation {}

    /**
     * {@code column} MUST equal {@code to.name()} — enforced by {@link SchemaChangeLogParser}, which
     * resolves {@code to}'s own name from {@code column} rather than reading a separate {@code name} field
     * (mirroring the runtime {@code ChangeLogOperation.ChangeType}'s own compact-constructor check, which
     * this build-time mirror satisfies by construction rather than re-validating).
     */
    record ChangeType(
            @NotNull String table,
            @NotNull String column,
            @NotNull ColumnShape to,
            @NotNull String using)
            implements ChangeLogYamlOperation {}
}
