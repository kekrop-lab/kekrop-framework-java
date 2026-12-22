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
import org.kekrop.database.core.dialect.BindSlot;
import org.kekrop.database.core.dialect.WherePredicate;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.TableMeta;

/**
 * Resolves an api-side {@link KekropCondition} tree into a core-side {@link WherePredicate} tree plus one
 * ordered, flattened bind-value list ({@code DATABASE-CORE-WHERE-1}) — the single
 * entry point {@code ReadQuery.where(...)} calls, eagerly, at the moment a condition tree attaches to a
 * chain: one walk of the whole tree, so no defect (unknown field, value/attribute-type mismatch, an
 * inapplicable operator) survives to {@code fetch}/{@code count}.
 *
 * <p><b>Field resolution mirrors {@code ReadQuery}'s own {@code sortedBy} resolution, extended
 * with a type.</b> The special key {@code "id"} always resolves to the framework-owned surrogate id
 * column ({@link BindSlot.Id#COLUMN_NAME}) with an expected value type of {@link ColumnType#LONG} — the
 * closed logical type set already has the right member, so no separate "id type" concept is needed. Every
 * other key is looked up in the entity's field-to-column map ({@link EntityRegistry#fieldNamesOf}) and its
 * {@link AttributeMeta#type()}. An unknown field fails fast, naming every known key.
 *
 * <p><b>JSONB leaves.</b> Each JSONB leaf resolves to its own {@link WherePredicate} counterpart, and its
 * bind values are appended in the order the dialect renders them, path elements before the compared values
 * ({@code DATABASE-CORE-WHERE-18}). The JSON text is passed through unparsed
 * ({@code DATABASE-CORE-WHERE-20}).
 *
 * <p>Not instantiable — every member is static.
 */
final class WhereResolver {

    private WhereResolver() {}

    /** One resolved field: its physical column, and the {@link ColumnType} a value against it must match. */
    private record ResolvedField(@NotNull String column, @NotNull ColumnType type) {}

    /**
     * Resolves {@code condition} against {@code entityClass}'s known fields/types.
     *
     * @param entityClass the entity whose fields and attribute types the tree is checked against
     * @param condition   the tree to resolve; read, never modified
     * @return the predicate tree and its flattened bind values, in rendering order
     * @throws KekropDatabaseException if a field is unknown, a value does not match its attribute's type,
     *                                 or an operator is applied where it has no meaning: {@code like} or
     *                                 {@code likeIgnoreCase} on a non-{@code STRING}/{@code TEXT}
     *                                 attribute, an ordering comparison on
     *                                 a {@code BOOL} or {@code JSONB} attribute, a JSONB operator on a
     *                                 non-{@code JSONB} attribute ({@code DATABASE-CORE-WHERE-4},
     *                                 {@code DATABASE-CORE-WHERE-17})
     * @throws IllegalStateException   if the field-name registry and the entity's table metadata disagree
     *                                 (a defect, never caused by the condition)
     */
    static <T extends KekropEntity> @NotNull ResolvedWhere resolve(
            @NotNull Class<T> entityClass, @NotNull KekropCondition condition) {
        Objects.requireNonNull(entityClass, "entityClass");
        Objects.requireNonNull(condition, "condition");

        List<Object> values = new ArrayList<>();
        WherePredicate predicate = resolveNode(entityClass, condition, values);
        return new ResolvedWhere(predicate, values);
    }

