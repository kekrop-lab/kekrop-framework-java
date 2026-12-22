package org.kekrop.database.handler.changelog;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The DAG- and history-level validations for one already-{@link SchemaChangeLogParser}-parsed database
 * — checks that need more than one file's own content, run after every file in the
 * database's tree parsed cleanly:
 * <ul>
 *   <li>{@code after} naming a missing release;</li>
 *   <li>a cycle in {@code after};</li>
 *   <li>a reference to a table/column that does not exist AT THAT POINT OF HISTORY.</li>
 * </ul>
 * <p>
 * <p>Existence check: {@code DATABASE-HANDLER-CHANGELOG-6}.
 * <p>
 * <p>Known limitation: {@code DATABASE-HANDLER-CHANGELOG-7}.
 */
final class SchemaChangeLogValidator {

    private SchemaChangeLogValidator() {}

    /**
     * Validates one already-parsed database, appending every violation found to {@code violations}.
     *
     * @param database   the parsed database, never {@code null}
     * @param violations the shared, run-wide violation collector, never {@code null}
     */
    static void validate(
            @NotNull ChangeLogYamlDatabase database, @NotNull List<String> violations) {
        Map<String, ChangeLogYamlRelease> byId = new LinkedHashMap<>();
        for (ChangeLogYamlRelease release : database.releases()) {
            byId.put(release.id(), release);
        }

        validateAfterReferences(database, byId, violations);
        detectCycle(database, byId, violations);
        validateExistence(database, byId, violations);
    }

    private static void validateAfterReferences(
            @NotNull ChangeLogYamlDatabase database,
            @NotNull Map<String, ChangeLogYamlRelease> byId,
            @NotNull List<String> violations) {
        for (ChangeLogYamlRelease release : database.releases()) {
            for (String parent : release.after()) {
                if (!byId.containsKey(parent)) {
                    violations.add(
                            "database '"
                                    + database.name()
                                    + "', release '"
                                    + release.id()
                                    + "': after names unknown release '"
                                    + parent
                                    + "'");
                }
            }
        }
    }

    private static void detectCycle(
            @NotNull ChangeLogYamlDatabase database,
            @NotNull Map<String, ChangeLogYamlRelease> byId,
            @NotNull List<String> violations) {
        Set<String> visited = new HashSet<>();
        Set<String> inStack = new LinkedHashSet<>();
        for (String id : byId.keySet()) {
            if (visited.contains(id)) {
                continue;
            }
            List<String> cycle = findCycle(id, byId, visited, inStack);
            if (cycle != null) {
                violations.add(
                        "database '"
                                + database.name()
                                + "': cycle in 'after': "
                                + String.join(" -> ", trimToActualCycle(cycle)));
                return; // one cycle reported is enough — further DFS could report overlapping,
                // confusing cycles.
            }
        }
    }

    /**
     * Trims a DFS-discovered path down to the actual cycle.
     * {@link #findCycle} prepends every
     * frame it unwinds through, including a non-cyclic PREFIX that merely reaches the cycle without being
     * part of it (e.g. {@code A -> B -> C -> B} for the graph {@code A.after=[B], B.after=[C],
     * C.after=[B]}, where {@code A} itself never repeats) — the repeated CLOSING id is always the path's
     * own last element, so the real cycle is the suffix starting at that id's FIRST occurrence.
     */
    @NotNull
    private static List<String> trimToActualCycle(@NotNull List<String> path) {
        String closingId = path.getLast();
        int firstOccurrence = path.indexOf(closingId);
        return path.subList(firstOccurrence, path.size());
    }

