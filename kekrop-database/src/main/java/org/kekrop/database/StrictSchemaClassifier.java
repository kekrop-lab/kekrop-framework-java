package org.kekrop.database;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.NotNull;

/**
 * Framework-internal machinery — not part of the application-facing contract; see {@link
 * StrictSchemaOperation}'s own Javadoc for why this class exists and who calls it.
 * <p>
 * <b>Pure data in, text out — no JDBC, no {@code Dialect}, no connection.</b> Ports {@code
 * kekrop-database-core}'s own "Strict classification" ({@code
 * DATABASE-STRICT-1}) and its suggestion-text formatter
 * verbatim, over the build-time-safe {@link StrictSchemaOperation} mirror instead of the runtime-only
 * {@code SchemaOperation} — the SAME classification decision and the SAME suggested change-log entry text,
 * byte-for-byte, whichever side calls it.
 * <p>
 * Not instantiable — every member is static.
 */
public final class StrictSchemaClassifier {

    private StrictSchemaClassifier() {}

    /**
     * Classifies one {@link StrictSchemaOperation} as destructive (needs a change-log entry to run in
     * strict mode) or not. Exhaustive switch over the sealed hierarchy, no {@code default}: a future
     * {@link StrictSchemaOperation} kind is a compile error here, never a silent pass-through as "allowed".
     *
     * <p><b>Destructive:</b> {@link StrictSchemaOperation.DropColumn} (always), {@link
     * StrictSchemaOperation.DropTable} (always). {@link StrictSchemaOperation.AddColumn} only when {@link
     * StrictSchemaOperation.AddColumn#notNull()} is {@code true} AND it is NOT the re-add half of a
     * type-mismatch drop+recreate pair on the SAME table and column name — see {@link
     * #hasNoMatchingDropColumn} for why the pairing exclusion exists.
     *
     * <p><b>Allowed (needs no entry):</b> every other member — see {@link StrictSchemaOperation}'s own
     * per-record Javadoc for why each one is never destructive.
     *
     * @param operation the operation to classify, never {@code null}
     * @param plan       the WHOLE computed plan (never only {@code operation} itself) — needed to detect the
     *                   {@link StrictSchemaOperation.AddColumn}/{@link StrictSchemaOperation.DropColumn}
     *                   pairing above
     * @return {@code true} iff {@code operation} needs a covering change-log entry in strict mode
     */
    public static boolean isDestructive(
            @NotNull StrictSchemaOperation operation,
            @NotNull List<@NotNull StrictSchemaOperation> plan) {
        return switch (operation) {
            case StrictSchemaOperation.CreateTable ignored -> false;
            case StrictSchemaOperation.AddColumn addColumn ->
                    addColumn.notNull()
                            && hasNoMatchingDropColumn(plan, addColumn.table(), addColumn.column());
            case StrictSchemaOperation.DropColumn ignored -> true;
            case StrictSchemaOperation.AlterColumnLength ignored -> false;
            case StrictSchemaOperation.AlterColumnNotNull ignored -> false;
            case StrictSchemaOperation.BackfillColumn ignored -> false;
            case StrictSchemaOperation.BackfillGeneratedExternalId ignored -> false;
            case StrictSchemaOperation.SetNotNull ignored -> false;
            case StrictSchemaOperation.CreateIndex ignored -> false;
            case StrictSchemaOperation.DropIndex ignored -> false;
            case StrictSchemaOperation.AddForeignKey ignored -> false;
            case StrictSchemaOperation.DropForeignKey ignored -> false;
            case StrictSchemaOperation.DropTable ignored -> true;
        };
    }

    /**
     * Whether {@code plan} holds NO {@link StrictSchemaOperation.DropColumn} on the SAME {@code table} and
     * column {@code name} — used by {@link #isDestructive} to exclude the re-add half of a
     * type-mismatch drop+recreate pair from destructive classification: that pair's own {@code DropColumn}
     * half already reports the change, so the {@code AddColumn} half reporting it again — as an unrelated
     * "no seed value" problem — would double-count one plan item as two.
     */
    private static boolean hasNoMatchingDropColumn(
            @NotNull List<StrictSchemaOperation> plan,
            @NotNull String table,
            @NotNull String column) {
        for (StrictSchemaOperation operation : plan) {
            if (operation
                            instanceof
                            StrictSchemaOperation.DropColumn(String dropTable, String dropColumn)
                    && dropTable.equals(table)
                    && identifierEquals(dropColumn, column)) {
                return false;
            }
        }
        return true;
    }