    private static <T extends KekropEntity> @NotNull WherePredicate resolveNode(
            @NotNull Class<T> entityClass,
            @NotNull KekropCondition condition,
            @NotNull List<Object> values) {
        return switch (condition) {
            case KekropCondition.And and -> resolveAnd(entityClass, and.operands(), values);
            case KekropCondition.Or or -> resolveOr(entityClass, or.operands(), values);
            case KekropCondition.Not not -> resolveNot(entityClass, not.operand(), values);
            case KekropCondition.All() -> new WherePredicate.All();
            case KekropCondition.None() -> new WherePredicate.None();
            case KekropCondition.Eq c ->
                    comparison(
                            entityClass,
                            c.fieldName(),
                            WherePredicate.Operator.EQ,
                            c.value(),
                            values);
            case KekropCondition.NotEq c ->
                    comparison(
                            entityClass,
                            c.fieldName(),
                            WherePredicate.Operator.NOT_EQ,
                            c.value(),
                            values);
            case KekropCondition.Lt c ->
                    orderingComparison(
                            entityClass,
                            c.fieldName(),
                            WherePredicate.Operator.LT,
                            c.value(),
                            values);
            case KekropCondition.Lte c ->
                    orderingComparison(
                            entityClass,
                            c.fieldName(),
                            WherePredicate.Operator.LTE,
                            c.value(),
                            values);
            case KekropCondition.Gt c ->
                    orderingComparison(
                            entityClass,
                            c.fieldName(),
                            WherePredicate.Operator.GT,
                            c.value(),
                            values);
            case KekropCondition.Gte c ->
                    orderingComparison(
                            entityClass,
                            c.fieldName(),
                            WherePredicate.Operator.GTE,
                            c.value(),
                            values);
            case KekropCondition.Like c ->
                    likeComparison(
                            entityClass,
                            c.fieldName(),
                            c.pattern(),
                            values,
                            WherePredicate.Operator.LIKE,
                            "like");
            case KekropCondition.LikeIgnoreCase c ->
                    likeComparison(
                            entityClass,
                            c.fieldName(),
                            c.pattern(),
                            values,
                            WherePredicate.Operator.ILIKE,
                            "likeIgnoreCase");
            case KekropCondition.In c ->
                    inPredicate(entityClass, c.fieldName(), c.values(), values);
            case KekropCondition.IsNull c ->
                    new WherePredicate.IsNull(resolveField(entityClass, c.fieldName()).column());
            case KekropCondition.IsNotNull c ->
                    new WherePredicate.IsNotNull(resolveField(entityClass, c.fieldName()).column());
            case KekropCondition.Contains c ->
                    new WherePredicate.Contains(
                            jsonbColumn(entityClass, c.fieldName(), "contains"),
                            appendValue(values, leafText(c.json(), "json")));
            case KekropCondition.ContainedBy c ->
                    new WherePredicate.ContainedBy(
                            jsonbColumn(entityClass, c.fieldName(), "containedBy"),
                            appendValue(values, leafText(c.json(), "json")));
            case KekropCondition.HasKey c ->
                    new WherePredicate.HasKey(
                            jsonbColumn(entityClass, c.fieldName(), "hasKey"),
                            appendValue(values, leafText(c.key(), "key")));
            case KekropCondition.HasAnyKey c ->
                    new WherePredicate.HasAnyKey(
                            jsonbColumn(entityClass, c.fieldName(), "hasAnyKey"),
                            appendAll(values, c.keys()));
            case KekropCondition.HasAllKeys c ->
                    new WherePredicate.HasAllKeys(
                            jsonbColumn(entityClass, c.fieldName(), "hasAllKeys"),
                            appendAll(values, c.keys()));
            case KekropCondition.PathCompare c -> {
                String column =
                        jsonbColumn(
                                entityClass,
                                c.fieldName(),
                                "path(...)." + pathMethodName(c.operator()));
                // Path elements are flattened before the compared value: the order they are
                // rendered in.
                List<Integer> pathIndexes = appendAll(values, c.path());
                yield new WherePredicate.PathComparison(
                        column,
                        pathIndexes,
                        pathOperatorOf(c.operator()),
                        appendValue(values, leafText(c.value(), "value")));
            }
            case KekropCondition.PathIn c -> {
                String column = jsonbColumn(entityClass, c.fieldName(), "path(...).in");
                List<Integer> pathIndexes = appendAll(values, c.path());
                yield new WherePredicate.PathIn(column, pathIndexes, appendAll(values, c.values()));
            }
            case KekropCondition.PathIsNull c -> {
                String column = jsonbColumn(entityClass, c.fieldName(), "path(...).isNull");
                yield new WherePredicate.PathIsNull(column, appendAll(values, c.path()));
            }
            case KekropCondition.PathIsNotNull c -> {
                String column = jsonbColumn(entityClass, c.fieldName(), "path(...).isNotNull");
                yield new WherePredicate.PathIsNotNull(column, appendAll(values, c.path()));
            }
        };
    }

    private static <T extends KekropEntity> @NotNull List<@NotNull WherePredicate> resolveOperands(
            @NotNull Class<T> entityClass,
            @NotNull List<@NotNull KekropCondition> operands,
            @NotNull List<Object> values) {
        List<WherePredicate> resolved = new ArrayList<>(operands.size());
        for (KekropCondition operand : operands) {
            resolved.add(resolveNode(entityClass, operand, values));
        }
        return List.copyOf(resolved);
    }