    @Nullable
    private static List<String> findCycle(
            @NotNull String id,
            @NotNull Map<String, ChangeLogYamlRelease> byId,
            @NotNull Set<String> visited,
            @NotNull Set<String> inStack) {
        if (inStack.contains(id)) {
            List<String> closing = new ArrayList<>();
            closing.add(id);
            return closing;
        }
        if (visited.contains(id)) {
            return null;
        }
        inStack.add(id);
        ChangeLogYamlRelease release = byId.get(id);
        if (release != null) {
            // A null release here means an unresolved 'after' target — already reported separately
            // by
            // validateAfterReferences; never walked further, so it can never itself contribute to a
            // cycle.
            for (String parent : release.after()) {
                List<String> found = findCycle(parent, byId, visited, inStack);
                if (found != null) {
                    found.addFirst(id);
                    return found;
                }
            }
        }
        inStack.remove(id);
        visited.add(id);
        return null;
    }

    private static void validateExistence(
            @NotNull ChangeLogYamlDatabase database,
            @NotNull Map<String, ChangeLogYamlRelease> byId,
            @NotNull List<String> violations) {
        for (ChangeLogYamlRelease release : database.releases()) {
            String scopeLabel = "release '" + release.id() + "'";
            Map<String, Set<String>> starting = startingSnapshotFor(release.after(), byId);
            if (starting == null) {
                applyEntriesPermissively(release.entries());
            } else {
                applyEntriesSequentially(
                        database.name(), scopeLabel, release.entries(), starting, violations);
            }
        }

        List<String> heads = database.heads();
        Map<String, Set<String>> currentStarting = startingSnapshotFor(heads, byId);
        if (currentStarting == null) {
            applyEntriesPermissively(database.current());
        } else {
            applyEntriesSequentially(
                    database.name(),
                    "current.yaml",
                    database.current(),
                    currentStarting,
                    violations);
        }
    }

    /**
     * Merges the DECLARED {@code snapshot} of every resolvable id in {@code parentIds} — never a
     * recomputation, see this class's own Javadoc — or {@code null} when there is no real information to
     * consult at all: {@code parentIds} is empty (a root release, or {@code current.yaml} with no release
     * yet), or every named id is itself unresolved (already reported by {@link #validateAfterReferences}).
     */
    @Nullable
    private static Map<String, Set<String>> startingSnapshotFor(
            @NotNull List<String> parentIds, @NotNull Map<String, ChangeLogYamlRelease> byId) {
        if (parentIds.isEmpty()) {
            return null;
        }
        Map<String, Set<String>> merged = new LinkedHashMap<>();
        boolean anyResolved = false;
        for (String parentId : parentIds) {
            ChangeLogYamlRelease parent = byId.get(parentId);
            if (parent == null) {
                continue; // unresolved — already reported.
            }
            anyResolved = true;
            for (Map.Entry<String, SnapshotTable> entry : parent.snapshot().entrySet()) {
                Set<String> columnNames = columnNamesOf(entry.getValue());
                merged.merge(
                        entry.getKey(),
                        columnNames,
                        (existing, added) -> {
                            Set<String> union = new LinkedHashSet<>(existing);
                            union.addAll(added);
                            return union;
                        });
            }
        }
        return anyResolved ? merged : null;
    }

    /**
     * Extracts a {@link SnapshotTable}'s own column NAMES (the
     * snapshot's value type widened to carry full column shapes) — this class's own existence-check
     * simulation only ever needs existence, never a column's type/length/precision/scale/notNull.
     */
    @NotNull
    private static Set<String> columnNamesOf(@NotNull SnapshotTable table) {
        Set<String> names = new LinkedHashSet<>();
        for (ColumnShape column : table.columns()) {
            names.add(column.name());
        }
        return names;
    }