    /** The mirror image of {@link #hasNoMatchingDropColumn}, used by {@link #suggestForDroppedColumn}. */
    private static boolean hasMatchingAddColumn(
            @NotNull List<StrictSchemaOperation> plan,
            @NotNull String table,
            @NotNull String column) {
        for (StrictSchemaOperation operation : plan) {
            if (operation instanceof StrictSchemaOperation.AddColumn addColumn
                    && addColumn.table().equals(table)
                    && identifierEquals(addColumn.column(), column)) {
                return true;
            }
        }
        return false;
    }

    /** The human-readable "table 'X', column 'Y'" naming text for one destructive operation. */
    @NotNull
    public static String describeDestructiveOperation(@NotNull StrictSchemaOperation operation) {
        return switch (operation) {
            case StrictSchemaOperation.DropColumn(String table, String column) ->
                    "drop column '" + column + "' on table '" + table + "'";
            case StrictSchemaOperation.DropTable(String table) -> "drop table '" + table + "'";
            case StrictSchemaOperation.AddColumn addColumn ->
                    "add NOT NULL column '"
                            + addColumn.column()
                            + "' on table '"
                            + addColumn.table()
                            + "' with no seed value to backfill the existing rows";
            default ->
                    throw new IllegalStateException(
                            "describeDestructiveOperation called with a non-destructive operation: "
                                    + operation
                                    + " — this indicates isDestructive's own filtering is broken.");
        };
    }

    /**
     * Builds one ready-to-paste change-log entry suggestion per plausible intent, for every {@code
     * destructive} operation, correlated against the WHOLE {@code plan} (never only the destructive
     * subset) so a genuinely new column/table elsewhere in this SAME pass can be offered as a rename
     * target — a vanished + appeared column on the same table suggests both {@code rename-column} and
     * {@code drop-column}.
     *
     * @param plan        the whole computed/expected-vs-current plan, never {@code null}
     * @param destructive the subset of {@code plan} {@link #isDestructive} classified as destructive,
     *                    never {@code null}
     * @return one suggestion string per plausible intent, in the Entry YAML syntax ({@code
     *         DATABASE-STRICT-1}), never {@code null}
     */
    @NotNull
    public static List<@NotNull String> suggestEntries(
            @NotNull List<StrictSchemaOperation> plan,
            @NotNull List<StrictSchemaOperation> destructive) {
        Map<String, Set<String>> addedColumnNamesByTable = new LinkedHashMap<>();
        Set<String> createdTableNames = new LinkedHashSet<>();
        for (StrictSchemaOperation operation : plan) {
            if (operation instanceof StrictSchemaOperation.AddColumn addColumn) {
                addedColumnNamesByTable
                        .computeIfAbsent(addColumn.table(), ignored -> new LinkedHashSet<>())
                        .add(addColumn.column());
            } else if (operation instanceof StrictSchemaOperation.CreateTable(String table)) {
                createdTableNames.add(table);
            }
        }

        List<String> suggestions = new ArrayList<>();
        for (StrictSchemaOperation operation : destructive) {
            if (operation instanceof StrictSchemaOperation.DropColumn dropColumn) {
                suggestions.addAll(
                        suggestForDroppedColumn(dropColumn, plan, addedColumnNamesByTable));
            } else if (operation instanceof StrictSchemaOperation.DropTable dropTable) {
                suggestions.addAll(suggestForDroppedTable(dropTable, createdTableNames));
            } else if (operation instanceof StrictSchemaOperation.AddColumn addColumn) {
                suggestions.add(addColumnWithFillSuggestion(addColumn.table(), addColumn.column()));
            }
        }
        return suggestions;
    }