    /**
     * Resolves an {@code and(...)} tree, simplifying away {@code all}/{@code none} operands at the
     * {@link KekropCondition} level: a conjunction is unaffected by an
     * {@code all} operand (vacuously true — dropped), while a single {@code none} operand makes the
     * WHOLE conjunction unsatisfiable, short-circuiting to {@code none} before any other operand is
     * resolved — so a sibling operand never wastes a bind-value slot for a result that is discarded
     * anyway. This inspects the UNRESOLVED {@link KekropCondition} operands directly, never a resolved
     * {@link WherePredicate}, precisely so the short-circuit can happen before {@code values} is touched.
     * A single remaining operand is returned unwrapped (an {@code And} of one is not itself a valid
     * {@link WherePredicate.And}); two or more remaining operands wrap as an ordinary {@code And}.
     */
    private static <T extends KekropEntity> @NotNull WherePredicate resolveAnd(
            @NotNull Class<T> entityClass,
            @NotNull List<@NotNull KekropCondition> operands,
            @NotNull List<Object> values) {
        List<KekropCondition> significant = new ArrayList<>(operands.size());
        for (KekropCondition operand : operands) {
            if (operand instanceof KekropCondition.None) {
                return new WherePredicate.None();
            }
            if (!(operand instanceof KekropCondition.All)) {
                significant.add(operand);
            }
        }
        if (significant.isEmpty()) {
            // Every operand was all() — a conjunction of "no restriction" is itself no restriction.
            return new WherePredicate.All();
        }
        if (significant.size() == 1) {
            return resolveNode(entityClass, significant.getFirst(), values);
        }
        return new WherePredicate.And(resolveOperands(entityClass, significant, values));
    }

    /**
     * Resolves an {@code or(...)} tree — the dual of {@link #resolveAnd}: a disjunction is unaffected by
     * a {@code none()} operand (vacuously false — dropped), while a single {@code all()} operand makes
     * the WHOLE disjunction always-true, short-circuiting to {@code all()} before any other operand is
     * resolved, same short-circuit-before-touching-{@code values} rationale as {@link #resolveAnd}.
     */
    private static <T extends KekropEntity> @NotNull WherePredicate resolveOr(
            @NotNull Class<T> entityClass,
            @NotNull List<@NotNull KekropCondition> operands,
            @NotNull List<Object> values) {
        List<KekropCondition> significant = new ArrayList<>(operands.size());
        for (KekropCondition operand : operands) {
            if (operand instanceof KekropCondition.All) {
                return new WherePredicate.All();
            }
            if (!(operand instanceof KekropCondition.None)) {
                significant.add(operand);
            }
        }
        if (significant.isEmpty()) {
            // Every operand was none() — a disjunction of "matches nothing" is itself "matches
            // nothing".
            return new WherePredicate.None();
        }
        if (significant.size() == 1) {
            return resolveNode(entityClass, significant.getFirst(), values);
        }
        return new WherePredicate.Or(resolveOperands(entityClass, significant, values));
    }

    /**
     * Resolves {@code not(...)} — {@code not(all)}/{@code not(none)} simplify directly to {@code
     * none}/{@code all} (the same simplification family as {@link #resolveAnd}/{@link
     * #resolveOr}); every other operand resolves and wraps as an ordinary {@code Not}.
     */
    private static <T extends KekropEntity> @NotNull WherePredicate resolveNot(
            @NotNull Class<T> entityClass,
            @NotNull KekropCondition operand,
            @NotNull List<Object> values) {
        if (operand instanceof KekropCondition.All) {
            return new WherePredicate.None();
        }
        if (operand instanceof KekropCondition.None) {
            return new WherePredicate.All();
        }
        return new WherePredicate.Not(resolveNode(entityClass, operand, values));
    }

    private static <T extends KekropEntity> @NotNull WherePredicate comparison(
            @NotNull Class<T> entityClass,
            @NotNull String fieldName,
            @NotNull WherePredicate.Operator operator,
            @Nullable Object value,
            @NotNull List<Object> values) {
        ResolvedField field = resolveField(entityClass, fieldName);
        // Trust-boundary assertion: KekropCondition's own compact constructors already reject a
        // null
        // comparison value (the "= NULL trap", api-level) before a leaf ever reaches this resolver
        // — this
        // guard only turns a hypothetical future gap into a clear failure instead of a silent NPE
        // below.
        Objects.requireNonNull(value, "value");
        checkValueType(entityClass, fieldName, field, value);
        int index = appendValue(values, normalizeEnumValue(field, value));
        return new WherePredicate.Comparison(field.column(), operator, index);
    }