    /**
     * Applies {@code entries} against a schema with NO known starting point — lazily creating a table/
     * column the first time it is mentioned, rather than flagging it as missing (this class's own "Known
     * limitation" Javadoc). No violation is ever reported here: a permissive walk has nothing trustworthy
     * to check against, not even for an apparent "duplicate" add-column (a table's own pre-existing column
     * set, before this change log's history began, is exactly the information this walk lacks).
     */
    private static void applyEntriesPermissively(@NotNull List<ChangeLogYamlEntry> entries) {
        Map<String, Set<String>> schema = new LinkedHashMap<>();
        for (ChangeLogYamlEntry entry : entries) {
            if (entry.body()
                    instanceof
                    ChangeLogYamlEntryBody.Declarative(ChangeLogYamlOperation operation)) {
                applyOperationPermissively(operation, schema);
            }
            // A JavaClass entry has no column-SET effect to simulate (only a column's type
            // changes).
        }
    }

    private static void applyOperationPermissively(
            @NotNull ChangeLogYamlOperation operation, @NotNull Map<String, Set<String>> schema) {
        switch (operation) {
            case ChangeLogYamlOperation.RenameColumn renameColumn -> {
                Set<String> columns =
                        schema.computeIfAbsent(renameColumn.table(), t -> new LinkedHashSet<>());
                columns.remove(renameColumn.from());
                columns.add(renameColumn.to());
            }
            case ChangeLogYamlOperation.RenameTable renameTable -> {
                Set<String> columns = schema.remove(renameTable.from());
                schema.put(renameTable.to(), columns == null ? new LinkedHashSet<>() : columns);
            }
            case ChangeLogYamlOperation.DropColumn dropColumn -> {
                Set<String> columns = schema.get(dropColumn.table());
                if (columns != null) {
                    columns.remove(dropColumn.column());
                }
            }
            case ChangeLogYamlOperation.DropTable dropTable -> schema.remove(dropTable.table());
            case ChangeLogYamlOperation.AddColumn addColumn ->
                    schema.computeIfAbsent(addColumn.table(), t -> new LinkedHashSet<>())
                            .add(addColumn.column().name());
            case ChangeLogYamlOperation.ChangeType ignored -> {
                // A type change never alters the column SET.
            }
        }
    }

    /**
     * Applies {@code entries} sequentially against {@code startingSnapshot} (a copy is mutated, the input
     * is left untouched), validating each operation's own table/column references as it goes — the
     * "at that point of history" check, backed by real, trusted, complete information (this class's own
     * Javadoc).
     */
    private static void applyEntriesSequentially(
            @NotNull String dbName,
            @NotNull String scopeLabel,
            @NotNull List<ChangeLogYamlEntry> entries,
            @NotNull Map<String, Set<String>> startingSnapshot,
            @NotNull List<String> violations) {
        Map<String, Set<String>> schema = new LinkedHashMap<>();
        for (Map.Entry<String, Set<String>> entry : startingSnapshot.entrySet()) {
            schema.put(entry.getKey(), new LinkedHashSet<>(entry.getValue()));
        }
        for (ChangeLogYamlEntry entry : entries) {
            String context =
                    "database '" + dbName + "', " + scopeLabel + ", entry '" + entry.id() + "'";
            applyEntry(entry, schema, context, violations);
        }
    }

    private static void applyEntry(
            @NotNull ChangeLogYamlEntry entry,
            @NotNull Map<String, Set<String>> schema,
            @NotNull String context,
            @NotNull List<String> violations) {
        switch (entry.body()) {
            case ChangeLogYamlEntryBody.Declarative declarative ->
                    applyOperation(declarative.operation(), schema, context, violations);
            case ChangeLogYamlEntryBody.JavaClass javaClass ->
                    // A Java-class entry's own conversion never changes the COLUMN SET (only a
                    // column's
                    // type) — only existence is checked, no schema mutation follows.
                    requireColumnExists(
                            schema,
                            javaClass.table(),
                            javaClass.affects().name(),
                            context,
                            violations);
        }
    }

