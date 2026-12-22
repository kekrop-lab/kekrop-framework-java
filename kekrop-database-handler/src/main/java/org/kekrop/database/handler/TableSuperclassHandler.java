package org.kekrop.database.handler;

import com.google.auto.service.AutoService;
import java.lang.annotation.Annotation;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.TableSuperclass;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.KekropClassBuilder;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.fieldaccessor.FieldAccessorExpressionBuilder;
import org.kekrop.model.ast.expression.methodinv.MethodInvocationExpressionBuilder;
import org.kekrop.model.ast.expression.methodparam.MethodParameterReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.super_.SuperExpressionBuilder;
import org.kekrop.model.ast.expression.this_.ThisExpressionBuilder;
import org.kekrop.model.ast.field.KekropField;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.statement.variable.assignment.VariableAssignmentStatementBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;

/**
 * The build-time handler for {@link TableSuperclass @TableSuperclass}-annotated donor classes
 * (the attribute half; hooks are covered separately).
 * <p>
 * A donor is not an entity: no table of its own, no {@code TableMeta}, no {@code EntityAccess} shell, no
 * registrar entry — {@link #handle(Context)} only ever calls {@link Context#editClass} on the donor
 * itself, never {@link Context#createClass(String)}. It carries its own woven, {@code protected} members
 * operating on its OWN declared {@link org.kekrop.database.Attribute @Attribute} fields — {@link
 * TableHandler#KEKROP_HYDRATE_ATTRIBUTES_METHOD} (write side, called from an entity's or a further
 * subclass donor's own {@code kekropFromRow}/{@code kekropHydrateAttributes}), {@link
 * TableHandler#KEKROP_ATTRIBUTE_VALUE_METHOD} (read side, the SAME reserved name a {@code @Table} entity
 * generates — see the shared helpers' Javadoc in {@link TableHandler} for why this is a genuine Java
 * override chain, not a coincidence), and {@link
 * TableHandler#KEKROP_COPY_SNAPSHOT_FIELDS_METHOD} (the donor half of the typed snapshot copy, called
 * from an entity's {@code kekropRefreshSnapshot} — never an override chain, since every declaring class
 * types its own {@code target} parameter to its own type, mirroring {@code kekropBeforeUpdate}'s own
 * {@code old} parameter). A donor whose own immediate superclass is itself a donor chains to each of the
 * three via {@code super} — see {@link #generateDonorMembers}.
 * <p>
 * <b>Validation</b> reuses {@link TableHandler}'s own per-field resolution ({@link
 * TableHandler#validateAttribute}) and reserved-name set ({@link TableHandler#RESERVED_MEMBER_NAMES}) so
 * a donor's own fields are held to exactly the same rules an entity's own fields are,
 * plus two donor-specific rules the design records: a donor's own IMMEDIATE superclass must not be
 * {@code @Table} ({@link #validateImmediateSuperclassIsNotTable}), and — shared with {@link TableHandler}
 * — the unannotated-gap walk ({@link TableHandler#walkForUnannotatedGapViolation}) and the
 * visible-chain duplicate-name check ({@link TableHandler#collectDonorChainAttributeInfos}), extended
 * here to a donor's own ancestor donor chain (a donor may itself sit under further donors).
 * It adds a third: this donor's own {@link org.kekrop.database.TableSuperclass#indexes} {@code @Index}
 * columns and index-method rules, checked ({@link TableHandler#validateIndexes}) against this donor's own
 * visible chain ONLY — never against some subclass's fields ({@code DATABASE-HANDLER-INDEXES-2},
 * {@code DATABASE-HANDLER-INDEXES-12}).
 * <p>
 * <b>Change-tracking discipline</b> mirrors {@link TableHandler}'s own: on the failure path (at least one
 * violation) {@link #handle(Context)} only reads — {@link Context#currentClass} for the donor's own
 * fields/annotations, {@link Context#neighbor(String)} (read-only, via the shared {@link TableHandler}
 * helpers) for its ancestor donor chain — and never calls {@link Context#editClass}, so an invalid
 * donor is left byte-for-byte untouched, exactly like an invalid {@code @Table} entity.
 */
@AutoService(Handler.class)
public class TableSuperclassHandler implements Handler {