    private static <T extends KekropEntity> @NotNull WherePredicate orderingComparison(
            @NotNull Class<T> entityClass,
            @NotNull String fieldName,
            @NotNull WherePredicate.Operator operator,
            @Nullable Object value,
            @NotNull List<Object> values) {
        ResolvedField field = resolveField(entityClass, fieldName);
        if (field.type() == ColumnType.BOOL || field.type() == ColumnType.JSONB) {
            throw new KekropDatabaseException(
                    "Entity class '"
                            + entityClass.getName()
                            + "', field '"
                            + fieldName
                            + "' is of type "
                            + field.type()
                            + " — an ordering comparison (lt/lte/gt/gte) has no meaningful "
                            + "order on a "
                            + field.type()
                            + " attribute.");
        }
        Objects.requireNonNull(value, "value"); // see comparison()'s own comment
        checkValueType(entityClass, fieldName, field, value);
        int index = appendValue(values, normalizeEnumValue(field, value));
        return new WherePredicate.Comparison(field.column(), operator, index);
    }

    /**
     * Resolves a {@code like} or {@code likeIgnoreCase} leaf: both share the pattern syntax and the
     * {@code STRING}/{@code TEXT}-only rule and differ only in {@code operator}, so one path keeps the two
     * from drifting. The pattern is bound as a value, never inlined.
     *
     * @param methodName the user-facing method name, so the refusal names the call the user wrote
     * @throws KekropDatabaseException if {@code fieldName} is unknown or its attribute is not
     *                                 {@code STRING}/{@code TEXT} ({@code DATABASE-CORE-WHERE-4})
     */
    private static <T extends KekropEntity> @NotNull WherePredicate likeComparison(
            @NotNull Class<T> entityClass,
            @NotNull String fieldName,
            @Nullable String pattern,
            @NotNull List<Object> values,
            @NotNull WherePredicate.Operator operator,
            @NotNull String methodName) {
        ResolvedField field = resolveField(entityClass, fieldName);
        if (field.type() != ColumnType.STRING && field.type() != ColumnType.TEXT) {
            throw new KekropDatabaseException(
                    "Entity class '"
                            + entityClass.getName()
                            + "', field '"
                            + fieldName
                            + "' is of type "
                            + field.type()
                            + " — "
                            + methodName
                            + "(...) is only applicable to STRING/TEXT attributes.");
        }
        // Trust-boundary assertion: the compact constructors of KekropCondition.Like and
        // LikeIgnoreCase
        // already reject a null pattern (api-level) before a leaf ever reaches this resolver — see
        // comparison()'s comment.
        Objects.requireNonNull(pattern, "pattern");
        int index = appendValue(values, pattern);
        return new WherePredicate.Comparison(field.column(), operator, index);
    }

    private static <T extends KekropEntity> @NotNull WherePredicate inPredicate(
            @NotNull Class<T> entityClass,
            @NotNull String fieldName,
            @NotNull List<@NotNull Object> conditionValues,
            @NotNull List<Object> values) {
        ResolvedField field = resolveField(entityClass, fieldName);
        List<Integer> indexes = new ArrayList<>(conditionValues.size());
        for (Object value : conditionValues) {
            checkValueType(entityClass, fieldName, field, value);
            indexes.add(appendValue(values, normalizeEnumValue(field, value)));
        }
        return new WherePredicate.In(field.column(), field.type(), indexes);
    }

    /**
     * Resolves {@code fieldName} and requires it to be a {@code JSONB} attribute, the only type the
     * JSONB operators apply to ({@code DATABASE-CORE-WHERE-17}). The refusal is eager, at
     * {@code where(...)}.
     *
     * @param operator the user-facing operator name, used only in the refusal message
     * @return the physical column of the attribute
     * @throws KekropDatabaseException if the field is unknown or not a {@code JSONB} attribute
     */
    private static <T extends KekropEntity> @NotNull String jsonbColumn(
            @NotNull Class<T> entityClass, @NotNull String fieldName, @NotNull String operator) {
        ResolvedField field = resolveField(entityClass, fieldName);
        if (field.type() != ColumnType.JSONB) {
            throw new KekropDatabaseException(
                    "Entity class '"
                            + entityClass.getName()
                            + "', field '"
                            + fieldName
                            + "' is of type "
                            + field.type()
                            + " — the JSONB operator "
                            + operator
                            + " is only applicable to JSONB attributes.");
        }
        return field.column();
    }

    /** The {@code PathField} method the user wrote for {@code operator}, so a message names real Java API. */
    private static @NotNull String pathMethodName(@NotNull KekropCondition.PathOperator operator) {
        return switch (operator) {
            case EQ -> "eq";
            case NOT_EQ -> "notEq";
            case LT -> "lt";
            case LTE -> "lte";
            case GT -> "gt";
            case GTE -> "gte";
            case LIKE -> "like";
        };
    }