    private static void applyOperation(
            @NotNull ChangeLogYamlOperation operation,
            @NotNull Map<String, Set<String>> schema,
            @NotNull String context,
            @NotNull List<String> violations) {
        switch (operation) {
            case ChangeLogYamlOperation.RenameColumn renameColumn -> {
                if (requireColumnExists(
                        schema, renameColumn.table(), renameColumn.from(), context, violations)) {
                    Set<String> columns = schema.get(renameColumn.table());
                    // A rename onto an already-existing column name silently collapsed
                    // two distinct columns into one Set entry — checked BEFORE mutating, the same
                    // "already exists at this point of history" wording add-column's own duplicate
                    // check
                    // already uses, so a real database's own duplicate-physical-column-name
                    // rejection is
                    // caught here at build time instead of only failing (or worse, silently
                    // succeeding)
                    // once the write side actually runs the rename.
                    if (columns.contains(renameColumn.to())) {
                        violations.add(
                                context
                                        + ": rename-column '"
                                        + renameColumn.from()
                                        + "' to '"
                                        + renameColumn.to()
                                        + "' on table '"
                                        + renameColumn.table()
                                        + "': column '"
                                        + renameColumn.to()
                                        + "' already exists at this point of history");
                    } else {
                        columns.remove(renameColumn.from());
                        columns.add(renameColumn.to());
                    }
                }
            }
            case ChangeLogYamlOperation.RenameTable renameTable -> {
                if (requireTableExists(schema, renameTable.from(), context, violations)) {
                    // A rename onto an already-existing table name silently OVERWROTE the
                    // target table's own tracked columns (Map#put simply replaces the prior entry)
                    // —
                    // checked BEFORE mutating, for the identical reason the column-rename check
                    // above is.
                    if (schema.containsKey(renameTable.to())) {
                        violations.add(
                                context
                                        + ": rename-table '"
                                        + renameTable.from()
                                        + "' to '"
                                        + renameTable.to()
                                        + "': table '"
                                        + renameTable.to()
                                        + "' already exists at this point of history");
                    } else {
                        schema.put(renameTable.to(), schema.remove(renameTable.from()));
                    }
                }
            }
            case ChangeLogYamlOperation.DropColumn dropColumn -> {
                if (requireColumnExists(
                        schema, dropColumn.table(), dropColumn.column(), context, violations)) {
                    schema.get(dropColumn.table()).remove(dropColumn.column());
                }
            }
            case ChangeLogYamlOperation.DropTable dropTable -> {
                if (requireTableExists(schema, dropTable.table(), context, violations)) {
                    schema.remove(dropTable.table());
                }
            }
            case ChangeLogYamlOperation.AddColumn addColumn -> {
                if (requireTableExists(schema, addColumn.table(), context, violations)) {
                    Set<String> columns = schema.get(addColumn.table());
                    if (!columns.add(addColumn.column().name())) {
                        violations.add(
                                context
                                        + ": add-column '"
                                        + addColumn.column().name()
                                        + "' on table '"
                                        + addColumn.table()
                                        + "' already exists at this point of history");
                    }
                }
            }
            case ChangeLogYamlOperation.ChangeType changeType ->
                    // A type change never alters the column SET — only existence is checked.
                    requireColumnExists(
                            schema, changeType.table(), changeType.column(), context, violations);
        }
    }

    private static boolean requireTableExists(
            @NotNull Map<String, Set<String>> schema,
            @NotNull String table,
            @NotNull String context,
            @NotNull List<String> violations) {
        if (!schema.containsKey(table)) {
            violations.add(
                    context
                            + ": references table '"
                            + table
                            + "', which does not exist at this point "
                            + "of history");
            return false;
        }
        return true;
    }

    private static boolean requireColumnExists(
            @NotNull Map<String, Set<String>> schema,
            @NotNull String table,
            @NotNull String column,
            @NotNull String context,
            @NotNull List<String> violations) {
        if (!requireTableExists(schema, table, context, violations)) {
            return false;
        }
        if (!schema.get(table).contains(column)) {
            violations.add(
                    context
                            + ": references column '"
                            + column
                            + "' on table '"
                            + table
                            + "', which does not exist at this point of history");
            return false;
        }
        return true;
    }
}
