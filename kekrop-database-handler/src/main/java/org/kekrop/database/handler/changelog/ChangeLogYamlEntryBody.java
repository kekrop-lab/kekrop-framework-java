package org.kekrop.database.handler.changelog;

import org.jetbrains.annotations.NotNull;

/**
 * The build-time, {@code kekrop-database-core}-free mirror of the two entry kinds
 * {@code org.kekrop.database.core.changelog.ChangeLogEntry} carries a build-time YAML parse can produce:
 * a declarative operation, or a Java-class entry's own
 * {@code class} + {@code affects} declaration. {@link SchemaChangeLogCodegen} bakes each into the matching
 * {@code ChangeLogEntry.Declarative}/{@code ChangeLogEntry.JavaClassEntry} constructor call.
 */
sealed interface ChangeLogYamlEntryBody {

    record Declarative(@NotNull ChangeLogYamlOperation operation)
            implements ChangeLogYamlEntryBody {}

    /**
     * @param className the {@code SchemaChange} implementation's fully-qualified name (the entry's own
     *                  {@code class} field)
     * @param table     the physical table {@code affects} names
     * @param affects   the resolved {@code affects} column shape — its {@link ColumnShape#name()} always
     *                  equals {@code column} in the YAML's own {@code affects} mapping (enforced by
     *                  {@link SchemaChangeLogParser}, mirroring the runtime {@code AffectedColumn}'s own
     *                  compact-constructor check)
     */
    record JavaClass(@NotNull String className, @NotNull String table, @NotNull ColumnShape affects)
            implements ChangeLogYamlEntryBody {}
}