    /**
     * A {@link StrictSchemaOperation.DropColumn} paired, on the SAME table and column name, with an {@link
     * StrictSchemaOperation.AddColumn} elsewhere in {@code plan} is's own type-mismatch
     * drop+recreate — a {@code change-type} suggestion, never a rename candidate. Otherwise it is a genuine
     * orphan drop: always a {@code drop-column} suggestion, plus a {@code rename-column} suggestion pairing
     * it with every differently-named column newly added to the SAME table in this same pass.
     */
    @NotNull
    private static List<@NotNull String> suggestForDroppedColumn(
            @NotNull StrictSchemaOperation.DropColumn dropColumn,
            @NotNull List<StrictSchemaOperation> plan,
            @NotNull Map<String, Set<String>> addedColumnNamesByTable) {
        String table = dropColumn.table();
        String column = dropColumn.column();
        if (hasMatchingAddColumn(plan, table, column)) {
            return List.of(changeTypeSuggestion(table, column));
        }
        List<String> suggestions = new ArrayList<>();
        for (String addedColumn : addedColumnNamesByTable.getOrDefault(table, Set.of())) {
            if (!identifierEquals(addedColumn, column)) {
                suggestions.add(renameColumnSuggestion(table, column, addedColumn));
            }
        }
        suggestions.add(dropColumnSuggestion(table, column));
        return suggestions;
    }

    /**
     * A dropped orphan table is always a {@code drop-table} suggestion, plus a {@code rename-table}
     * suggestion pairing it with every table genuinely created in this same pass.
     */
    @NotNull
    private static List<@NotNull String> suggestForDroppedTable(
            @NotNull StrictSchemaOperation.DropTable dropTable,
            @NotNull Set<String> createdTableNames) {
        List<String> suggestions = new ArrayList<>();
        for (String createdTable : createdTableNames) {
            suggestions.add(renameTableSuggestion(dropTable.table(), createdTable));
        }
        suggestions.add(dropTableSuggestion(dropTable.table()));
        return suggestions;
    }

    @NotNull
    private static String dropColumnSuggestion(@NotNull String table, @NotNull String column) {
        return "  - id: drop-"
                + table
                + "-"
                + column
                + "\n"
                + "    drop-column: {table: "
                + table
                + ", column: "
                + column
                + "}";
    }

    @NotNull
    private static String renameColumnSuggestion(
            @NotNull String table, @NotNull String from, @NotNull String to) {
        return "  - id: rename-"
                + table
                + "-"
                + from
                + "-to-"
                + to
                + "\n"
                + "    rename-column: {table: "
                + table
                + ", from: "
                + from
                + ", to: "
                + to
                + "}";
    }

    @NotNull
    private static String changeTypeSuggestion(@NotNull String table, @NotNull String column) {
        return "  - id: change-type-"
                + table
                + "-"
                + column
                + "\n"
                + "    change-type: {table: "
                + table
                + ", column: "
                + column
                + ", using: \"<conversion expression>\"}";
    }

    @NotNull
    private static String dropTableSuggestion(@NotNull String table) {
        return "  - id: drop-" + table + "\n" + "    drop-table: {table: " + table + "}";
    }

    @NotNull
    private static String renameTableSuggestion(@NotNull String from, @NotNull String to) {
        return "  - id: rename-"
                + from
                + "-to-"
                + to
                + "\n"
                + "    rename-table: {from: "
                + from
                + ", to: "
                + to
                + "}";
    }

    @NotNull
    private static String addColumnWithFillSuggestion(
            @NotNull String table, @NotNull String column) {
        return "  - id: add-"
                + table
                + "-"
                + column
                + "\n"
                + "    add-column: {table: "
                + table
                + ", column: "
                + column
                + ", fill: \"<constant value or random-uuid>\"}";
    }

    /** Case-insensitive ({@code Locale.ROOT}) identifier equality. */
    private static boolean identifierEquals(@NotNull String a, @NotNull String b) {
        return normalize(a).equals(normalize(b));
    }

    @NotNull
    private static String normalize(@NotNull String identifier) {
        return identifier.toLowerCase(Locale.ROOT);
    }
}