    /**
     * Returns the annotation type this handler owns and reacts to.
     *
     * @return the owned annotation type, never {@code null}
     */
    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return TableSuperclass.class;
    }

    /**
     * Returns the annotation types whose handlers must run before this one. Empty: no ordering
     * dependency exists — a donor is woven entirely within its own module's build (facts
     * DATABASE-HANDLER-DONOR-7, DATABASE-HANDLER-CHAIN-1: "processing order is irrelevant"), and a
     * chain call is resolved by NAME at the write side ({@link TableHandler#buildChainReferenceMethod}),
     * never by reading an ancestor donor's already-generated members.
     *
     * @return the relative-order targets, never {@code null}; empty here
     */
    // Intentional SPI override carrying only Javadoc for the Handler contract (TableHandler
    // precedent).
    @SuppressWarnings("EmptyMethod")
    @NotNull
    @Override
    public Set<Class<? extends Annotation>> after() {
        return Handler.super.after();
    }

    /**
     * Performs the build-time validation sweep against the donor class currently being handled, then —
     * only when it carries zero violations — generates its own woven attribute-chain members.
     *
     * @param ctx the mediator giving access to the class model, its neighbors and its builder, never
     *            {@code null}
     * @throws KekropDatabaseException naming every violation found on this donor, addressed by field (or
     *                                 class) when at least one/rule is broken
     */
    @Override
    public void handle(@NotNull Context ctx) {
        KekropClass<?> donorClass = ctx.currentClass();
        // Guaranteed by dispatch: handles() = TableSuperclass.class and @TableSuperclass's
        // @Target(TYPE)
        // rules out a member-level trigger, so the class currently being handled always carries it.
        // Captured: this donor's OWN indexes entries are validated below,
        // against this donor's own visible chain.
        KekropAnnotation tableSuperclass =
                Objects.requireNonNull(
                        donorClass.getAnnotationMap().get(TableHandler.TABLE_SUPERCLASS_TYPE),
                        "TableSuperclassHandler invoked for "
                                + donorClass.getQName()
                                + ", which carries no @TableSuperclass");

        if (!(donorClass instanceof KekropPlainClass donor)) {
            throw new KekropDatabaseException(
                    "@TableSuperclass is only supported on a plain class; "
                            + donorClass.getQName()
                            + " is not a plain class (interface/enum/record donors are unsupported).");
        }

        List<String> violations = new ArrayList<>();
        Map<String, KekropField> ownAttributesByLogicalName = new LinkedHashMap<>();
        List<TableHandler.AttributeInfo> ownAttributeInfos = new ArrayList<>();

        for (KekropField field : donor.getDeclaredFields()) {
            // Same reserved-name collision the reserved-name check runs for an entity — the
            // requirement: "the reserved-name check applies to a @TableSuperclass class exactly as
            // it
            // does to an entity".
            if (TableHandler.RESERVED_MEMBER_NAMES.contains(field.getName())) {
                violations.add(
                        TableHandler.addressed(
                                "field '" + field.getName() + "'",
                                "collides with a reserved kekrop-prefixed generated member name",
                                "any other field name — '"
                                        + field.getName()
                                        + "' is reserved for a handler-generated "
                                        + "hydration member"));
            }

            KekropAnnotation attribute = field.getAnnotationMap().get(TableHandler.ATTRIBUTE_TYPE);
            if (attribute == null) {
                continue; // explicit persistence: an unannotated field is invisible to the
                // framework.
            }
            String logicalName = TableHandler.attributeLogicalName(field, attribute.getValues());
            KekropField previousField = ownAttributesByLogicalName.put(logicalName, field);
            if (previousField != null) {
                violations.add(
                        TableHandler.addressed(
                                "field '" + field.getName() + "'",
                                "resolves to the logical attribute name '"
                                        + logicalName
                                        + "', already used by field '"
                                        + previousField.getName()
                                        + "'",
                                "a distinct logical attribute name — give one of the two fields an explicit "
                                        + "@Attribute(name = ...) override, or rename the Java field"));
            }
            // A donor never carries @Table's createdAt/updatedAt/externalId flags itself (they are
            // @Table-only members) — always false, false, false, false, false, false here
            // — the own-flag pair and the
            // externalId pair; see TableHandler.validateAttribute's own Javadoc note on its
            // createdAtFlag/updatedAtFlag/ownCreatedAtFlag/ownUpdatedAtFlag/externalIdFlag/
            // ownExternalIdFlag parameters).
            TableHandler.validateAttribute(
                    ctx,
                    field,
                    attribute.getValues(),
                    logicalName,
                    violations,
                    ownAttributeInfos,
                    false,
                    false,
                    false,
                    false,
                    false,
                    false);
            // DATABASE-HANDLER-VALIDATION-19: the donor-level checks of a parameter reference.
            TableHandler.validateDonorReferencesParameter(
                    donor, field, attribute.getValues(), violations);
        }

        // A donor's own @BeforeInsert/@BeforeUpdate/@BeforeDelete hooks —
        // discovered, validated and woven exactly like an entity's own (TableHandler.handle()'s own
        // loop),
        // with "at most one hook of each kind" narrowed to THIS class only (the design's "per
        // class,
        // not per entity" rule): two donors, or a donor and the entity, may each contribute one.
        KekropPlainMethod beforeInsertHook = null;
        KekropPlainMethod beforeUpdateHook = null;
        KekropPlainMethod beforeDeleteHook = null;
        for (KekropPlainMethod method : donor.getDeclaredMethods()) {
            if (TableHandler.RESERVED_MEMBER_NAMES.contains(method.getName())) {
                violations.add(
                        TableHandler.addressed(
                                "method '" + method.getName() + "'",
                                "collides with a reserved kekrop-prefixed generated member name",
                                "any other method name — '"
                                        + method.getName()
                                        + "' is reserved for a handler-generated "
                                        + "hydration member"));
            }

            if (method.getAnnotationMap().get(TableHandler.BEFORE_INSERT_TYPE) != null) {
                if (beforeInsertHook != null) {
                    violations.add(
                            TableHandler.addressed(
                                    "class " + donor.getQName(),
                                    "declares more than one @BeforeInsert method ('"
                                            + beforeInsertHook.getName()
                                            + "' and '"
                                            + method.getName()
                                            + "')",
                                    "at most one @BeforeInsert method per class"));
                } else {
                    beforeInsertHook = method;
                }
                TableHandler.validateParameterlessHook(method, "@BeforeInsert", violations);
            }
            if (method.getAnnotationMap().get(TableHandler.BEFORE_DELETE_TYPE) != null) {
                if (beforeDeleteHook != null) {
                    violations.add(
                            TableHandler.addressed(
                                    "class " + donor.getQName(),
                                    "declares more than one @BeforeDelete method ('"
                                            + beforeDeleteHook.getName()
                                            + "' and '"
                                            + method.getName()
                                            + "')",
                                    "at most one @BeforeDelete method per class"));
                } else {
                    beforeDeleteHook = method;
                }
                TableHandler.validateParameterlessHook(method, "@BeforeDelete", violations);
            }
            if (method.getAnnotationMap().get(TableHandler.BEFORE_UPDATE_TYPE) != null) {
                if (beforeUpdateHook != null) {
                    violations.add(
                            TableHandler.addressed(
                                    "class " + donor.getQName(),
                                    "declares more than one @BeforeUpdate method ('"
                                            + beforeUpdateHook.getName()
                                            + "' and '"
                                            + method.getName()
                                            + "')",
                                    "at most one @BeforeUpdate method per class"));
                } else {
                    beforeUpdateHook = method;
                }
                // The donor itself is the "declaring class" here — its own @BeforeUpdate hook's
                // sole
                // parameter must be of the DONOR's own type (validateBeforeUpdateHook's Javadoc).
                TableHandler.validateBeforeUpdateHook(donor, method, violations);
            }
        }

        // validation 1: a donor's own IMMEDIATE superclass must not be @Table —
        // that shape is inheritance MAPPING, deliberately out of scope (mirrors TableHandler's own
        // one-hop check, but donor-side and against @TableSuperclass rather than @Table).
        validateImmediateSuperclassIsNotTable(ctx, donor, violations);

        // validation 2: an unannotated class between a donor ancestor and THIS
        // donor is a build error (shared with TableHandler's own entity-side use of the same walk).
        String gapViolation = TableHandler.walkForUnannotatedGapViolation(ctx, donor);
        if (gapViolation != null) {
            violations.add(gapViolation);
        }

        // validation 3: two attributes anywhere in the VISIBLE chain (this
        // donor's own fields, seeded here, plus every ANCESTOR donor's own fields) must not resolve
        // to
        // the same logical/column name. The returned list itself is not needed here — a donor bakes
        // no
        // TableMeta of its own — only the collision side-effect on violations matters.
        Map<String, String> visibleAttributeNames = new LinkedHashMap<>();
        for (String logicalName : ownAttributesByLogicalName.keySet()) {
            visibleAttributeNames.put(logicalName, donor.getQName());
        }
        // defect fix: a donor being validated here is not itself a subject entity
        // with a createdAt/updatedAt/externalId flag — false, false, false, false, false, false
        // (the own-flag pair and the externalId pair), exactly like
        // TableHandler.validateAttribute's own donor-field call above (see
        // TableHandler.collectDonorChainAttributeInfos's own Javadoc for the SUBJECT-flag semantics
        // these
        // parameters carry).
        List<TableHandler.AttributeInfo> ancestorAttributeInfos =
                TableHandler.collectDonorChainAttributeInfos(
                        ctx,
                        donor.getSuperClassType(),
                        violations,
                        visibleAttributeNames,
                        false,
                        false,
                        false,
                        false,
                        false,
                        false,
                        false,
                        null);
        // Logical types of this donor's visible chain, for the GIN-over-JSONB rule of its own
        // indexes.
        Map<String, ColumnType> visibleColumnTypes = new LinkedHashMap<>();
        for (TableHandler.AttributeInfo info : ancestorAttributeInfos) {
            visibleColumnTypes.put(info.logicalName(), info.logicalType());
        }
        for (TableHandler.AttributeInfo info : ownAttributeInfos) {
            visibleColumnTypes.put(info.logicalName(), info.logicalType());
        }

        // This donor's OWN @Index.columns entries are validated against this
        // donor's own visible chain — its own @Attribute fields plus every ANCESTOR donor's, seeded
        // into
        // visibleAttributeNames just above — never against some SUBCLASS's fields (the design's
        // induction: a donor must not be able to name a column that only one subclass happens to
        // have).
        // Reuses TableHandler.validateIndexes verbatim (see that method's own Javadoc for both
        // subjects
        // it serves) rather than a donor-side copy: the "indexes" key is shared by @Table and
        // @TableSuperclass alike, so the same reader works against either compiled annotation.
        TableHandler.validateIndexes(
                tableSuperclass,
                visibleAttributeNames,
                visibleColumnTypes,
                violations,
                "this donor");

        if (!violations.isEmpty()) {
            throw new KekropDatabaseException(TableHandler.buildReport(donor, violations));
        }

        generateDonorMembers(
                ctx,
                donor,
                ownAttributeInfos,
                beforeInsertHook,
                beforeUpdateHook,
                beforeDeleteHook);
    }

    /**
     * validation 1: appends a violation when {@code donor}'s own IMMEDIATE
     * superclass resolves (tolerantly) to an {@code @Table}-annotated class. An unresolvable immediate
     * superclass is left unreported here — the same tri-state tolerance {@link
     * TableHandler#walkForUnannotatedGapViolation} already documents for this class of walk ("not
     * proven", not a failure).
     */
    private void validateImmediateSuperclassIsNotTable(
            @NotNull Context ctx,
            @NotNull KekropPlainClass donor,
            @NotNull List<String> violations) {
        KekropComplexType immediateSuperclassType = donor.getSuperClassType();
        if (immediateSuperclassType == null) {
            return;
        }
        KekropClass<?> immediateSuperclass =
                TableHandler.neighborOrNullIgnoringFailure(ctx, immediateSuperclassType.getName());
        if (immediateSuperclass != null
                && immediateSuperclass.getAnnotationMap().get(TableHandler.TABLE_TYPE) != null) {
            violations.add(
                    TableHandler.addressed(
                            "class " + donor.getQName(),
                            "extends "
                                    + immediateSuperclass.getQName()
                                    + ", which is @Table-annotated",
                            "a plain or @TableSuperclass superclass — a @TableSuperclass donor's immediate "
                                    + "superclass must not itself be @Table (that shape is inheritance mapping, "
                                    + "deliberately out of scope for this framework)"));
        }
    }

    /**
     * Generates this donor's own woven, {@code protected} attribute-chain members via {@link
     * Context#editClass}: {@link TableHandler#KEKROP_HYDRATE_ATTRIBUTES_METHOD}
     * (write side) and {@link TableHandler#KEKROP_ATTRIBUTE_VALUE_METHOD} (read side), each chaining into
     * this donor's own parent donor via {@code super} first when {@code donor}'s own immediate superclass
     * is itself a {@code @TableSuperclass} donor ({@link TableHandler#hasImmediateDonorSuperclass}) —
     * "each class in the chain carries its own generated code over its own declared fields, and chains to
     * its parent's via super" (design record). No {@link Context#createClass(String)} call is
     * ever made here: a donor has no table, no {@code TableMeta}, no {@code EntityAccess} shell.
     * <p>
     * <b>(defect fix) extension:</b> also generates this donor's own snapshot-copy
     * member, {@link TableHandler#KEKROP_COPY_SNAPSHOT_FIELDS_METHOD} — UNCONDITIONALLY, exactly like the
     * two attribute-chain members above, since this donor cannot know in advance whether some entity below
     * it will ever declare {@code @BeforeUpdate}.
     * <p>
     * <b>extension:</b> also generates this donor's own hook glue — {@code
     * kekropBeforeInsert}/{@code kekropBeforeUpdate}/{@code kekropBeforeDelete} — whenever THIS donor
     * itself declares the matching hook OR its own ancestor donor chain already carries one, mirroring
     * {@code TableHandler#generateHydrationMembers}'s entity-side generation exactly ({@code
     * generateHydrationMembers} is {@code private} to {@code TableHandler}, inaccessible from here — both
     * funnel through the SAME shared {@link TableHandler#buildKekropHookGlue}).
     */
    private void generateDonorMembers(
            @NotNull Context ctx,
            @NotNull KekropPlainClass donor,
            @NotNull List<TableHandler.AttributeInfo> ownAttributeInfos,
            @Nullable KekropPlainMethod beforeInsertHook,
            @Nullable KekropPlainMethod beforeUpdateHook,
            @Nullable KekropPlainMethod beforeDeleteHook) {
        KekropClassBuilder<?, ?, ?> rawBuilder = ctx.editClass();
        if (!(rawBuilder instanceof KekropPlainClassBuilder donorBuilder)) {
            // Unreachable in practice: donor was already confirmed a KekropPlainClass in handle(),
            // and
            // editClass() on the same class returns that class's own builder kind.
            throw new KekropDatabaseException(
                    "@TableSuperclass codegen requires a plain class builder; "
                            + donor.getQName()
                            + " did not yield one.");
        }

        boolean chainsToParentDonor = TableHandler.hasImmediateDonorSuperclass(ctx, donor);
        KekropComplexType immediateSuperclassType = donor.getSuperClassType();

        // protected void kekropHydrateAttributes(ResultSet row) throws SQLException —
        // [super.kekropHydrateAttributes(row);]
        // then one assignment per this donor's OWN @Attribute field, read off `row` via JdbcValues,
        // exactly
        // like TableHandler's own kekropFromRow per-field loop (buildJdbcReadCall is the SAME
        // shared call
        // builder), except the target is `this.field` (this donor's own fields on an
        // already-allocated
        // instance) rather than a freshly-allocated local variable.
        KekropMethodParameter rowParameter =
                new KekropMethodParameterBuilder("row", TableHandler.RESULT_SET_TYPE).build();
        KekropPlainMethodBuilder hydrateBuilder =
                new KekropPlainMethodBuilder(
                                TableHandler.KEKROP_HYDRATE_ATTRIBUTES_METHOD,
                                TableHandler.VOID_RETURN_TYPE)
                        .withOwnClass(donor)
                        .withAccessLevel(AccessLevel.PROTECTED)
                        .withThrowable(TableHandler.SQL_EXCEPTION_TYPE)
                        .withParameter(rowParameter);
        if (chainsToParentDonor) {
            KekropPlainMethod hydrateReference =
                    TableHandler.buildChainReferenceMethod(
                            Objects.requireNonNull(
                                            immediateSuperclassType,
                                            "chainsToParentDonor implies a non-null immediate superclass")
                                    .getName(),
                            TableHandler.KEKROP_HYDRATE_ATTRIBUTES_METHOD,
                            TableHandler.VOID_RETURN_TYPE,
                            TableHandler.RESULT_SET_TYPE);
            hydrateBuilder.withStatement(
                    new MethodInvocationExpressionBuilder()
                            .withTarget(new SuperExpressionBuilder().build())
                            .withMethod(hydrateReference)
                            .withArgument(
                                    new MethodParameterReferenceExpressionBuilder()
                                            .withMethodParameter(rowParameter)
                                            .build())
                            .build());
        }
        for (TableHandler.AttributeInfo info : ownAttributeInfos) {
            hydrateBuilder.withStatement(
                    new VariableAssignmentStatementBuilder()
                            .withTarget(
                                    new FieldAccessorExpressionBuilder()
                                            .withTarget(new ThisExpressionBuilder().build())
                                            .withField(info.field())
                                            .build())
                            .withValue(TableHandler.buildJdbcReadCall(info, rowParameter))
                            .build());
        }
        donorBuilder.withMethod(hydrateBuilder.build());

        // protected Object kekropAttributeValue(String attributeName) — the SAME reserved
        // name/shape an
        // entity generates: one own-field arm per this donor's OWN @Attribute field, then either
        // `return super.kekropAttributeValue(attributeName);` (this donor itself chains further up)
        // or
        // the shared unrecognized-name throw (this donor is the top of its own chain) —
        // appendAttributeValueTail's
        // shared shape, identical to TableHandler's own entity-side use of it.
        KekropMethodParameter attributeNameParameter =
                new KekropMethodParameterBuilder("attributeName", TableHandler.STRING_TYPE).build();
        KekropPlainMethodBuilder attributeValueBuilder =
                new KekropPlainMethodBuilder(
                                TableHandler.KEKROP_ATTRIBUTE_VALUE_METHOD,
                                TableHandler.OBJECT_RETURN_TYPE)
                        .withOwnClass(donor)
                        .withAccessLevel(AccessLevel.PROTECTED)
                        .withParameter(attributeNameParameter);
        TableHandler.appendAttributeValueFieldArms(
                attributeValueBuilder, ownAttributeInfos, attributeNameParameter);
        TableHandler.appendAttributeValueTail(
                attributeValueBuilder,
                attributeNameParameter,
                chainsToParentDonor,
                immediateSuperclassType,
                donor.getQName());
        donorBuilder.withMethod(attributeValueBuilder.build());

        // (defect fix): protected void kekropCopySnapshotFields(<Donor> target) —
        // [super.kekropCopySnapshotFields(target);] then one target.field = this.field assignment
        // per this
        // donor's OWN @Attribute field. Generated UNCONDITIONALLY, exactly like
        // kekropHydrateAttributes/
        // kekropAttributeValue above: this donor cannot know in advance whether some entity below
        // it will
        // ever declare @BeforeUpdate and therefore need to walk this chain. The target parameter is
        // typed
        // to THIS donor's own qualified name — every subclass instance (a further donor, or the
        // eventual
        // entity) satisfies it, so nothing here ever reaches into another class's fields; see
        // TableHandler#buildKekropRefreshSnapshot for the entity-side call into this chain.
        KekropComplexType snapshotTargetType =
                new KekropComplexTypeBuilder().withQName(donor.getQName()).build();
        KekropMethodParameter snapshotTargetParameter =
                new KekropMethodParameterBuilder("target", snapshotTargetType).build();
        KekropPlainMethodBuilder copySnapshotBuilder =
                new KekropPlainMethodBuilder(
                                TableHandler.KEKROP_COPY_SNAPSHOT_FIELDS_METHOD,
                                TableHandler.VOID_RETURN_TYPE)
                        .withOwnClass(donor)
                        .withAccessLevel(AccessLevel.PROTECTED)
                        .withParameter(snapshotTargetParameter);
        if (chainsToParentDonor) {
            KekropPlainMethod copySnapshotReference =
                    TableHandler.buildChainReferenceMethod(
                            Objects.requireNonNull(
                                            immediateSuperclassType,
                                            "chainsToParentDonor implies a non-null immediate superclass")
                                    .getName(),
                            TableHandler.KEKROP_COPY_SNAPSHOT_FIELDS_METHOD,
                            TableHandler.VOID_RETURN_TYPE,
                            immediateSuperclassType);
            copySnapshotBuilder.withStatement(
                    new MethodInvocationExpressionBuilder()
                            .withTarget(new SuperExpressionBuilder().build())
                            .withMethod(copySnapshotReference)
                            .withArgument(
                                    new MethodParameterReferenceExpressionBuilder()
                                            .withMethodParameter(snapshotTargetParameter)
                                            .build())
                            .build());
        }
        for (TableHandler.AttributeInfo info : ownAttributeInfos) {
            copySnapshotBuilder.withStatement(
                    new VariableAssignmentStatementBuilder()
                            .withTarget(
                                    new FieldAccessorExpressionBuilder()
                                            .withTarget(
                                                    new MethodParameterReferenceExpressionBuilder()
                                                            .withMethodParameter(
                                                                    snapshotTargetParameter)
                                                            .build())
                                            .withField(info.field())
                                            .build())
                            .withValue(
                                    TableHandler.snapshotCopyValue(
                                            info,
                                            new FieldAccessorExpressionBuilder()
                                                    .withTarget(new ThisExpressionBuilder().build())
                                                    .withField(info.field())
                                                    .build()))
                            .build());
        }
        donorBuilder.withMethod(copySnapshotBuilder.build());

        // This donor's own hook glue, generated whenever THIS donor itself
        // declares the matching hook OR its own ancestor donor chain already carries one — a donor
        // with
        // NEITHER pays nothing beyond the two attribute-chain members above. ancestorHookNames also
        // drives
        // buildKekropHookGlue's access-level/super-relay/double-fire-suppression decisions — see
        // its own
        // Javadoc (TableHandler#buildKekropHookGlue).
        TableHandler.DonorChainHookNames ancestorHookNames =
                TableHandler.collectDonorChainHookNames(ctx, immediateSuperclassType);

        boolean chainsBeforeInsert = ancestorHookNames.beforeInsert() != null;
        if (beforeInsertHook != null || chainsBeforeInsert) {
            // Name equality alone is not an override — isGenuineHookOverride
            // also checks the ancestor's own access level (and, for package-private, the package).
            boolean overridesAncestor =
                    beforeInsertHook != null
                            && TableHandler.isGenuineHookOverride(
                                    beforeInsertHook, donor, ancestorHookNames.beforeInsert());
            donorBuilder.withMethod(
                    TableHandler.buildKekropHookGlue(
                            donor,
                            TableHandler.KEKROP_BEFORE_INSERT_METHOD,
                            immediateSuperclassType,
                            chainsBeforeInsert,
                            true,
                            beforeInsertHook,
                            overridesAncestor,
                            null));
        }

        boolean chainsBeforeDelete = ancestorHookNames.beforeDelete() != null;
        if (beforeDeleteHook != null || chainsBeforeDelete) {
            // See the beforeInsert arm above for the rationale.
            boolean overridesAncestor =
                    beforeDeleteHook != null
                            && TableHandler.isGenuineHookOverride(
                                    beforeDeleteHook, donor, ancestorHookNames.beforeDelete());
            donorBuilder.withMethod(
                    TableHandler.buildKekropHookGlue(
                            donor,
                            TableHandler.KEKROP_BEFORE_DELETE_METHOD,
                            immediateSuperclassType,
                            chainsBeforeDelete,
                            true,
                            beforeDeleteHook,
                            overridesAncestor,
                            null));
        }

        // @BeforeUpdate never needs the override-suppression flag (see buildKekropHookGlue's
        // Javadoc): the
        // donor's own "old" parameter is always typed to the donor's OWN qualified name, so two
        // classes'
        // own @BeforeUpdate hooks can never share a descriptor.
        boolean chainsBeforeUpdate = ancestorHookNames.beforeUpdate() != null;
        if (beforeUpdateHook != null || chainsBeforeUpdate) {
            KekropComplexType donorType =
                    new KekropComplexTypeBuilder().withQName(donor.getQName()).build();
            KekropMethodParameter oldParameter =
                    new KekropMethodParameterBuilder("old", donorType).build();
            donorBuilder.withMethod(
                    TableHandler.buildKekropHookGlue(
                            donor,
                            TableHandler.KEKROP_BEFORE_UPDATE_METHOD,
                            immediateSuperclassType,
                            chainsBeforeUpdate,
                            true,
                            beforeUpdateHook,
                            false,
                            oldParameter));
        }
    }
}