    private static @NotNull WherePredicate.Operator pathOperatorOf(
            @NotNull KekropCondition.PathOperator operator) {
        return switch (operator) {
            case EQ -> WherePredicate.Operator.EQ;
            case NOT_EQ -> WherePredicate.Operator.NOT_EQ;
            case LT -> WherePredicate.Operator.LT;
            case LTE -> WherePredicate.Operator.LTE;
            case GT -> WherePredicate.Operator.GT;
            case GTE -> WherePredicate.Operator.GTE;
            case LIKE -> WherePredicate.Operator.LIKE;
        };
    }

    private static @NotNull List<@NotNull Integer> appendAll(
            @NotNull List<Object> values, @NotNull List<@NotNull String> elements) {
        List<Integer> indexes = new ArrayList<>(elements.size());
        for (String element : elements) {
            indexes.add(appendValue(values, element));
        }
        return indexes;
    }

    /**
     * The text of a JSONB leaf. The leaf records declare it {@code @Nullable} only because their
     * canonical constructors validate it; once constructed it is never {@code null}, so this guard
     * can only fire on a broken invariant, never on user input.
     */
    private static @NotNull String leafText(@Nullable String text, @NotNull String component) {
        return Objects.requireNonNull(text, component);
    }

    private static int appendValue(@NotNull List<Object> values, @NotNull Object value) {
        values.add(value);
        return values.size() - 1;
    }

    /**
     * {@link KekropCondition} accepts an enum value directly, at the api level
     * (unconverted — see its own Javadoc); this is where that value is resolved to its stored {@link
     * Enum#name()} form, against an {@link ColumnType#ENUM} field, the same conversion {@code
     * CrudExecutor#bindableValueOf} applies on the write side. Every other field type passes {@code
     * value} through unchanged.
     */
    private static @NotNull Object normalizeEnumValue(
            @NotNull ResolvedField field, @NotNull Object value) {
        if (field.type() == ColumnType.ENUM && value instanceof Enum<?> enumValue) {
            return enumValue.name();
        }
        return value;
    }

    private static <T extends KekropEntity> @NotNull ResolvedField resolveField(
            @NotNull Class<T> entityClass, @NotNull String fieldName) {
        if ("id".equals(fieldName)) {
            return new ResolvedField(BindSlot.Id.COLUMN_NAME, ColumnType.LONG);
        }
        Map<String, String> fieldToColumn = EntityRegistry.fieldNamesOf(entityClass);
        String column = fieldToColumn.get(fieldName);
        if (column == null) {
            Set<String> known = new TreeSet<>(fieldToColumn.keySet());
            known.add("id");
            throw new KekropDatabaseException(
                    "Entity class '"
                            + entityClass.getName()
                            + "' has no field named '"
                            + fieldName
                            + "' usable in a where(...) condition. Known fields: "
                            + known
                            + ".");
        }
        TableMeta meta = EntityRegistry.metaOf(entityClass);
        for (AttributeMeta attribute : meta.attributes()) {
            if (attribute.name().equals(column)) {
                // A BYTES value has no meaningful comparison or order (DATABASE-CORE-WHERE-22):
                // every leaf resolves its field here, so the refusal comes at the where(...) call,
                // before any value type check and before any SQL.
                if (attribute.type() == ColumnType.BYTES) {
                    throw new KekropDatabaseException(
                            "Entity class '"
                                    + entityClass.getName()
                                    + "', field '"
                                    + fieldName
                                    + "' is of type BYTES — a where(...) condition cannot be built "
                                    + "on a BYTES attribute.");
                }
                return new ResolvedField(column, attribute.type());
            }
        }
        throw new IllegalStateException(
                "Entity class '"
                        + entityClass.getName()
                        + "': field '"
                        + fieldName
                        + "' resolved to "
                        + "column '"
                        + column
                        + "' via the field-name registry, but no matching "
                        + "AttributeMeta was found in TableMeta.attributes() — the field-name map and "
                        + "TableMeta have gone out of sync.");
    }

    private static <T extends KekropEntity> void checkValueType(
            @NotNull Class<T> entityClass,
            @NotNull String fieldName,
            @NotNull ResolvedField field,
            @NotNull Object value) {
        if (!field.type().accepts(value.getClass())) {
            throw new KekropDatabaseException(
                    "Entity class '"
                            + entityClass.getName()
                            + "', field '"
                            + fieldName
                            + "' is of type "
                            + field.type()
                            + " and does not accept a value of type "
                            + value.getClass().getName()
                            + " (expected one of "
                            + field.type().javaTypes()
                            + ").");
        }
    }
}
