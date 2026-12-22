package org.kekrop.database.handler;

import com.google.auto.service.AutoService;
import java.lang.annotation.Annotation;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.BeforeDelete;
import org.kekrop.database.BeforeInsert;
import org.kekrop.database.BeforeUpdate;
import org.kekrop.database.ColumnType;
import org.kekrop.database.GinOperatorClass;
import org.kekrop.database.Index;
import org.kekrop.database.IndexMethod;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.Table;
import org.kekrop.database.TableSuperclass;
import org.kekrop.database.handler.changelog.ColumnShape;
import org.kekrop.database.handler.changelog.ForgottenEntryOracle;
import org.kekrop.database.handler.changelog.ModelDescription;
import org.kekrop.database.handler.changelog.SchemaChangeLogGenerator;
import org.kekrop.database.handler.changelog.SnapshotTable;
import org.kekrop.engine.Context;
import org.kekrop.engine.EngineException;
import org.kekrop.engine.Handler;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameter;
import org.kekrop.model.ast.annotation.parameter.map.ReadOnlyKekropAnnotationParameterMap;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.KekropClassBuilder;
import org.kekrop.model.ast.class_.enum_.KekropEnum;
import org.kekrop.model.ast.class_.enum_.KekropEnumConstant;
import org.kekrop.model.ast.class_.interface_.KekropInterface;
import org.kekrop.model.ast.class_.list.ReadOnlyKekropClassInterfaceList;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.cast.CastExpressionBuilder;
import org.kekrop.model.ast.expression.fieldaccessor.FieldAccessorExpressionBuilder;
import org.kekrop.model.ast.expression.literal.boolean_.BooleanLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.class_.ClassLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.enum_.EnumLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.null_.NullExpressionBuilder;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.methodinv.ExternalMethodInvocationExpressionBuilder;
import org.kekrop.model.ast.expression.methodinv.MethodInvocationExpressionBuilder;
import org.kekrop.model.ast.expression.methodparam.MethodParameterReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
import org.kekrop.model.ast.expression.newarr.NewArrayExpressionBuilder;
import org.kekrop.model.ast.expression.super_.SuperExpressionBuilder;
import org.kekrop.model.ast.expression.this_.ThisExpressionBuilder;
import org.kekrop.model.ast.field.KekropField;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.field.list.KekropFieldList;
import org.kekrop.model.ast.field.list.ReadOnlyKekropFieldList;
import org.kekrop.model.ast.field.localvar.KekropLocalVariable;
import org.kekrop.model.ast.field.localvar.KekropLocalVariableBuilder;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.method.constructor.KekropConstructor;
import org.kekrop.model.ast.method.constructor.KekropConstructorBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.if_.IfStatementBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.superconstructorinvocation.SuperConstructorInvocationBuilder;
import org.kekrop.model.ast.statement.throw_.ThrowStatementBuilder;
import org.kekrop.model.ast.statement.variable.assignment.VariableAssignmentStatementBuilder;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.array.KekropArrayType;
import org.kekrop.model.ast.type.array.KekropArrayTypeBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;
import org.kekrop.model.ast.type.variable.KekropTypeVariable;
import org.kekrop.model.ast.typeparam.KekropTypeParameter;
import org.kekrop.model.ast.typeparam.list.ReadOnlyKekropTypeParameterList;

/**
 * The build-time handler for {@link Table}-annotated entities (skeleton + mapping-glue
 * codegen).
 * <p>
 * {@link #handle(Context)} performs the build-time validation sweep recorded as the
 * contract (a primitive entity field; an inapplicable {@code length}/{@code precision}/{@code scale}
 * parameter per {@link ColumnType.ParameterKind}; an attribute whose logical name resolves to
 * {@code "id"}; a {@code references} attribute that is not {@code LONG}-typed or that targets a class
 * carrying no {@link Table}; an {@link Index#columns} entry naming an attribute that does not exist)
 * plus the additive validations: a missing accessible no-arg
 * constructor, a {@code final} {@code @Attribute} field, a user-declared member colliding with a
 * reserved {@code kekrop}-prefixed generated member name, two {@code @Attribute} fields resolving to
 * the same logical/column name, and a nested entity class (its binary name cannot derive a valid SQL identifier), plus the check that the
 * entity implements {@link KekropEntity} itself, directly or transitively via its superclass chain /
 * superinterfaces. All of the above are collected and reported as <b>one</b> addressed {@link
 * KekropDatabaseException} per entity ("complete in one pass").
 * <p>
 * When — and only when — an entity carries zero violations, {@link #handle(Context)} generates the
 * mapping glue: hydration members on the entity itself ({@link #KEKROP_FROM_ROW_METHOD}, {@link
 * #KEKROP_ATTRIBUTE_VALUE_METHOD}, {@link #KEKROP_WRITE_ID_METHOD}, the private {@link
 * #KEKROP_ID_FIELD} backing field), the per-entity {@code <Entity>KekropAccess} shell implementing the
 * {@code EntityAccess} seam, and that same entity's own generated {@code <Entity>KekropRegistrar}
 * ({@link #generateEntityRegistrar} — one registrar class per entity, never a shared,
 * accumulated one), plus the contract-method overrides, including
 * {@code deleteIfExists}:
 * a public {@code id}/{@code save}/{@code delete}/{@code deleteIfExists} override for each
 * {@link KekropEntity} contract method the entity does NOT already declare itself (per-method skip,
 * matched by name + parameter list). All generated bodies are built as model AST — see facts
 * DATABASE-HANDLER-VALIDATION-17 for the deliberately unchecked Java-field/logical-type
 * correspondence at codegen time.
 * <p>
 * <b>Change-tracking discipline.</b> {@link #handle(Context)} reads through {@link
 * Context#currentClass} and {@link Context#neighbor(String)} (never marking a class changed) for the
 * validation-only path, and additionally requests builders via {@link Context#editClass}/{@link
 * Context#createClass(String)} for the codegen path — mutating an {@code editClass} builder (or
 * creating one via {@code createClass}, born changed on creation) is what marks a class "changed" in
 * the engine (facts {@code FRAMEWORK-TRACKING-2}, {@code FRAMEWORK-TRACKING-3}), so an entity carrying at least one violation is left
 * byte-for-byte untouched (no builder is ever requested for it), matching the skeleton's
 * read-only guarantee on the failure path.
 * <p>Reporting granularity: {@code DATABASE-HANDLER-REPORTING-4}.
 * <p>Implicit version column: {@code DATABASE-HANDLER-VERSION-1}.
 * <p>Table-inheritance ban: {@code DATABASE-HANDLER-BAN-1}.
 */
@AutoService(Handler.class)
public class TableHandler implements Handler {

    /**
     * run-scoped accumulator: every successfully-validated {@code @Table}
     * entity's own column shapes this run, keyed by the {@link ForgottenEntryOracle#assumedPhysicalTableName}
     * physical table name — read once, in {@link #runComplete}, by {@code ForgottenEntryOracle.check}.
     * {@code HandlerLoader} constructs exactly ONE {@code TableHandler} per {@link
     * org.kekrop.engine.KekropEngine#run} and reuses it across every {@code @Table} dispatch this run
     * (identical reasoning the once-per-run latch this field's predecessor used relied on), so an
     * instance field accumulates correctly with no static (cross-run/cross-test) state to reset. Populated
     * ONLY on the zero-violations path (an entity carrying a violation never reaches codegen, and the build
     * already fails before {@link #runComplete} is ever reached, so an invalid entity never needs to
     * contribute here at all).
     */
    @NotNull private final Map<String, SnapshotTable> currentModelSnapshot = new LinkedHashMap<>();

    /**
     * The same shapes as {@link #currentModelSnapshot}, keyed by the LOGICAL (prefix-free) table name: what
     * this module publishes as its packaged table model description ({@code DATABASE-HANDLER-MODEL-1},
     * {@code DATABASE-HANDLER-MODEL-2}).
     */
    @NotNull private final Map<String, SnapshotTable> ownLogicalModel = new LinkedHashMap<>();

    /**
     * The qualified entity name behind each {@link #currentModelSnapshot} key, so a duplicate-table failure
     * can name this module's own entity as one origin ({@code DATABASE-HANDLER-MODEL-5}).
     */
    @NotNull private final Map<String, String> ownEntityNames = new LinkedHashMap<>();

    // --- Annotation types (structural matching, never classloaded)
    // ------------------------------------
    // TABLE_TYPE/ATTRIBUTE_TYPE/TABLE_SUPERCLASS_TYPE are package-private (not private):
    // TableSuperclassHandler, in this same package, structurally matches against the same three
    // annotation types this handler already builds, rather than declaring a second, drift-prone
    // copy.

    static final KekropComplexType TABLE_TYPE =
            new KekropComplexTypeBuilder().withQName(Table.class.getName()).build();
    static final KekropComplexType ATTRIBUTE_TYPE =
            new KekropComplexTypeBuilder().withQName(Attribute.class.getName()).build();

    /**
     * A donor class carries this annotation instead of {@link #TABLE_TYPE} —
     * matched structurally, exactly like every other annotation type in this section.
     */
    static final KekropComplexType TABLE_SUPERCLASS_TYPE =
            new KekropComplexTypeBuilder().withQName(TableSuperclass.class.getName()).build();

    // Package-private (not private): TableSuperclassHandler discovers/validates a donor's OWN
    // hooks against these same three annotation types, and TableHandler.collectDonorChainHookNames
    // (below)
    // walks a donor's declared methods against them too — never a second, drift-prone copy.
    static final KekropComplexType BEFORE_INSERT_TYPE =
            new KekropComplexTypeBuilder().withQName(BeforeInsert.class.getName()).build();
    static final KekropComplexType BEFORE_UPDATE_TYPE =
            new KekropComplexTypeBuilder().withQName(BeforeUpdate.class.getName()).build();
    static final KekropComplexType BEFORE_DELETE_TYPE =
            new KekropComplexTypeBuilder().withQName(BeforeDelete.class.getName()).build();

    // --- Generated member names — the reserved set --------------------------

    static final String KEKROP_ID_FIELD = "kekropId";
    static final String KEKROP_FROM_ROW_METHOD = "kekropFromRow";
    static final String KEKROP_ATTRIBUTE_VALUE_METHOD = "kekropAttributeValue";
    static final String KEKROP_WRITE_ID_METHOD = "kekropWriteId";

    // --- Hook-generated member names — reserved for EVERY @Table entity, whether
    // or not that particular entity declares a hook (same "always reserved" convention as the four
    // above),
    // so adding @BeforeUpdate later never turns a previously-legal field/method name into a
    // collision.
    static final String KEKROP_BEFORE_INSERT_METHOD = "kekropBeforeInsert";
    static final String KEKROP_BEFORE_UPDATE_METHOD = "kekropBeforeUpdate";
    static final String KEKROP_BEFORE_DELETE_METHOD = "kekropBeforeDelete";
    static final String KEKROP_SNAPSHOT_FIELD = "kekropSnapshot";
    static final String KEKROP_SNAPSHOT_VALUE_METHOD = "kekropSnapshotValue";
    static final String KEKROP_REFRESH_SNAPSHOT_METHOD = "kekropRefreshSnapshot";

    // --- Implicit version column — reserved for EVERY @Table entity, no
    // annotation: the hidden field plus its two accessors, mirroring the kekropId/kekropWriteId and
    // kekropSnapshot/kekropSnapshotValue shapes already established above. Unlike the id field, the
    // baked AttributeMeta this handler bakes for "version" also joins TableMeta.attributes() (see
    // buildVersionAttributeMetaExpression) so reconciliation creates/adds the column like any
    // other.
    static final String KEKROP_VERSION_FIELD = "kekropVersion";
    static final String KEKROP_VERSION_VALUE_METHOD = "kekropVersionValue";
    static final String KEKROP_WRITE_VERSION_METHOD = "kekropWriteVersion";

    /**
     * The framework-owned version column's fixed logical/column name — never user-configurable,
     * never derived from a Java field (there is no annotation and no backing {@code @Attribute}).
     */
    static final String VERSION_ATTRIBUTE_NAME = "version";

    // --- Implicit created_at/updated_at columns — UNLIKE
    // kekropVersion above, each hidden field/writer joins an entity only when its EFFECTIVE flag is
    // set —
    // its own @Table(createdAt = true)/@Table(updatedAt = true) (declaration half) OR-ed with any
    // @TableSuperclass donor's own createdAt/updatedAt anywhere up its chain (declaration half,
    // monotone-OR resolution — see resolveDonorChainTimestampFlags). Generated members still land
    // only on
    // the @Table entity itself, resolved against this ONE effective value (see validateAttribute's
    // own
    // createdAtFlag/updatedAtFlag parameters). No read accessor mirroring
    // kekropVersionValue exists: EntityAccess carries no createdAtValue()/updatedAtValue()
    // counterpart
    // to versionValue() — CrudExecutor never reads either back for conflict detection, only writes
    // them
    // — so only the two write accessors are reserved here.
    static final String KEKROP_CREATED_AT_FIELD = "kekropCreatedAt";
    static final String KEKROP_UPDATED_AT_FIELD = "kekropUpdatedAt";
    static final String KEKROP_WRITE_CREATED_AT_METHOD = "kekropWriteCreatedAt";
    static final String KEKROP_WRITE_UPDATED_AT_METHOD = "kekropWriteUpdatedAt";

    // --- Implicit external_id column — the third composition axis on the same
    // monotone-OR machinery, alongside created_at/updated_at above: the hidden field/writer joins
    // an
    // entity only when its EFFECTIVE externalId flag is set (its own @Table(externalId = true) OR
    // any
    // @TableSuperclass donor's own externalId() anywhere up its chain —
    // resolveDonorChainTimestampFlags,
    // widened). Unlike created_at/updated_at, no read accessor mirroring kekropVersionValue
    // exists here either — CrudExecutor never reads this back for conflict detection, only writes
    // it once
    // at INSERT — so only the write accessor is reserved here, plus the hidden field
    // itself.
    static final String KEKROP_EXTERNAL_ID_FIELD = "kekropExternalId";
    static final String KEKROP_WRITE_EXTERNAL_ID_METHOD = "kekropWriteExternalId";

    /**
     * The framework-owned external-id column's fixed logical/column name — never
     * user-configurable, never derived from a Java field (there is no annotation and no backing
     * {@code @Attribute}). Reserved for a user {@code @Attribute} ONLY when the matching {@code @Table}
     * flag is set on the SUBJECT entity — the same conditional-reservation shape {@link
     * #CREATED_AT_ATTRIBUTE_NAME}/{@link #UPDATED_AT_ATTRIBUTE_NAME} already establish, never {@link
     * #VERSION_ATTRIBUTE_NAME}'s unconditional ban.
     */
    static final String EXTERNAL_ID_ATTRIBUTE_NAME = "external_id";

    /**
     * The framework-owned external-id column's fixed {@code length} — the canonical UUIDv7 (RFC 9562)
     * lowercase hyphenated string is always exactly 36 characters, never {@link
     * ColumnType#defaultLength()}'s 255-character {@code STRING} default.
     */
    static final int EXTERNAL_ID_LENGTH = 36;

    /**
     * The framework-owned timestamp columns' fixed logical/column names — never
     * user-configurable, never derived from a Java field (there is no annotation and no backing
     * {@code @Attribute}). Reserved for a user {@code @Attribute} ONLY when the matching {@code @Table}
     * flag is set on the SAME entity — unlike {@link #VERSION_ATTRIBUTE_NAME}'s unconditional ban, a
     * user attribute resolving to either name is perfectly legal while the flag stays {@code false} (an
     * entity's own hand-stamped {@code created_at}/{@code updated_at} attributes are exactly this case),
     * and {@code org.kekrop.database.core.metadata.AttributeMeta}'s {@code createdAtColumn}/{@code
     * updatedAtColumn} markers — never the name — are what a downstream reader like {@code CrudExecutor}
     * keys on ({@code DATABASE-HANDLER-TIMESTAMP-6}). {@code AttributeMeta} lives in {@code
     * kekrop-database-core}, which this module depends on at test scope only — inaccessible from this
     * main-source javadoc's link resolution.
     */
    static final String CREATED_AT_ATTRIBUTE_NAME = "created_at";

    static final String UPDATED_AT_ATTRIBUTE_NAME = "updated_at";

    /**
     * The donor-chain attribute-hydration method — generated (protected) on
     * EVERY {@code @TableSuperclass} donor, and called (never overridden) from an entity's {@code
     * kekropFromRow} whenever its immediate superclass is a donor. Reserved UNCONDITIONALLY on both
     * kinds, following the same always-reserved convention the six hook names already
     * establish: a class that does not (yet) sit under a donor still cannot declare this name, so
     * inserting a donor above it later never turns a previously-legal member into a silent collision.
     */
    static final String KEKROP_HYDRATE_ATTRIBUTES_METHOD = "kekropHydrateAttributes";

    /**
     * (defect fix): the donor-chain snapshot-copy method — generated (protected) on
     * EVERY {@code @TableSuperclass} donor, UNCONDITIONALLY, exactly like {@link
     * #KEKROP_HYDRATE_ATTRIBUTES_METHOD} and {@link #KEKROP_ATTRIBUTE_VALUE_METHOD} above (a donor cannot
     * know in advance whether some entity below it will ever declare {@code @BeforeUpdate}). Copies this
     * donor's OWN {@code @Attribute} fields from {@code this} into the passed-in {@code target} — an
     * already-allocated instance of the donor's own type, satisfied by any subclass instance, so nothing
     * ever reaches into another class's fields — chaining into its own parent donor FIRST when one is
     * present. Called (never overridden) from an entity's {@code kekropRefreshSnapshot} whenever its
     * immediate superclass is a donor, before that entity copies its own fields. Reserved
     * UNCONDITIONALLY, following the same always-reserved convention {@link #KEKROP_HYDRATE_ATTRIBUTES_METHOD}
     * already establishes.
     */
    static final String KEKROP_COPY_SNAPSHOT_FIELDS_METHOD = "kekropCopySnapshotFields";

    /**
     * Every member name this handler generates on an entity (or, since on a
     * {@code @TableSuperclass} donor — {@link TableSuperclassHandler} reuses this same set); a user-declared
     * field or plain method sharing one of these names is the reserved-name validation.
     */
    static final Set<String> RESERVED_MEMBER_NAMES =
            Set.of(
                    KEKROP_ID_FIELD,
                    KEKROP_FROM_ROW_METHOD,
                    KEKROP_ATTRIBUTE_VALUE_METHOD,
                    KEKROP_WRITE_ID_METHOD,
                    KEKROP_BEFORE_INSERT_METHOD,
                    KEKROP_BEFORE_UPDATE_METHOD,
                    KEKROP_BEFORE_DELETE_METHOD,
                    KEKROP_SNAPSHOT_FIELD,
                    KEKROP_SNAPSHOT_VALUE_METHOD,
                    KEKROP_REFRESH_SNAPSHOT_METHOD,
                    KEKROP_VERSION_FIELD,
                    KEKROP_VERSION_VALUE_METHOD,
                    KEKROP_WRITE_VERSION_METHOD,
                    KEKROP_HYDRATE_ATTRIBUTES_METHOD,
                    KEKROP_COPY_SNAPSHOT_FIELDS_METHOD,
                    KEKROP_CREATED_AT_FIELD,
                    KEKROP_UPDATED_AT_FIELD,
                    KEKROP_WRITE_CREATED_AT_METHOD,
                    KEKROP_WRITE_UPDATED_AT_METHOD,
                    KEKROP_EXTERNAL_ID_FIELD,
                    KEKROP_WRITE_EXTERNAL_ID_METHOD);

    // --- Shared reference types for codegen
    // --------------------------------------------------------------

    // STRING_TYPE/RESULT_SET_TYPE/SQL_EXCEPTION_TYPE/GENERATED_SUPPORT_TYPE/KEKROP_DATABASE_EXCEPTION_TYPE
    // and, further below, VOID_RETURN_TYPE/OBJECT_RETURN_TYPE are package-private (not private):
    // TableSuperclassHandler builds the donor-side counterparts of kekropHydrateAttributes/
    // kekropAttributeValue with these exact same shared types, never a second, drift-prone copy.
    static final KekropComplexType STRING_TYPE =
            new KekropComplexTypeBuilder().withQName("java.lang.String").build();
    private static final KekropComplexType OBJECT_TYPE =
            new KekropComplexTypeBuilder().withQName("java.lang.Object").build();
    private static final KekropComplexType CLASS_TYPE =
            new KekropComplexTypeBuilder().withQName("java.lang.Class").build();

    /**
     * The ERASED return type of {@code JdbcValues.enumValue}'s own compiled signature ({@code
     * <E extends Enum<E>> E enumValue(ResultSet, String, Class<E>)}): its type parameter
     * erases to {@link Enum}, never the concrete enum class, so the generated read call declares this as
     * its {@code ExternalMethodInvocationExpression} return type, and {@link #buildJdbcEnumReadCall}
     * wraps it in an explicit reference-target cast ({@code DATABASE-HANDLER-ENUM-8}).
     */
    private static final KekropComplexType ENUM_TYPE =
            new KekropComplexTypeBuilder().withQName("java.lang.Enum").build();

    private static final KekropComplexType LONG_WRAPPER_TYPE =
            new KekropComplexTypeBuilder().withQName("java.lang.Long").build();
    private static final KekropComplexType INTEGER_TYPE =
            new KekropComplexTypeBuilder().withQName("java.lang.Integer").build();
    private static final KekropComplexType BOOLEAN_WRAPPER_TYPE =
            new KekropComplexTypeBuilder().withQName("java.lang.Boolean").build();
    private static final KekropComplexType BIG_DECIMAL_TYPE =
            new KekropComplexTypeBuilder().withQName("java.math.BigDecimal").build();
    private static final KekropComplexType INSTANT_TYPE =
            new KekropComplexTypeBuilder().withQName("java.time.Instant").build();
    private static final KekropComplexType UUID_TYPE =
            new KekropComplexTypeBuilder().withQName("java.util.UUID").build();
    private static final KekropComplexType LOCAL_DATE_TYPE =
            new KekropComplexTypeBuilder().withQName("java.time.LocalDate").build();
    static final KekropComplexType RESULT_SET_TYPE =
            new KekropComplexTypeBuilder().withQName("java.sql.ResultSet").build();
    static final KekropComplexType SQL_EXCEPTION_TYPE =
            new KekropComplexTypeBuilder().withQName("java.sql.SQLException").build();
    private static final KekropComplexType LIST_TYPE =
            new KekropComplexTypeBuilder().withQName("java.util.List").build();
    private static final KekropComplexType KEKROP_ENTITY_TYPE =
            new KekropComplexTypeBuilder().withQName("org.kekrop.database.KekropEntity").build();

    /**
     * The runtime call target: {@code
     * org.kekrop.database.core.KekropDatabase}. Not an {@code @link} — see {@link
     * #generateHydrationMembers}'s Javadoc for why: no main-sources dependency on {@code
     * kekrop-database-core} (test scope only). Unlike {@code GeneratedSupport}/{@code JdbcValues}
     * (deliberate indirections), a direct {@link ExternalMethodInvocationExpressionBuilder} call
     * against {@code KekropDatabase}/{@code KekropEntity} is expected to resolve fine at generation
     * time — both are ordinarily compiled classes on the run classpath, not a special case the write
     * side needs shielding.
     */
    private static final KekropComplexType KEKROP_DATABASE_TYPE =
            new KekropComplexTypeBuilder()
                    .withQName("org.kekrop.database.core.KekropDatabase")
                    .build();

    static final KekropComplexType KEKROP_DATABASE_EXCEPTION_TYPE =
            new KekropComplexTypeBuilder()
                    .withQName("org.kekrop.database.KekropDatabaseException")
                    .build();
    private static final KekropComplexType ENTITY_ACCESS_TYPE =
            new KekropComplexTypeBuilder()
                    .withQName("org.kekrop.database.core.metadata.EntityAccess")
                    .build();
    private static final KekropComplexType ENTITY_REGISTRY_TYPE =
            new KekropComplexTypeBuilder()
                    .withQName("org.kekrop.database.core.metadata.EntityRegistry")
                    .build();

    /**
     * The runtime SPI ({@code kekrop-database-core}'s {@code KekropEntityRegistrar}) every
     * generated per-entity registrar implements, so {@code KekropDatabase.open(...)}'s {@code
     * ServiceLoader} discovery can invoke it through a stable, reflection-free call target. See {@link
     * #generateEntityRegistrar} for the generated class this type is used on.
     */
    private static final KekropComplexType KEKROP_ENTITY_REGISTRAR_TYPE =
            new KekropComplexTypeBuilder()
                    .withQName("org.kekrop.database.core.metadata.KekropEntityRegistrar")
                    .build();

    private static final KekropComplexType TABLE_META_TYPE =
            new KekropComplexTypeBuilder()
                    .withQName("org.kekrop.database.core.metadata.TableMeta")
                    .build();
    private static final KekropComplexType ATTRIBUTE_META_TYPE =
            new KekropComplexTypeBuilder()
                    .withQName("org.kekrop.database.core.metadata.AttributeMeta")
                    .build();
    private static final KekropComplexType INDEX_META_TYPE =
            new KekropComplexTypeBuilder()
                    .withQName("org.kekrop.database.core.metadata.IndexMeta")
                    .build();
    private static final KekropComplexType JDBC_VALUES_TYPE =
            new KekropComplexTypeBuilder()
                    .withQName("org.kekrop.database.core.metadata.JdbcValues")
                    .build();

    /**
     * The javac-compiled helper the generated bodies call instead of {@code String.equals}, {@code
     * Arrays.asList} and direct map construction ({@code DATABASE-HANDLER-SUPPORT-1}): its static {@code
     * stringEquals(String, String)}, {@code listOf(Object[])} and {@code mapOf(String[], String[])}.
     */
    static final KekropComplexType GENERATED_SUPPORT_TYPE =
            new KekropComplexTypeBuilder()
                    .withQName("org.kekrop.database.core.metadata.GeneratedSupport")
                    .build();

    private static final KekropComplexType KEKROP_TYPE_ENUM_TYPE =
            new KekropComplexTypeBuilder().withQName(ColumnType.class.getName()).build();
    private static final KekropComplexType INDEX_METHOD_TYPE =
            new KekropComplexTypeBuilder().withQName(IndexMethod.class.getName()).build();
    private static final KekropComplexType GIN_OPERATOR_CLASS_TYPE =
            new KekropComplexTypeBuilder().withQName(GinOperatorClass.class.getName()).build();
    private static final KekropComplexType SCHEMA_MODE_TYPE =
            new KekropComplexTypeBuilder().withQName(SchemaMode.class.getName()).build();

    /** The erased {@code Object[]} parameter type {@code GeneratedSupport.listOf(Object[])} declares. */
    private static final KekropArrayType OBJECT_ARRAY_TYPE =
            new KekropArrayTypeBuilder().withType(OBJECT_TYPE).build();

    /** The {@code String[]} parameter type {@code GeneratedSupport.mapOf(String[], String[])} declares. */
    private static final KekropArrayType STRING_ARRAY_TYPE =
            new KekropArrayTypeBuilder().withType(STRING_TYPE).build();

    /** The {@code byte[]} a {@code BYTES} attribute reads and copies as. */
    private static final KekropArrayType BYTE_ARRAY_TYPE =
            new KekropArrayTypeBuilder()
                    .withType(
                            new KekropSimpleTypeBuilder()
                                    .withType(KekropSimpleType.SimpleTypeEnum.BYTE)
                                    .build())
                    .build();

    private static final KekropComplexType MAP_TYPE =
            new KekropComplexTypeBuilder().withQName("java.util.Map").build();

    private static final KekropSimpleType VOID_SIMPLE_TYPE =
            new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.VOID).build();
    private static final KekropSimpleType LONG_PRIMITIVE_TYPE =
            new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.LONG).build();
    private static final KekropSimpleType BOOLEAN_PRIMITIVE_TYPE =
            new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.BOOLEAN).build();

    static final KekropReturnType VOID_RETURN_TYPE =
            new KekropReturnTypeBuilder(VOID_SIMPLE_TYPE).build();
    static final KekropReturnType OBJECT_RETURN_TYPE =
            new KekropReturnTypeBuilder(OBJECT_TYPE).build();
    private static final KekropReturnType BOOLEAN_RETURN_TYPE =
            new KekropReturnTypeBuilder(BOOLEAN_PRIMITIVE_TYPE).build();
    private static final KekropReturnType LIST_RETURN_TYPE =
            new KekropReturnTypeBuilder(LIST_TYPE).build();
    private static final KekropReturnType MAP_RETURN_TYPE =
            new KekropReturnTypeBuilder(MAP_TYPE).build();
    private static final KekropReturnType KEKROP_ENTITY_RETURN_TYPE =
            new KekropReturnTypeBuilder(KEKROP_ENTITY_TYPE).build();

    /**
     * The return type of the {@code EntityAccess} shell's {@code kekropEntityType}: the
     * shell is co-located in the entity's OWN package and from-scratch classes are PUBLIC by construction
     * ({@link Context#createClass(String)}), so a class literal built here passes the JVM's link-time
     * access check even for a package-private entity — see {@link #generateEntityAccessShell}'s Javadoc.
     */
    private static final KekropReturnType CLASS_RETURN_TYPE =
            new KekropReturnTypeBuilder(CLASS_TYPE).build();

    /**
     * Returns the annotation type this handler owns and reacts to.
     *
     * @return the owned annotation type, never {@code null}
     */
    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return Table.class;
    }

    /**
     * Returns the annotation types whose handlers must run before this one. Empty: no ordering
     * dependency exists.
     *
     * @return the relative-order targets, never {@code null}; empty here
     */
    // Intentional SPI override carrying only Javadoc for the Handler contract (LoggableHandler
    // precedent).
    @SuppressWarnings("EmptyMethod")
    @NotNull
    @Override
    public Set<Class<? extends Annotation>> after() {
        return Handler.super.after();
    }

    /**
     * Performs the build-time validation sweep against the class currently being handled, then — only
     * when it carries zero violations — generates the mapping glue and, since
     * accumulates this entity's own column shapes into {@link #currentModelSnapshot} for {@link
     * #runComplete}'s own whole-build check.
     *
     * @param ctx the mediator giving access to the class model, its neighbors and its builders, never
     *            {@code null}
     * @throws KekropDatabaseException naming every violation found on this entity, addressed by field
     *                                 (or index location), reason and expectation, when at least one
     *                                 rule is broken
     */
    @Override
    public void handle(@NotNull Context ctx) {
        KekropClass<?> entityClass = ctx.currentClass();
        // Guaranteed by dispatch: handles() = Table.class and @Table's @Target(TYPE) rules out a
        // member-level trigger, so the class currently being handled always carries @Table.
        KekropAnnotation table =
                Objects.requireNonNull(
                        entityClass.getAnnotationMap().get(TABLE_TYPE),
                        "TableHandler invoked for "
                                + entityClass.getQName()
                                + ", which carries no @Table annotation");

        if (!(entityClass instanceof KekropPlainClass entity)) {
            // A @Table entity implements KekropEntity, which only a class (never an
            // interface/enum/record)
            // can do meaningfully; structurally out of contract, so failed fast here rather than
            // collected
            // as one more per-field violation.
            throw new KekropDatabaseException(
                    "@Table is only supported on a plain class; "
                            + entityClass.getQName()
                            + " is not a plain class (interface/enum/record @Table entities are unsupported).");
        }

        List<String> violations = new ArrayList<>();
        // Logical attribute name -> declaring field, used below to detect two of this entity's own
        // fields resolving to the same logical name, and then to seed visibleAttributeNames — the
        // chain-wide duplicate check and the @Index.columns() existence check consume that map, not
        // this one directly. Keyed by the explicit @Attribute.name() override when present, else
        // the
        // snake_case-of-the-field-name naming default (the SAME resolution the "attribute named
        // 'id'" check below uses) — see attributeLogicalName(...).
        Map<String, KekropField> attributesByLogicalName = new LinkedHashMap<>();
        // Resolved per-attribute facts, collected alongside validation so the codegen phase
        // (reached
        // only when violations is empty) never re-parses the annotation values a second time.
        List<AttributeInfo> attributeInfos = new ArrayList<>();

        // This entity's EFFECTIVE opt-in flags — its own
        // @Table flag OR-ed with every @TableSuperclass donor's own flag anywhere up its chain
        // (resolveDonorChainTimestampFlags implements the monotone-OR resolution rule: a
        // subclass may switch a flag ON that its donor left off, never OFF one a donor already
        // turned
        // on) — read/resolved ONCE here and threaded through both the validation sweep (the
        // reserved-name
        // ban below is conditional on the EFFECTIVE flag, not the entity's own alone) and the
        // codegen
        // phase (generateMappingGlue) — never re-read/re-resolved a second time. This is the ONE
        // place
        // checkReservedTimestampName's own Javadoc named in advance as the seam would widen.
        DonorChainTimestampFlags donorChainTimestampFlags =
                resolveDonorChainTimestampFlags(ctx, entity.getSuperClassType());
        // This entity's OWN @Table flag, read separately from the OR-ed effective value
        // below — threaded down alongside it so checkReservedTimestampName can tell an
        // apart-truthful
        // story about WHERE the effective flag actually came from (this entity's own annotation, a
        // donor
        // up the chain, or both), instead of always blaming "this entity's own @Table(...)".
        boolean ownCreatedAtFlag = readBooleanOrDefault(table.getValues(), "createdAt");
        boolean ownUpdatedAtFlag = readBooleanOrDefault(table.getValues(), "updatedAt");
        // This entity's OWN @Table(externalId = ...) flag, threaded exactly like
        // the two above.
        boolean ownExternalIdFlag = readBooleanOrDefault(table.getValues(), "externalId");
        boolean createdAtFlag = ownCreatedAtFlag || donorChainTimestampFlags.createdAt();
        boolean updatedAtFlag = ownUpdatedAtFlag || donorChainTimestampFlags.updatedAt();
        boolean externalIdFlag = ownExternalIdFlag || donorChainTimestampFlags.externalId();

        for (KekropField field : entity.getDeclaredFields()) {
            // Reserved-name check: a user-declared field colliding with a reserved generated name.
            if (RESERVED_MEMBER_NAMES.contains(field.getName())) {
                violations.add(
                        addressed(
                                "field '" + field.getName() + "'",
                                "collides with a reserved kekrop-prefixed generated member name",
                                "any other field name — '"
                                        + field.getName()
                                        + "' is reserved for a handler-generated "
                                        + "hydration member"));
            }

            KekropAnnotation attribute = field.getAnnotationMap().get(ATTRIBUTE_TYPE);
            if (attribute == null) {
                continue; // explicit persistence: an unannotated field is invisible to the
                // framework.
            }
            ReadOnlyKekropAnnotationParameterMap values = attribute.getValues();
            String logicalName = attributeLogicalName(field, values);
            // Duplicate-name check: two @Attribute fields must not resolve
            // to the SAME logical/column name — otherwise both are baked into TableMeta with a
            // duplicate
            // AttributeMeta.name(), kekropAttributeValue grows an unreachable duplicate `if` arm,
            // and
            // kekropFromRow hydrates two Java fields from the same ResultSet column, with no
            // build-time
            // or runtime diagnostic anywhere in that chain.
            KekropField previousField = attributesByLogicalName.put(logicalName, field);
            if (previousField != null) {
                violations.add(
                        addressed(
                                "field '" + field.getName() + "'",
                                "resolves to the logical attribute name '"
                                        + logicalName
                                        + "', already used by field '"
                                        + previousField.getName()
                                        + "'",
                                "a distinct logical attribute name — give one of the two fields an explicit "
                                        + "@Attribute(name = ...) override, or rename the Java field"));
            }
            validateAttribute(
                    ctx,
                    field,
                    values,
                    logicalName,
                    violations,
                    attributeInfos,
                    createdAtFlag,
                    updatedAtFlag,
                    ownCreatedAtFlag,
                    ownUpdatedAtFlag,
                    externalIdFlag,
                    ownExternalIdFlag);
            // DATABASE-HANDLER-VALIDATION-20: a @Table class cannot be extended by another @Table,
            // so
            // nobody could ever bind a parameter reference declared on its own field.
            String ownReferencesParameter = referencesParameterName(values);
            if (ownReferencesParameter != null) {
                violations.add(
                        addressed(
                                "field '" + field.getName() + "'",
                                "declares referencesParameter=\""
                                        + ownReferencesParameter
                                        + "\" on a field of the @Table "
                                        + "class itself",
                                "referencesParameter only on a @TableSuperclass donor's attribute — nothing can bind "
                                        + "the parameter of a @Table class's own field (use references for a fixed target)"));
            }
        }

        // Reserved-name check, method half: a user-declared plain method colliding with a reserved
        // generated name. Joined here by entity-lifecycle-hook discovery: a hook
        // is a DECLARED method (no superclass walk, mirroring @Attribute field collection) carrying
        // one of
        // the three hook annotations. Every discovered hook is independently validated below; a
        // method may
        // legitimately carry more than one hook annotation, so the three checks are not mutually
        // exclusive.
        KekropPlainMethod beforeInsertHook = null;
        KekropPlainMethod beforeUpdateHook = null;
        KekropPlainMethod beforeDeleteHook = null;
        for (KekropPlainMethod method : entity.getDeclaredMethods()) {
            if (RESERVED_MEMBER_NAMES.contains(method.getName())) {
                violations.add(
                        addressed(
                                "method '" + method.getName() + "'",
                                "collides with a reserved kekrop-prefixed generated member name",
                                "any other method name — '"
                                        + method.getName()
                                        + "' is reserved for a handler-generated "
                                        + "hydration member"));
            }

            if (method.getAnnotationMap().get(BEFORE_INSERT_TYPE) != null) {
                if (beforeInsertHook != null) {
                    violations.add(
                            addressed(
                                    "class " + entity.getQName(),
                                    "declares more than one @BeforeInsert method ('"
                                            + beforeInsertHook.getName()
                                            + "' and '"
                                            + method.getName()
                                            + "')",
                                    "at most one @BeforeInsert method per entity"));
                } else {
                    beforeInsertHook = method;
                }
                validateParameterlessHook(method, "@BeforeInsert", violations);
            }
            if (method.getAnnotationMap().get(BEFORE_DELETE_TYPE) != null) {
                if (beforeDeleteHook != null) {
                    violations.add(
                            addressed(
                                    "class " + entity.getQName(),
                                    "declares more than one @BeforeDelete method ('"
                                            + beforeDeleteHook.getName()
                                            + "' and '"
                                            + method.getName()
                                            + "')",
                                    "at most one @BeforeDelete method per entity"));
                } else {
                    beforeDeleteHook = method;
                }
                validateParameterlessHook(method, "@BeforeDelete", violations);
            }
            if (method.getAnnotationMap().get(BEFORE_UPDATE_TYPE) != null) {
                if (beforeUpdateHook != null) {
                    violations.add(
                            addressed(
                                    "class " + entity.getQName(),
                                    "declares more than one @BeforeUpdate method ('"
                                            + beforeUpdateHook.getName()
                                            + "' and '"
                                            + method.getName()
                                            + "')",
                                    "at most one @BeforeUpdate method per entity"));
                } else {
                    beforeUpdateHook = method;
                }
                validateBeforeUpdateHook(entity, method, violations);
            }
        }

        // The handled @Table class must implement org.kekrop.database.KekropEntity — otherwise
        // the generated save/delete overrides pass 'this' into a KekropEntity-typed parameter in
        // GENERATED bytecode (javac never sees the call), the JVM bytecode verifier defers the
        // interface
        // check (JVMS 4.10.1.2), and the one-word omission surfaces as undefined behavior at
        // runtime
        // instead of a build error. Reported ONLY for EntityReach.DOES_NOT_IMPLEMENT — the
        // reachable
        // hierarchy resolved COMPLETELY within this build and KekropEntity is genuinely absent: see
        // #reachOfKekropEntity's Javadoc for why an unresolvable ancestor must
        // NOT be reported as this same violation ("could not prove" must never fail legal code).
        //
        // The walk also threads a one-slot capture of the FIRST unresolvable ancestor it hits
        // (qName + swallowed EngineException cause where available); on an UNRESOLVED outcome that
        // capture
        // feeds the build-time WARN below instead of a violation — the silent half of the tri-state
        // posture the WARN is meant to close.
        UnresolvedAncestor[] firstUnresolvedAncestor = new UnresolvedAncestor[1];
        EntityReach entityReach =
                reachOfKekropEntity(ctx, entity, new HashSet<>(), firstUnresolvedAncestor);
        if (entityReach == EntityReach.DOES_NOT_IMPLEMENT) {
            violations.add(
                    addressed(
                            "class " + entity.getQName(),
                            "does not implement org.kekrop.database.KekropEntity",
                            "must implement org.kekrop.database.KekropEntity — every @Table entity is a KekropEntity, "
                                    + "directly or transitively via its superclass chain / superinterfaces"));
        } else if (entityReach == EntityReach.UNRESOLVED) {
            warnUnresolvedHierarchy(
                    ctx,
                    entity,
                    Objects.requireNonNull(
                            firstUnresolvedAncestor[0],
                            "EntityReach.UNRESOLVED implies at least one ancestor failed to resolve during the walk"));
        }

        // No-arg-constructor check: kekropFromRow instantiates through a no-arg constructor.
        if (!hasAccessibleNoArgConstructor(entity)) {
            violations.add(
                    addressed(
                            "class " + entity.getQName(),
                            "has no accessible no-arg constructor",
                            "a no-arg constructor — the generated kekropFromRow(ResultSet) instantiates through it"));
        }

        // Nested-class check: a nested class's binary name carries a '$'
        // (e.g. "Outer$Inner"), not a '.', so simpleNameOf(...)/tableLogicalName(...) would
        // silently
        // derive the invalid SQL identifier "outer$inner" for the table (and a dubious shell
        // qName). A
        // non-static nested class is already rejected by the no-arg-constructor check above (it
        // carries
        // an implicit enclosing-instance constructor parameter); this closes the remaining gap for
        // a
        // STATIC nested class, which a no-arg constructor does not rule out.
        if (entity.getQName().indexOf('$') >= 0) {
            violations.add(
                    addressed(
                            "class " + entity.getQName(),
                            "is a nested class (its binary name contains '$')",
                            "a top-level class — @Table on a nested class is unsupported, since its binary name "
                                    + "cannot derive a valid SQL table identifier"));
        }

        // ban 1: a @Table class extending another @Table class is inheritance
        // MAPPING (single-table / joined strategy with a discriminator) — deliberately out of scope
        // for
        // this framework. The agreed design is attribute/hook inheritance from a PLAIN (non-@Table)
        // superclass only. Checked against the IMMEDIATE superclass only — "extending another
        // @Table
        // class" names a direct relationship; whether some more distant ancestor also carries
        // @Table is
        // a violation of ITS OWN subclass, reported when that subclass is itself handled.
        validateSuperclassIsNotAlsoTable(ctx, entity, violations);

        // validation 2: an unannotated class between a @TableSuperclass donor
        // and this entity would silently drop that intervening class's own @Attribute fields.
        String gapViolation = walkForUnannotatedGapViolation(ctx, entity);
        if (gapViolation != null) {
            violations.add(gapViolation);
        }

        // validation 3: two attributes anywhere in the VISIBLE chain (this
        // entity's own fields, seeded here, plus every ancestor donor's own fields) must not
        // resolve to
        // the same logical/column name. attributesByLogicalName is keyed by the SAME logical-name
        // resolution collectDonorChainAttributeInfos uses for each donor's own fields, so the two
        // maps
        // stay comparable.
        Map<String, String> visibleAttributeNames = new LinkedHashMap<>();
        for (String logicalName : attributesByLogicalName.keySet()) {
            visibleAttributeNames.put(logicalName, entity.getQName());
        }
        // Collected unconditionally (even on the failure path, so the check above can fire) —
        // consumed by
        // codegen only once every violation, including this entity's own, is confirmed absent.
        // Threads
        // THIS entity's own createdAtFlag/updatedAtFlag through so a donor-contributed
        // 'created_at'/
        // 'updated_at' name is checked against THIS SUBJECT entity's own flags (see
        // checkReservedTimestampName's Javadoc for why a donor never carries either
        // flag itself but its contributed fields must still be checked against the entity that
        // inherits
        // them).
        List<AttributeInfo> donorChainAttributeInfos =
                collectDonorChainAttributeInfos(
                        ctx,
                        entity.getSuperClassType(),
                        violations,
                        visibleAttributeNames,
                        createdAtFlag,
                        updatedAtFlag,
                        ownCreatedAtFlag,
                        ownUpdatedAtFlag,
                        externalIdFlag,
                        ownExternalIdFlag,
                        true,
                        null);

        // The @Index.columns existence check must accept a
        // donor-contributed column, so it runs AFTER the chain above has been collected, against
        // visibleAttributeNames (this entity's own logical names plus every ancestor donor's)
        // rather than
        // attributesByLogicalName alone — the two maps are comparable by construction (both keyed
        // via
        // attributeLogicalName(...)), and visibleAttributeNames is now the complete visible set.
        // Logical types of every visible column (own fields plus the donor chain's), for the
        // GIN-over-JSONB
        // rule; a column whose own type failed to resolve is absent and reported elsewhere.
        Map<String, ColumnType> visibleColumnTypes = new LinkedHashMap<>();
        for (AttributeInfo info : donorChainAttributeInfos) {
            visibleColumnTypes.put(info.logicalName(), info.logicalType());
        }
        for (AttributeInfo info : attributeInfos) {
            visibleColumnTypes.put(info.logicalName(), info.logicalType());
        }
        validateIndexes(
                table, visibleAttributeNames, visibleColumnTypes, violations, "this entity");

        if (!violations.isEmpty()) {
            throw new KekropDatabaseException(buildReport(entity, violations));
        }

        // This entity's own @Index.columns was already checked above against
        // the full visible chain; a donor's OWN @Index.columns() was already checked at that
        // donor's OWN
        // TableSuperclassHandler build (never re-checked here — same "a donor's own correctness is
        // that
        // donor's own concern" stance collectDonorChainAttributeInfos already establishes for
        // attributes).
        // Only resolving the donor chain's already-valid index DEFINITIONS remains, so this is
        // collected
        // on the success path only, unlike donorChainAttributeInfos above (nothing here feeds a
        // check).
        List<IndexInfo> donorChainIndexInfos =
                collectDonorChainIndexInfos(ctx, entity.getSuperClassType());

        recordCurrentModelSnapshot(
                ctx,
                entity,
                table,
                attributeInfos,
                donorChainAttributeInfos,
                donorChainIndexInfos,
                createdAtFlag,
                updatedAtFlag,
                externalIdFlag);

        generateMappingGlue(
                ctx,
                entity,
                table,
                attributeInfos,
                donorChainAttributeInfos,
                donorChainIndexInfos,
                new HookInfo(beforeInsertHook, beforeUpdateHook, beforeDeleteHook),
                createdAtFlag,
                updatedAtFlag,
                externalIdFlag);
    }

    /**
     * Records this entity's own full table shape —
     * columns, indexes, foreign keys — into {@link #currentModelSnapshot}, keyed by {@link
     * ForgottenEntryOracle#assumedPhysicalTableName}. Mirrors {@link #buildAttributeMetaListExpression}'s/
     * {@link #buildIndexMetaListExpression}'s own composition FACTS (never their codegen) — donor-chain
     * attributes first, then the entity's own, then the always-present {@code version} column, then
     * {@code created_at}/{@code updated_at}/{@code external_id} iff their matching effective flag is set;
     * indexes are the SAME donor-chain-then-own merge (plus the {@code external_id} unique index) {@link
     * #buildIndexMetaListExpression} bakes — so the accumulated snapshot names EXACTLY what {@code
     * TableMeta} would bake for this entity, without re-deriving any AST expression to get there.
     */
    private void recordCurrentModelSnapshot(
            @NotNull Context ctx,
            @NotNull KekropPlainClass entity,
            @NotNull KekropAnnotation table,
            @NotNull List<AttributeInfo> attributeInfos,
            @NotNull List<AttributeInfo> donorChainAttributeInfos,
            @NotNull List<IndexInfo> donorChainIndexInfos,
            boolean createdAtFlag,
            boolean updatedAtFlag,
            boolean externalIdFlag) {
        String logicalTableName = tableLogicalName(entity.getQName(), table);
        String physicalTableName =
                ForgottenEntryOracle.assumedPhysicalTableName(ctx, logicalTableName);

        List<ColumnShape> columns = new ArrayList<>();
        List<SnapshotTable.ForeignKey> foreignKeys = new ArrayList<>();
        for (AttributeInfo info : donorChainAttributeInfos) {
            columns.add(columnShapeOf(info));
            addForeignKeyIfReference(ctx, info, foreignKeys);
        }
        for (AttributeInfo info : attributeInfos) {
            columns.add(columnShapeOf(info));
            addForeignKeyIfReference(ctx, info, foreignKeys);
        }
        // Mirrors buildVersionAttributeMetaExpression's own literal notNull=false (the version
        // column is
        // NOT NULL by construction at the database level, but this framework's own AttributeMeta
        // records it
        // notNull=false — never re-derived here, copied by value).
        columns.add(new ColumnShape(VERSION_ATTRIBUTE_NAME, ColumnType.LONG, -1, -1, -1, false));
        if (createdAtFlag) {
            columns.add(
                    new ColumnShape(
                            CREATED_AT_ATTRIBUTE_NAME, ColumnType.TIMESTAMP, -1, -1, -1, true));
        }
        if (updatedAtFlag) {
            columns.add(
                    new ColumnShape(
                            UPDATED_AT_ATTRIBUTE_NAME, ColumnType.TIMESTAMP, -1, -1, -1, true));
        }
        if (externalIdFlag) {
            columns.add(
                    new ColumnShape(
                            EXTERNAL_ID_ATTRIBUTE_NAME,
                            ColumnType.STRING,
                            EXTERNAL_ID_LENGTH,
                            -1,
                            -1,
                            true));
        }

        // Mirrors buildIndexMetaListExpression's own donor-chain-then-own merge (LinkedHashSet
        // dedup by
        // definitional equality) plus the external_id unique index appended last.
        LinkedHashSet<IndexInfo> mergedIndexInfos = new LinkedHashSet<>(donorChainIndexInfos);
        mergedIndexInfos.addAll(resolveIndexInfos(table));
        if (externalIdFlag) {
            mergedIndexInfos.add(IndexInfo.externalId());
        }
        List<SnapshotTable.Index> indexes = new ArrayList<>();
        for (IndexInfo info : mergedIndexInfos) {
            indexes.add(new SnapshotTable.Index(info.columns(), info.unique(), info.where()));
        }

        SnapshotTable shape = new SnapshotTable(columns, indexes, foreignKeys);
        currentModelSnapshot.put(physicalTableName, shape);
        ownLogicalModel.put(logicalTableName, shape);
        ownEntityNames.put(physicalTableName, entity.getQName());
    }

    /**
     * Resolves {@code info}'s own {@code references} relationship, if any, into a {@link
     * SnapshotTable.ForeignKey} — mirrors {@link #buildAttributeMetaExpression}'s own {@code
     * referenceTableExpression} resolution ({@link #resolveReferencedTableName}), reused as-is: the target
     * is guaranteed to carry {@code @Table} (codegen is reached only with zero violations), so this lookup
     * cannot fail here.
     */
    private static void addForeignKeyIfReference(
            @NotNull Context ctx,
            @NotNull AttributeInfo info,
            @NotNull List<SnapshotTable.ForeignKey> foreignKeys) {
        if (info.referencesTargetQName() != null) {
            String referencedTable = resolveReferencedTableName(ctx, info.referencesTargetQName());
            foreignKeys.add(new SnapshotTable.ForeignKey(info.logicalName(), referencedTable));
        }
    }

    /**
     * Bakes one {@link ColumnShape}, applying {@link ColumnType}'s own framework default for an
     * applicable-but-unspecified {@code length}/{@code precision}/{@code scale} — the identical
     * resolution {@link #buildAttributeMetaExpression} applies before baking the runtime {@code
     * AttributeMeta}, so the accumulated snapshot's own shape matches EXACTLY what gets baked, never the
     * raw, possibly-unresolved {@code -1} {@link AttributeInfo} itself carries for "unspecified".
     */
    @NotNull
    private static ColumnShape columnShapeOf(@NotNull AttributeInfo info) {
        ColumnType type = info.logicalType();
        int length =
                type.parameterKind() == ColumnType.ParameterKind.LENGTH
                        ? (info.length() == -1 ? type.defaultLength() : info.length())
                        : -1;
        int precision =
                type.parameterKind() == ColumnType.ParameterKind.PRECISION_SCALE
                        ? (info.precision() == -1 ? type.defaultPrecision() : info.precision())
                        : -1;
        int scale =
                type.parameterKind() == ColumnType.ParameterKind.PRECISION_SCALE
                        ? (info.scale() == -1 ? type.defaultScale() : info.scale())
                        : -1;
        return new ColumnShape(
                info.logicalName(),
                type,
                length,
                precision,
                scale,
                info.notNull(),
                info.collation());
    }

    /**
     * Runs, exactly once per run, after every {@code @Table} entity in this
     * build has already been dispatched to {@link #handle} — reads/validates/bakes the WHOLE {@code
     * kekrop/schema-changes/} tree ({@code SchemaChangeLogGenerator.generateAll(Context)}, moved here from
     * {@link #handle} — see that method's own history note) and runs the build-time forgotten-entry
     * oracle ({@link ForgottenEntryOracle#checkAll}) against {@link #currentModelSnapshot}, the WHOLE
     * current model this run accumulated. Fires even when this run matched ZERO {@code @Table} entities at
     * all (own "runs for every loaded handler, unconditionally" contract) — the exact database
     * whose migration story is entirely change-log-driven, with no {@code @Table} entity anywhere, that
     * {@link SchemaChangeLogGenerator}'s own former first-entity dispatch could never reach.
     *
     * @param ctx the run's shared mediator, never {@code null}
     * @throws KekropDatabaseException naming every schema-changes syntax/validation violation, every
     *                                 unexplained destructive difference between the change log and the
     *                                 current model (with suggested entry text), or a head-release
     *                                 convergence conflict
     */
    @Override
    public void runComplete(@NotNull Context ctx) {
        // Publish this module's own table shapes (a module without an entity publishes none; the
        // Maven
        // plugin removes a description an earlier run left, DATABASE-HANDLER-MODEL-3), then check
        // against the
        // WHOLE model: own entities plus every dependency module's published description
        // (DATABASE-HANDLER-MODEL-4).
        if (!ownLogicalModel.isEmpty()) {
            ctx.registerResource(
                    ModelDescription.RESOURCE_PATH, ModelDescription.render(ownLogicalModel));
        }
        ForgottenEntryOracle.checkAll(
                ctx, ModelDescription.merge(ctx, currentModelSnapshot, ownEntityNames));
    }

    /**
     * Validates a {@code @BeforeInsert}/{@code @BeforeDelete} hook method: no parameters, and a
     * non-static plain instance method ({@code DATABASE-HANDLER-HOOK-6}). Package-private
     * (not private): {@link TableSuperclassHandler} validates a donor's own hooks with this
     * exact same rule.
     */
    static void validateParameterlessHook(
            @NotNull KekropPlainMethod method,
            @NotNull String annotationLabel,
            @NotNull List<String> violations) {
        if (!method.getParameterList().isEmpty()) {
            violations.add(
                    addressed(
                            "method '" + method.getName() + "'",
                            "is declared "
                                    + annotationLabel
                                    + " with "
                                    + method.getParameterList().size()
                                    + " parameter(s)",
                            annotationLabel + " must be declared with no parameters"));
        }
        if (method.isStatic()) {
            violations.add(
                    addressed(
                            "method '" + method.getName() + "'",
                            "is declared " + annotationLabel + " on a static method",
                            annotationLabel
                                    + " must be a non-static instance method — a hook body reads 'this', a "
                                    + "member kind the engine's dispatch does not cover for a static method "
                                    + "(plain instance methods only)"));
        }
    }

    /**
     * Validates a {@code @BeforeUpdate} hook method: exactly one parameter, of the declaring entity's own
     * type, and a non-static plain instance method (see {@link #validateParameterlessHook}'s Javadoc for
     * why the static case is rejected). Package-private (not private): {@link
     * TableSuperclassHandler} validates a donor's own {@code @BeforeUpdate} hook with this exact same
     * rule, passing the donor itself as {@code entity} — its own parameter must be of the DONOR's own
     * type, exactly the same "the declaring class's own type" rule applied one layer down (this is also
     * why two classes' own {@code @BeforeUpdate} hooks can never share a descriptor — see {@link
     * #buildKekropHookGlue}'s Javadoc).
     */
    static void validateBeforeUpdateHook(
            @NotNull KekropPlainClass entity,
            @NotNull KekropPlainMethod method,
            @NotNull List<String> violations) {
        ReadOnlyKekropFieldList<KekropMethodParameter> parameters = method.getParameterList();
        if (parameters.size() != 1) {
            violations.add(
                    addressed(
                            "method '" + method.getName() + "'",
                            "is declared @BeforeUpdate with " + parameters.size() + " parameter(s)",
                            "@BeforeUpdate must be declared with exactly one parameter, of the declaring entity's "
                                    + "own type ('"
                                    + entity.getQName()
                                    + "')"));
        } else {
            KekropMethodParameter parameter = parameters.getFirst();
            if (!entity.getQName().equals(parameter.getType().getName())) {
                violations.add(
                        addressed(
                                "method '" + method.getName() + "'",
                                "declares its parameter with type '"
                                        + parameter.getType().getName()
                                        + "'",
                                "the declaring entity's own type ('" + entity.getQName() + "')"));
            }
        }
        if (method.isStatic()) {
            violations.add(
                    addressed(
                            "method '" + method.getName() + "'",
                            "is declared @BeforeUpdate on a static method",
                            "@BeforeUpdate must be a non-static instance method — a hook body reads 'this', a member "
                                    + "kind the engine's dispatch does not cover for a static method (plain instance "
                                    + "methods only)"));
        }
    }

    /**
     * The three entity-lifecycle hooks discovered on one entity, each {@code null} when the
     * entity declares none of that kind — consumed only by the codegen phase (reached with zero
     * violations). The typed snapshot copy and its backing field are generated iff {@link #beforeUpdate}
     * is non-{@code null}; this is the entire mechanism behind "an entity declaring no
     * {@code @BeforeUpdate} gets no hidden field, no copy method, no cost".
     */
    private record HookInfo(
            @Nullable KekropPlainMethod beforeInsert,
            @Nullable KekropPlainMethod beforeUpdate,
            @Nullable KekropPlainMethod beforeDelete) {}

    /**
     * Whether {@code entity} declares a constructor with zero parameters, at any access level — since
     * the generated {@code kekropFromRow} instantiates through it FROM WITHIN the same class (added via
     * {@link Context#editClass()}), even a {@code private} no-arg constructor is fully accessible.
     */
    private static boolean hasAccessibleNoArgConstructor(@NotNull KekropPlainClass entity) {
        for (KekropConstructor constructor : entity.getConstructorList()) {
            if (constructor.getParameterList().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /**
     * ban 1: appends a violation to {@code violations} when ANY ancestor in
     * {@code entity}'s superclass chain — not only the IMMEDIATE superclass (so
     * {@code @Table Base <- plain Middle <- @Table Leaf} is rejected too) — is itself a
     * {@code @Table} entity. Either shape is inheritance MAPPING (single-table / joined strategy with
     * a discriminator), deliberately out of scope for this framework (the design supports
     * attribute/hook inheritance from a plain, non-{@code @Table} superclass only): an intermediate
     * plain superclass changes nothing about that, it only moves the {@code @Table} ancestor one or
     * more hops away.
     * <p>
     * The walk ({@link #firstTableAncestorOrNull}) stops the moment it can no longer prove anything —
     * it reaches {@code java.lang.Object}, or hits an ancestor outside this build's compiled-output
     * folder — and reports NO violation for that entity, mirroring the {@link #neighborOrNull}
     * tri-state posture of never failing legal code on an ancestor this walk cannot prove anything
     * about. This is deliberately not surfaced as a build-time WARN: {@code DATABASE-HANDLER-BAN-4}.
     */
    private void validateSuperclassIsNotAlsoTable(
            @NotNull Context ctx,
            @NotNull KekropPlainClass entity,
            @NotNull List<String> violations) {
        KekropClass<?> tableAncestor = firstTableAncestorOrNull(ctx, entity);
        if (tableAncestor != null) {
            violations.add(
                    addressed(
                            "class " + entity.getQName(),
                            "extends "
                                    + tableAncestor.getQName()
                                    + " (via its superclass chain), which is itself "
                                    + "a @Table entity",
                            "a plain (non-@Table) superclass — a @Table class extending another @Table class, "
                                    + "whether directly or through one or more intermediate plain superclasses, is "
                                    + "inheritance mapping (single-table/joined strategy with a discriminator), "
                                    + "deliberately out of scope for this framework; move any shared attributes/hooks "
                                    + "into a plain (non-@Table) superclass instead"));
        }
    }

    /**
     * Walks {@code entity}'s superclass chain, one hop at a time starting at its IMMEDIATE superclass,
     * looking for the first ancestor annotated {@code @Table} — the
     * transitive counterpart of the immediate-superclass check (a plain
     * intermediate superclass must not shield a {@code @Table} ancestor further up the chain).
     * <p>
     * Stops and returns {@code null} — "not proven {@code @Table}", never a violation — the moment the
     * chain reaches {@code java.lang.Object} (a {@code null} {@link KekropPlainClass#getSuperClassType})
     * or an ancestor this build cannot resolve (see this method's caller's Javadoc for why an
     * unresolvable ancestor is never treated as a violation). A resolved ancestor that is not itself a
     * {@link KekropPlainClass} (an {@code enum}/{@code record}/annotation type reached via a malformed
     * or synthetic hierarchy) has no further superclass to walk and likewise stops the search.
     * {@code visited} guards against a cyclic or self-referential compiled hierarchy — defensive, since
     * the JVM itself never allows one — so the walk is always guaranteed to terminate.
     */
    @Nullable
    private KekropClass<?> firstTableAncestorOrNull(
            @NotNull Context ctx, @NotNull KekropPlainClass entity) {
        Set<String> visited = new HashSet<>();
        visited.add(entity.getQName());
        KekropComplexType superClassType = entity.getSuperClassType();
        while (superClassType != null) {
            if (!visited.add(superClassType.getName())) {
                return null; // cyclic/self-referential compiled hierarchy — no new information,
                // stop.
            }
            KekropClass<?> superClass =
                    neighborOrNullIgnoringFailure(ctx, superClassType.getName());
            if (superClass == null) {
                return null; // unresolvable ancestor — "not proven @Table", the tri-state posture.
            }
            if (superClass.getAnnotationMap().get(TABLE_TYPE) != null) {
                return superClass;
            }
            if (!(superClass instanceof KekropPlainClass superPlainClass)) {
                return null; // no further superclass to walk from a non-plain ancestor.
            }
            superClassType = superPlainClass.getSuperClassType();
        }
        return null; // reached java.lang.Object with nothing found.
    }

    /**
     * {@link Context#neighbor(String)}, returning {@code null} instead of throwing when {@code qName} is
     * not resolvable from this build's compiled-output folder. Deliberately distinct from {@link
     * #neighborOrNull} (variant): this one carries no {@code firstUnresolvedAncestor}
     * capture and feeds no WARN — see {@link #validateSuperclassIsNotAlsoTable}'s Javadoc for why an
     * unresolvable ancestor is silently skipped here rather than reported. Package-private (not
     * private): {@link TableSuperclassHandler} reuses this exact tolerant lookup for its own upward
     * walks.
     */
    @Nullable
    static KekropClass<?> neighborOrNullIgnoringFailure(
            @NotNull Context ctx, @NotNull String qName) {
        try {
            return ctx.neighbor(qName);
        } catch (EngineException e) {
            return null;
        }
    }

    // =====================================================================================================
    // — attribute inheritance via @TableSuperclass: shared helpers reused by both
    // this handler (the entity side) and TableSuperclassHandler (the donor side). "Each class in
    // the
    // chain carries its own generated code over its own declared fields, and chains to its parent's
    // via
    // super" (design record) — these helpers only ever resolve an IMMEDIATE superclass or walk
    // one hop at a time, exactly like the table-inheritance-ban walk above; nothing here
    // enumerates.
    // =====================================================================================================

    /**
     * Whether {@code class_}'s IMMEDIATE superclass resolves (tolerantly — see {@link
     * #neighborOrNullIgnoringFailure}) to a {@code @TableSuperclass} donor. Used both to decide whether
     * an entity's {@code kekropFromRow}/{@code kekropAttributeValue} must chain into the donor (this
     * handler) and whether a donor's own generated members must chain to THEIR parent donor in turn
     * ({@link TableSuperclassHandler}) — the same by-name, single-hop test either way.
     */
    static boolean hasImmediateDonorSuperclass(
            @NotNull Context ctx, @NotNull KekropPlainClass class_) {
        KekropComplexType superClassType = class_.getSuperClassType();
        if (superClassType == null) {
            return false;
        }
        KekropClass<?> superClass = neighborOrNullIgnoringFailure(ctx, superClassType.getName());
        return superClass != null
                && superClass.getAnnotationMap().get(TABLE_SUPERCLASS_TYPE) != null;
    }

    /**
     * validation 2: a plain, unannotated class sitting BETWEEN a
     * {@code @TableSuperclass} donor and {@code class_} is a build error — that intervening class's own
     * {@code @Attribute} fields would be silently dropped, since no handler ever touches an unannotated class.
     * Walks up from {@code class_}'s IMMEDIATE superclass only while each ancestor is unannotated,
     * stopping at the first annotated ancestor (or {@code java.lang.Object}); a violation fires only
     * when that first annotated ancestor turns out to be a donor AND at least one unannotated hop was
     * crossed to reach it — a direct donor link (no gap at all) is exactly what {@link
     * #hasImmediateDonorSuperclass} already treats as the normal, chaining case. Mirrors the tri-state
     * tolerance {@link #firstTableAncestorOrNull} already established for this same kind of walk: an
     * unresolvable ancestor anywhere along the way stops the walk with NO violation ("not proven", not a
     * failure) rather than a WARN — the common, legal cross-module case where the intervening class's
     * own build has not happened yet from this build's point of view is not a residual worth flagging.
     * <p>
     * @return an addressed violation line, or {@code null} when the chain is clean
     */
    @Nullable
    static String walkForUnannotatedGapViolation(
            @NotNull Context ctx, @NotNull KekropPlainClass class_) {
        KekropComplexType current = class_.getSuperClassType();
        boolean crossedGap = false;
        Set<String> visited = new HashSet<>();
        visited.add(class_.getQName());
        while (current != null) {
            if (!visited.add(current.getName())) {
                return null; // cyclic/self-referential compiled hierarchy — defensive, stop.
            }
            KekropClass<?> ancestor = neighborOrNullIgnoringFailure(ctx, current.getName());
            if (ancestor == null) {
                return null; // unresolvable ancestor — "not proven", tolerant (see this method's
                // Javadoc).
            }
            if (ancestor.getAnnotationMap().get(TABLE_SUPERCLASS_TYPE) != null) {
                if (crossedGap) {
                    return addressed(
                            "class " + class_.getQName(),
                            "reaches the @TableSuperclass donor "
                                    + ancestor.getQName()
                                    + " only through one or more unannotated classes in between",
                            "mark every intervening class @TableSuperclass too, or do not inherit through it "
                                    + "— an unannotated class between a donor and this class would silently "
                                    + "drop that intervening class's own @Attribute fields");
                }
                return null; // a direct donor link — no gap, the ordinary chaining case.
            }
            if (ancestor.getAnnotationMap().get(TABLE_TYPE) != null) {
                return null; // not this check's concern (the table-inheritance ban / the donor's
                // own
                // "immediate superclass must not be @Table" check cover an @Table ancestor).
            }
            if (!(ancestor instanceof KekropPlainClass ancestorPlain)) {
                return null; // no further superclass to walk from a non-plain ancestor.
            }
            crossedGap = true;
            current = ancestorPlain.getSuperClassType();
        }
        return null; // reached java.lang.Object with nothing found.
    }

    /**
     * validation 3 + codegen input: walks the {@code @TableSuperclass} donor
     * chain reachable from {@code immediateSuperclassType} by IMMEDIATE super-links only (stopping the
     * instant an ancestor is not itself a donor, is unresolvable, or is reached — the walk never
     * enumerates), resolving each visited donor's own declared {@code @Attribute} fields via the SAME
     * {@link #validateAttribute} resolution every entity's own fields already go through (donor
     * correctness is that donor's OWN handler's responsibility, at that donor's own build — see
     * DATABASE-HANDLER-DONOR-6; this walk only re-derives the RESOLVED facts, it never
     * re-reports a donor's own violation against a different class). Returns the ancestor chain in
     * TOP-DOWN order (the topmost donor's own attributes first) — the order {@link
     * #buildAttributeMetaListExpression} bakes them in.
     * <p>
     * Also performs the visible-chain half of validation 3: every resolved logical name is checked
     * against {@code visibleNames} (seeded by the caller with the subject class's own attribute names)
     * before being added, appending an addressed violation to {@code violations} on a collision instead
     * of silently overwriting — mirroring this handler's own duplicate-name check on a single class's
     * fields, extended across the whole visible chain.
     * <p>
     * <b>Never returns a donor-owned {@link AttributeInfo#field} to anything other than a baking
     * call.</b> Every {@link AttributeInfo} this method returns carries the DONOR's own {@link
     * KekropField} — correct for {@link #buildAttributeMetaExpression} (which never touches {@code
     * .field}), but never safe to feed into an entity's own field-touching codegen ({@code
     * kekropFromRow}'s per-field loop, {@code kekropAttributeValue}'s own-field arms, {@code
     * kekropRefreshSnapshot}) — those stay scoped to the subject class's OWN {@code attributeInfos}
     * list, entirely unaffected by this method. The one consumer outside baking that DOES read this list
     * is {@code buildFieldNamesMapExpression}: it reads only {@code field.getName} and
     * {@code logicalName}, both plain strings, and never emits code that touches the donor's field.
     * <p>
     * <b>defect fix, widened.</b> Every visited donor's own declared
     * field is ALSO checked, here, against {@code subjectCreatedAtFlag}/{@code subjectUpdatedAtFlag} —
     * the SUBJECT class's own EFFECTIVE (monotone-OR, {@link #resolveDonorChainTimestampFlags})
     * resolved flag value(s), threaded down through the recursion unchanged rather than re-read/re-resolved
     * at each hop. Since a donor DOES carry its own {@code @TableSuperclass}
     * {@code createdAt}/{@code updatedAt} pair, but that pair is folded into the effective value at the
     * ONE resolution point in {@link #handle(Context)} before this method is ever called — the {@code
     * validateAttribute} call a few lines below still keeps passing {@code false, false} for a donor's OWN
     * field-shape correctness (that donor's own concern, unrelated to any subject's effective flag). A
     * donor-contributed logical name is plainly visible on whichever entity ends up extending it, and that
     * entity's EFFECTIVE flag is exactly what makes the name reserved — checked and reported here,
     * addressed by field AND donor, so "your own class declares nothing wrong" is never the reader's
     * confusing first guess. The caller at {@link TableSuperclassHandler} (validating a donor's own
     * ancestor chain, not any entity) still passes {@code false} for every subject flag here — a donor being
     * validated at its OWN build is not itself a subject with an effective flag; the reserved-name check
     * against its own contributed fields is deferred entirely to whichever entity eventually extends it
     * (unchanged by — see this class's own Javadoc "the ONE resolution point" note).
     * {@code subjectOwnCreatedAtFlag}/{@code subjectOwnUpdatedAtFlag} carry the subject
     * class's OWN {@code @Table(...)} value alone, threaded through unchanged for the same reason
     * {@code subjectCreatedAtFlag}/{@code subjectUpdatedAtFlag} are — see {@link
     * #checkReservedTimestampName}'s own Javadoc for what they let the reported message say.
     * <p>
     * {@code resolveBindings} is {@code true} only for a subject ENTITY's own build: each donor
     * attribute's {@code referencesParameter} is then resolved through the chain of generic superclass
     * signatures ({@code callerBindings} carries the child class's bindings, {@code null} at the entity
     * itself) into the attribute's reference target, with entity-build errors
     * (DATABASE-HANDLER-VALIDATION-21) added to {@code violations}. A donor validating its own ancestor
     * chain passes {@code false} and {@code null}: it binds nothing, so a parameter reference stays
     * unresolved (a {@code null} reference target) in what it gets back.
     *
     * @param resolveBindings {@code true} to resolve each {@code referencesParameter} (an entity's build),
     *                        {@code false} to leave it unresolved (a donor's own ancestor-chain check).
     * @param callerBindings  the type arguments the child class's own type parameters were bound to, by
     *                        parameter name, for substituting a pass-through type variable; {@code null}
     *                        at the entity itself, whose own type variables stay variables. Ignored
     *                        unless {@code resolveBindings}.
     * @return the donor-contributed attributes in top-down order, never {@code null}
     */
    @NotNull
    static List<AttributeInfo> collectDonorChainAttributeInfos(
            @NotNull Context ctx,
            @Nullable KekropComplexType immediateSuperclassType,
            @NotNull List<String> violations,
            @NotNull Map<String, String> visibleNames,
            boolean subjectCreatedAtFlag,
            boolean subjectUpdatedAtFlag,
            boolean subjectOwnCreatedAtFlag,
            boolean subjectOwnUpdatedAtFlag,
            boolean subjectExternalIdFlag,
            boolean subjectOwnExternalIdFlag,
            boolean resolveBindings,
            @Nullable Map<String, KekropType> callerBindings) {
        if (immediateSuperclassType == null) {
            return List.of();
        }
        KekropClass<?> superClass =
                neighborOrNullIgnoringFailure(ctx, immediateSuperclassType.getName());
        if (!(superClass instanceof KekropPlainClass donor)
                || donor.getAnnotationMap().get(TABLE_SUPERCLASS_TYPE) == null) {
            return List.of(); // plain, @Table, or unresolvable — nothing to contribute (tri-state
            // tolerant).
        }

        // This donor's type-parameter bindings as the subject entity's chain sees them (only when
        // resolving).
        Map<String, KekropType> bindings =
                resolveBindings
                        ? donorBindings(donor, immediateSuperclassType, callerBindings)
                        : Map.of();
        // Ancestors of THIS donor first (top-down order), then this donor's own attributes.
        List<AttributeInfo> result =
                new ArrayList<>(
                        collectDonorChainAttributeInfos(
                                ctx,
                                donor.getSuperClassType(),
                                violations,
                                visibleNames,
                                subjectCreatedAtFlag,
                                subjectUpdatedAtFlag,
                                subjectOwnCreatedAtFlag,
                                subjectOwnUpdatedAtFlag,
                                subjectExternalIdFlag,
                                subjectOwnExternalIdFlag,
                                resolveBindings,
                                bindings));
        for (KekropField field : donor.getDeclaredFields()) {
            KekropAnnotation attribute = field.getAnnotationMap().get(ATTRIBUTE_TYPE);
            if (attribute == null) {
                continue;
            }
            String logicalName = attributeLogicalName(field, attribute.getValues());
            // defect fix (extended to externalId): checked
            // against the SUBJECT's own flags (never the donor's — see this method's own Javadoc
            // above),
            // independently of the duplicate-name check just below — a donor-contributed name can
            // be
            // reserved-colliding without being duplicated, and vice versa.
            checkReservedTimestampName(
                    "field '"
                            + field.getName()
                            + "' on "
                            + donor.getQName()
                            + " (contributed via @TableSuperclass)",
                    logicalName,
                    subjectCreatedAtFlag,
                    subjectUpdatedAtFlag,
                    subjectOwnCreatedAtFlag,
                    subjectOwnUpdatedAtFlag,
                    subjectExternalIdFlag,
                    subjectOwnExternalIdFlag,
                    violations);
            String previousOwner = visibleNames.put(logicalName, donor.getQName());
            if (previousOwner != null) {
                violations.add(
                        addressed(
                                "field '" + field.getName() + "' on " + donor.getQName(),
                                "resolves to the logical attribute name '"
                                        + logicalName
                                        + "', already used by '"
                                        + previousOwner
                                        + "' elsewhere in the visible donor chain",
                                "a distinct logical attribute name across the whole visible chain — give one of the "
                                        + "two attributes an explicit @Attribute(name = ...) override, or rename the "
                                        + "Java field"));
                continue; // don't also bake a colliding duplicate into TableMeta.
            }
            // Thrown-away violations: a donor's own per-field correctness is validated (and
            // reported, if
            // broken) by that donor's OWN TableSuperclassHandler dispatch, at that donor's own
            // build —
            // never re-reported here against a different subject class. Only the resolved
            // AttributeInfo
            // this call also produces is kept.
            List<String> ignoredFieldViolations = new ArrayList<>();
            List<AttributeInfo> resolved = new ArrayList<>();
            // A donor never carries @Table's createdAt/updatedAt/externalId flags itself (they are
            // @Table-only members) — always false, false, false, false, false, false here (see
            // validateAttribute's own Javadoc note above); the SUBJECT-flag check against this same
            // field
            // already ran above, against the real violations.
            validateAttribute(
                    ctx,
                    field,
                    attribute.getValues(),
                    logicalName,
                    ignoredFieldViolations,
                    resolved,
                    false,
                    false,
                    false,
                    false,
                    false,
                    false);
            if (!resolved.isEmpty()) {
                AttributeInfo info = resolved.getFirst();
                String parameterName =
                        resolveBindings ? referencesParameterName(attribute.getValues()) : null;
                if (parameterName != null) {
                    // Feeds the existing fixed-references path (VALIDATION-7, META-4); null after a
                    // violation.
                    info =
                            new AttributeInfo(
                                    info.field(),
                                    info.logicalName(),
                                    info.logicalType(),
                                    info.length(),
                                    info.precision(),
                                    info.scale(),
                                    info.notNull(),
                                    resolveParameterReference(
                                            ctx, donor, field, parameterName, bindings, violations),
                                    info.collation());
                }
                result.add(info);
            }
        }
        return result;
    }

    /**
     * Walks the {@code @TableSuperclass} donor chain reachable from {@code
     * immediateSuperclassType} by IMMEDIATE super-links only — the same one-hop-at-a-time, tri-state-
     * tolerant walk {@link #collectDonorChainAttributeInfos} already establishes for attributes — resolving
     * each visited donor's own declared {@code @Index} definitions (top-down order: the topmost donor's
     * indexes first, the same order {@link #buildIndexMetaListExpression} bakes {@link
     * #collectDonorChainAttributeInfos}'s own result in). Collects RESOLVED {@link IndexInfo} values only —
     * no violations list, because a donor's own {@code @Index.columns} existence check already ran, and
     * already failed the build if broken, at that donor's OWN {@code TableSuperclassHandler} dispatch (the
     * same "a donor's own correctness is that donor's own concern" stance {@link
     * #collectDonorChainAttributeInfos} already establishes for attributes) — this walk only re-derives the
     * already-valid definitions, it never re-validates them against a different subject class.
     */
    @NotNull
    static List<IndexInfo> collectDonorChainIndexInfos(
            @NotNull Context ctx, @Nullable KekropComplexType immediateSuperclassType) {
        if (immediateSuperclassType == null) {
            return List.of();
        }
        KekropClass<?> superClass =
                neighborOrNullIgnoringFailure(ctx, immediateSuperclassType.getName());
        if (!(superClass instanceof KekropPlainClass donor)) {
            return List.of(); // plain or unresolvable — nothing to contribute (tri-state tolerant).
        }
        // Fetched once and reused below (rather than a second donor.getAnnotationMap().get(...)
        // call) so
        // the null-check and the dereference share the SAME value — makes the invariant explicit
        // instead
        // of merely relying on two lookups of the same immutable key happening to agree.
        KekropAnnotation tableSuperclass = donor.getAnnotationMap().get(TABLE_SUPERCLASS_TYPE);
        if (tableSuperclass == null) {
            return List.of(); // @Table — nothing to contribute (tri-state tolerant).
        }
        List<IndexInfo> result =
                new ArrayList<>(collectDonorChainIndexInfos(ctx, donor.getSuperClassType()));
        result.addAll(resolveIndexInfos(tableSuperclass));
        return result;
    }

    /**
     * Resolves every {@code @Index} element of an annotation's {@code indexes} parameter (present on
     * BOTH {@link Table#indexes} and, since {@link TableSuperclass#indexes} — the same
     * key, so one reader serves both annotation types) into an {@link IndexInfo}, or {@code List.of}
     * when the parameter was left at its default {@code {}} (never stored in bytecode).
     */
    @NotNull
    private static List<IndexInfo> resolveIndexInfos(@NotNull KekropAnnotation annotation) {
        KekropAnnotationParameter indexesParameter = annotation.getValues().get("indexes");
        if (indexesParameter == null) {
            return List.of();
        }
        List<IndexInfo> result = new ArrayList<>();
        for (Object indexValue : indexesParameter.getValues()) {
            if (indexValue instanceof KekropAnnotation indexAnnotation) {
                result.add(resolveIndexInfo(indexAnnotation));
            }
        }
        return result;
    }

    /**
     * Resolves one compiled {@code @Index} annotation into its {@link IndexInfo} definition, applying the
     * annotation's defaults for every absent member. Called only after {@link #validateIndexes} reported no
     * violation, so every enum constant is recognized.
     *
     * @param indexAnnotation one compiled {@code @Index}
     * @return the resolved definition
     */
    @NotNull
    private static IndexInfo resolveIndexInfo(@NotNull KekropAnnotation indexAnnotation) {
        ReadOnlyKekropAnnotationParameterMap values = indexAnnotation.getValues();
        KekropAnnotationParameter columnsParameter = values.get("columns");
        List<String> columns = new ArrayList<>();
        if (columnsParameter != null) {
            for (Object columnValue : columnsParameter.getValues()) {
                if (columnValue instanceof String column) {
                    columns.add(column);
                }
            }
        }
        // Reached only with zero violations, so both constants are recognized and the defaults are
        // exact.
        KekropAnnotationParameter method = values.get("method");
        KekropAnnotationParameter operatorClass = values.get("operatorClass");
        return new IndexInfo(
                List.copyOf(columns),
                readBooleanOrDefault(values, "unique"),
                readWhereOrDefault(values),
                method == null
                        ? IndexMethod.BTREE
                        : IndexMethod.valueOf(method.getEnumConstant().getConstantName()),
                operatorClass == null
                        ? GinOperatorClass.JSONB_OPS
                        : GinOperatorClass.valueOf(
                                operatorClass.getEnumConstant().getConstantName()),
                readBooleanOrDefault(values, "nullsNotDistinct"));
    }

    /**
     * The {@code createdAt}/
     * {@code updatedAt}/{@code externalId} flags visible from a class's ancestor {@code @TableSuperclass}
     * donor chain, OR-ed together — {@link #NONE} is the "nothing to OR in" case (no donor superclass at
     * all, or the whole chain leaves every flag at its default {@code false}). Kept as one record/one
     * walk rather than a second, drift-prone one (own scope: "the resolveDonorChainTimestampFlags
     * walk, extended — not a second walk") — {@code externalId} is composed through the exact same
     * monotone-OR machinery {@code createdAt}/{@code updatedAt} already establish.
     */
    record DonorChainTimestampFlags(boolean createdAt, boolean updatedAt, boolean externalId) {
        static final DonorChainTimestampFlags NONE =
                new DonorChainTimestampFlags(false, false, false);
    }

    /**
     * Walks the {@code @TableSuperclass} donor chain
     * reachable from {@code immediateSuperclassType} by IMMEDIATE super-links only — the same
     * one-hop-at-a-time, tri-state-tolerant walk {@link #collectDonorChainIndexInfos} already establishes
     * (an unresolvable or non-donor ancestor simply contributes {@link DonorChainTimestampFlags#NONE}) —
     * OR-ing each visited donor's own {@link TableSuperclass#createdAt}/{@link
     * TableSuperclass#updatedAt}/{@link TableSuperclass#externalId} value into the result. This is the
     * monotone-OR resolution rule the design record states (extended to {@code externalId}):
     * a flag is on for a {@code @Table} entity iff it is on in the entity's own
     * annotation OR in any {@code @TableSuperclass} donor above it in its chain; nothing here can ever
     * turn a donor's already-{@code true} flag back to {@code false} — the recursion only ever OR's
     * values in, never masks one out.
     * <p>
     * This is the single seam {@link #checkReservedTimestampName}'s own Javadoc named in advance:
     * {@link #handle(Context)} widens its own resolved {@code createdAtFlag}/{@code updatedAtFlag}/
     * {@code externalIdFlag} with this method's result — the ONE place that needed to change — while
     * {@link #checkReservedTimestampName} itself and both of its call sites ({@link #validateAttribute},
     * {@link #collectDonorChainAttributeInfos}) stay byte-for-byte unchanged in shape, since they already
     * consume whatever EFFECTIVE flag value the caller hands them.
     */
    @NotNull
    static DonorChainTimestampFlags resolveDonorChainTimestampFlags(
            @NotNull Context ctx, @Nullable KekropComplexType immediateSuperclassType) {
        if (immediateSuperclassType == null) {
            return DonorChainTimestampFlags.NONE;
        }
        KekropClass<?> superClass =
                neighborOrNullIgnoringFailure(ctx, immediateSuperclassType.getName());
        if (!(superClass instanceof KekropPlainClass donor)) {
            return DonorChainTimestampFlags.NONE; // plain or unresolvable — tri-state tolerant.
        }
        // Fetched once and reused below (rather than a second donor.getAnnotationMap().get(...)
        // call) so
        // the null-check and the dereference share the SAME value — makes the invariant explicit
        // instead
        // of merely relying on two lookups of the same immutable key happening to agree.
        KekropAnnotation tableSuperclass = donor.getAnnotationMap().get(TABLE_SUPERCLASS_TYPE);
        if (tableSuperclass == null) {
            return DonorChainTimestampFlags.NONE; // @Table — tri-state tolerant.
        }
        boolean ownCreatedAt = readBooleanOrDefault(tableSuperclass.getValues(), "createdAt");
        boolean ownUpdatedAt = readBooleanOrDefault(tableSuperclass.getValues(), "updatedAt");
        // The same donor's own @TableSuperclass#externalId member, OR-ed in
        // exactly like the two above.
        boolean ownExternalId = readBooleanOrDefault(tableSuperclass.getValues(), "externalId");
        DonorChainTimestampFlags ancestor =
                resolveDonorChainTimestampFlags(ctx, donor.getSuperClassType());
        return new DonorChainTimestampFlags(
                ownCreatedAt || ancestor.createdAt(),
                ownUpdatedAt || ancestor.updatedAt(),
                ownExternalId || ancestor.externalId());
    }

    /**
     * The {@code @BeforeInsert}/{@code @BeforeUpdate}/{@code @BeforeDelete} hook
     * visible from a class's ancestor {@code @TableSuperclass} donor chain, per kind — {@code null} when
     * no ancestor declares a hook of that kind. {@link #NONE} is the "nothing to chain into" case (no
     * donor superclass at all, or the whole chain declares none of the three).
     */
    record DonorChainHookNames(
            @Nullable HookRef beforeInsert,
            @Nullable HookRef beforeUpdate,
            @Nullable HookRef beforeDelete) {
        static final DonorChainHookNames NONE = new DonorChainHookNames(null, null, null);

        /**
         * One hook method visible from the donor chain, carrying
         * everything {@link #isGenuineHookOverride} needs to answer the JLS 8.4.8.1 override question —
         * its own NAME, its own declared {@link AccessLevel}, and the QUALIFIED NAME of the donor class
         * that actually declares it (never re-derived from anywhere else; the declaring donor was already
         * resolved by {@link #collectDonorChainHookNames} to read this far, so nothing here needs a
         * second lookup).
         */
        record HookRef(
                @NotNull String name,
                @NotNull AccessLevel accessLevel,
                @NotNull String declaringQName) {}
    }

    /**
     * Walks the {@code @TableSuperclass} donor chain reachable from {@code
     * immediateSuperclassType} by IMMEDIATE super-links only (the same one-hop-at-a-time, tri-state-
     * tolerant walk {@link #collectDonorChainAttributeInfos} already establishes for attributes — an
     * unresolvable or non-donor ancestor simply contributes nothing), collecting, per hook kind, the
     * NEAREST ancestor's own hook method — the nearest one wins when more than one ancestor declares a
     * hook of the SAME kind (rule: a donor and the entity may each contribute one).
     * <p>
     * Used for two distinct purposes at the caller (see {@link #buildKekropHookGlue}): (1) whether a
     * class's own generated hook glue must chain into its parent's ({@code null} vs non-{@code null} is
     * all that matters), and (2) — for {@code @BeforeInsert}/{@code @BeforeDelete} only, where a hook
     * method is always zero-argument ({@link #validateParameterlessHook}), so "same name" already implies
     * "same descriptor" — deciding, via {@link #isGenuineHookOverride}, whether a class's OWN discovered
     * hook method genuinely OVERRIDES (JLS 8.4.8.1) the ancestor's same-named one rather than contributing
     * a second, independent invocation (name equality alone is NOT
     * enough — see that method's own Javadoc). {@code @BeforeUpdate} is deliberately never used this
     * second way: its parameter type is always the DECLARING class's own type ({@link
     * #validateBeforeUpdateHook}), so two classes' own {@code @BeforeUpdate} hooks can never share a
     * descriptor and a name match alone would be a false positive.
     */
    @NotNull
    static DonorChainHookNames collectDonorChainHookNames(
            @NotNull Context ctx, @Nullable KekropComplexType immediateSuperclassType) {
        if (immediateSuperclassType == null) {
            return DonorChainHookNames.NONE;
        }
        KekropClass<?> superClass =
                neighborOrNullIgnoringFailure(ctx, immediateSuperclassType.getName());
        if (!(superClass instanceof KekropPlainClass donor)
                || donor.getAnnotationMap().get(TABLE_SUPERCLASS_TYPE) == null) {
            return DonorChainHookNames.NONE; // plain, @Table, or unresolvable — tri-state tolerant.
        }

        DonorChainHookNames.HookRef ownBeforeInsert = null;
        DonorChainHookNames.HookRef ownBeforeUpdate = null;
        DonorChainHookNames.HookRef ownBeforeDelete = null;
        for (KekropPlainMethod method : donor.getDeclaredMethods()) {
            if (ownBeforeInsert == null
                    && method.getAnnotationMap().get(BEFORE_INSERT_TYPE) != null) {
                ownBeforeInsert =
                        new DonorChainHookNames.HookRef(
                                method.getName(),
                                method.getModifierList().getAccessLevel(),
                                donor.getQName());
            }
            if (ownBeforeUpdate == null
                    && method.getAnnotationMap().get(BEFORE_UPDATE_TYPE) != null) {
                ownBeforeUpdate =
                        new DonorChainHookNames.HookRef(
                                method.getName(),
                                method.getModifierList().getAccessLevel(),
                                donor.getQName());
            }
            if (ownBeforeDelete == null
                    && method.getAnnotationMap().get(BEFORE_DELETE_TYPE) != null) {
                ownBeforeDelete =
                        new DonorChainHookNames.HookRef(
                                method.getName(),
                                method.getModifierList().getAccessLevel(),
                                donor.getQName());
            }
        }

        DonorChainHookNames ancestor = collectDonorChainHookNames(ctx, donor.getSuperClassType());
        return new DonorChainHookNames(
                ownBeforeInsert != null ? ownBeforeInsert : ancestor.beforeInsert(),
                ownBeforeUpdate != null ? ownBeforeUpdate : ancestor.beforeUpdate(),
                ownBeforeDelete != null ? ownBeforeDelete : ancestor.beforeDelete());
    }

    /**
     * Whether {@code ownHook}, declared directly on {@code
     * declaringClass}, GENUINELY overrides (JLS 8.4.8.1) the ancestor donor chain's own same-named hook
     * described by {@code ancestorHook} — name equality alone is NOT enough.
     * <ul>
     * <li>A {@code private} ancestor hook is never overridden by anything: Java dispatches a same-class
     * {@code this.<hook>} call to a {@code private} method via {@code invokespecial}, so the ancestor's
     * own call always reaches its OWN body regardless of what any subclass declares — the subclass's
     * same-named method is a completely independent method, not an override, and both must fire.</li>
     * <li>A package-private ancestor hook is overridden only when {@code declaringClass} sits in the
     * EXACT SAME package as the donor that actually declares {@code ancestorHook} — derived directly from
     * both classes' own qualified names ({@link #packageOf}), never by classloading, so this is safe to
     * compute even when the two classes live in different modules of the same build.</li>
     * <li>A {@code protected}/{@code public} ancestor hook is always overridden by a same-named,
     * same-descriptor subclass method, regardless of package.</li>
     * </ul>
     * Only ever meaningful for {@code @BeforeInsert}/{@code @BeforeDelete} (see {@link
     * #collectDonorChainHookNames}'s own Javadoc for why "same name" already implies "same descriptor"
     * for those two, and why {@code @BeforeUpdate} never calls this method at all).
     * <p>
     * <b>Conservative when a fact would otherwise be unavailable.</b> {@link #collectDonorChainHookNames}
     * only ever hands back a non-{@code null} {@link DonorChainHookNames.HookRef} for an ancestor it has
     * ALREADY RESOLVED, so every field this method reads is always populated in practice. Should a future
     * caller ever reach here with {@code ancestorHook == null}, the answer is {@code false} — not an
     * override — which is the direction that keeps BOTH hooks firing (a theoretical, harmless double
     * invocation) rather than the direction that silently drops the subclass's own hook, which is the
     * defect this method exists to close.
     */
    static boolean isGenuineHookOverride(
            @NotNull KekropPlainMethod ownHook,
            @NotNull KekropPlainClass declaringClass,
            @Nullable DonorChainHookNames.HookRef ancestorHook) {
        if (ancestorHook == null || !ownHook.getName().equals(ancestorHook.name())) {
            return false;
        }
        if (ancestorHook.accessLevel() == AccessLevel.PRIVATE) {
            return false; // JLS 8.4.8.1: a private method is never overridden.
        }
        if (ancestorHook.accessLevel() == AccessLevel.PACKAGE_PRIVATE) {
            return packageOf(declaringClass.getQName())
                    .equals(packageOf(ancestorHook.declaringQName()));
        }
        return true; // PROTECTED or PUBLIC: overrides regardless of package.
    }

    /**
     * Builds a reference-only {@link KekropPlainMethod} — no body, no real membership in any class this
     * run touches — used purely as a {@link MethodInvocationExpressionBuilder#withMethod} target for a
     * chain call into a donor ancestor: the write side derives the invoke owner/descriptor
     * directly off this object's own {@code ownClass}/name/parameter/return-type properties ({@code
     * kekrop-bytecode}'s {@code ExpressionEmitter#emitInvocation}), never off a "real" declared member found
     * anywhere — so this reference stays valid regardless of whether {@code ownerQName}'s own donor
     * dispatch has already run in this engine pass (design's "processing order is irrelevant").
     * {@code parameterType} is {@code null} for a no-argument reference.
     */
    @NotNull
    static KekropPlainMethod buildChainReferenceMethod(
            @NotNull String ownerQName,
            @NotNull String methodName,
            @NotNull KekropReturnType returnType,
            @Nullable KekropComplexType parameterType) {
        KekropPlainMethodBuilder builder =
                new KekropPlainMethodBuilder(methodName, returnType)
                        .withOwnClass(new KekropPlainClassBuilder().withQName(ownerQName).build())
                        .withAccessLevel(AccessLevel.PROTECTED);
        if (parameterType != null) {
            builder.withParameter(new KekropMethodParameterBuilder("value", parameterType).build());
        }
        return builder.build();
    }

    /**
     * Appends one {@code if (GeneratedSupport.stringEquals(attributeNameParameter, "logicalName")) return
     * this.field;} arm per {@code attributeInfos} entry to a {@code kekropAttributeValue}-shaped method
     * under construction — the exact loop body {@link #buildKekropAttributeValue} already built inline,
     * factored out so {@link TableSuperclassHandler} builds a donor's own arms identically,
     * with zero drift between the two shapes.
     */
    static void appendAttributeValueFieldArms(
            @NotNull KekropPlainMethodBuilder builder,
            @NotNull List<AttributeInfo> attributeInfos,
            @NotNull KekropMethodParameter attributeNameParameter) {
        for (AttributeInfo info : attributeInfos) {
            KekropExpression equalsCall =
                    new ExternalMethodInvocationExpressionBuilder()
                            .withTarget(null)
                            .withOwnerType(GENERATED_SUPPORT_TYPE)
                            .withMethodName("stringEquals")
                            .withReturnType(BOOLEAN_RETURN_TYPE)
                            .withParameterType(STRING_TYPE)
                            .withParameterType(STRING_TYPE)
                            .withArgument(
                                    new MethodParameterReferenceExpressionBuilder()
                                            .withMethodParameter(attributeNameParameter)
                                            .build())
                            .withArgument(
                                    new StringLiteralExpressionBuilder()
                                            .withValue(info.logicalName())
                                            .build())
                            .build();
            builder.withStatement(
                    new IfStatementBuilder()
                            .withCondition(equalsCall)
                            .withThenStatement(
                                    new ReturnStatementBuilder()
                                            .withExpression(
                                                    new FieldAccessorExpressionBuilder()
                                                            .withTarget(
                                                                    new ThisExpressionBuilder()
                                                                            .build())
                                                            .withField(info.field())
                                                            .build())
                                            .build())
                            .build());
        }
    }

    /**
     * Appends the FINAL statement of a {@code kekropAttributeValue}-shaped method under construction:
     * a {@code return super.kekropAttributeValue(attributeName);} delegation when {@code
     * hasDonorSuperclass} (the chain continues upward — the topmost class in the chain is the one that
     * eventually throws instead), or the pre-existing unconditional throw otherwise — byte-for-byte the
     * same throw {@link #buildKekropAttributeValue} already built inline for every entity —
     * so an entity/donor with no donor superclass anywhere in its own chain is entirely unaffected.
     */
    static void appendAttributeValueTail(
            @NotNull KekropPlainMethodBuilder builder,
            @NotNull KekropMethodParameter attributeNameParameter,
            boolean hasDonorSuperclass,
            @Nullable KekropComplexType immediateSuperclassType,
            @NotNull String ownerQNameForMessage) {
        if (hasDonorSuperclass) {
            KekropPlainMethod superReference =
                    buildChainReferenceMethod(
                            Objects.requireNonNull(
                                            immediateSuperclassType,
                                            "hasDonorSuperclass implies a non-null immediate superclass")
                                    .getName(),
                            KEKROP_ATTRIBUTE_VALUE_METHOD,
                            OBJECT_RETURN_TYPE,
                            STRING_TYPE);
            builder.withStatement(
                    new ReturnStatementBuilder()
                            .withExpression(
                                    new MethodInvocationExpressionBuilder()
                                            .withTarget(new SuperExpressionBuilder().build())
                                            .withMethod(superReference)
                                            .withArgument(
                                                    new MethodParameterReferenceExpressionBuilder()
                                                            .withMethodParameter(
                                                                    attributeNameParameter)
                                                            .build())
                                            .build())
                            .build());
        } else {
            builder.withStatement(
                    new ThrowStatementBuilder()
                            .withExpression(
                                    new NewExpressionBuilder()
                                            .withType(KEKROP_DATABASE_EXCEPTION_TYPE)
                                            .withArgument(
                                                    new StringLiteralExpressionBuilder()
                                                            .withValue(
                                                                    "Unknown attribute requested from the generated kekropAttributeValue on "
                                                                            + ownerQNameForMessage)
                                                            .build())
                                            .build())
                            .build());
        }
    }

    /**
     * The three-valued outcome of {@link #reachOfKekropEntity}'s walk from one node in the
     * hierarchy: whether {@link KekropEntity} is PROVEN present from here ({@link #IMPLEMENTS}), proven
     * absent — every reachable ancestor from here resolved within this build and none of them is or
     * extends {@link KekropEntity} ({@link #DOES_NOT_IMPLEMENT}) — or the walk could not be completed
     * ({@link #UNRESOLVED}: some reachable ancestor sits outside this build's compiled-output folder, so
     * nothing here can be proven either way). See {@link #reachOfKekropEntity}'s Javadoc for why {@link
     * #handle(Context)} reports the violation for {@link #DOES_NOT_IMPLEMENT} only.
     */
    private enum EntityReach {
        IMPLEMENTS,
        DOES_NOT_IMPLEMENT,
        UNRESOLVED
    }

    /**
     * Walks whether {@code class_} implements {@link KekropEntity}, directly or transitively via its
     * superclass chain / superinterfaces — resolved only as far as {@link
     * Context#neighbor(String)}'s reach allows: it loads a class ONLY from this build's own
     * compiled-output folder ({@link Context#neighbor(String)}'s own Javadoc), so an ancestor outside this
     * build — a JDK/dependency class, {@code KekropEntity} itself included — throws {@link
     * EngineException} on lookup, which {@link #neighborOrNull} turns into {@code null}.
     * <p>
     * Hierarchy walk posture: {@code DATABASE-HANDLER-HIERARCHY-7}.
     * <p>
     * Accepted residual: {@code DATABASE-HANDLER-HIERARCHY-8}.
     * <p>
     * A FLAT entity — no superclass, no interfaces at all — has nothing left unresolved by construction
     * (there is nothing to walk), so it resolves {@link EntityReach#DOES_NOT_IMPLEMENT}, a hard violation:
     * {@code ClassModelVisitor} (kekrop-bytecode) never populates {@link
     * KekropPlainClass#getSuperClassType} with {@code java.lang.Object} in the first place, so "implements
     * nothing at all" is never itself mistaken for an unresolvable {@code java.lang.Object} lookup.
     * <p>
     * {@code visited} guards against re-walking the same qualified name twice — a diamond interface
     * hierarchy compiled within this build, or (defensively) a cyclic compiled hierarchy; a revisit carries
     * no new information and resolves {@link EntityReach#DOES_NOT_IMPLEMENT}, the neutral element for this
     * walk's IMPLEMENTS/UNRESOLVED combination below.
     * <p>
     * <b>v1 bound (recorded in the module doc):</b> the walk follows the superclass chain via {@link
     * KekropPlainClass#getSuperClassType} and superinterfaces via {@link
     * KekropPlainClass#getInterfaceList}/{@link KekropInterface#getInterfaceList} — the two hierarchy
     * edges the model exposes directly, with no extra machinery needed beyond the same {@link
     * Context#neighbor(String)} read lane every other cross-class check in this handler already uses. An
     * enum/record/annotation-type ancestor is never walked further — see {@link #directInterfacesOf}'s
     * Javadoc for why.
     * <p>
     * <b>first-unresolved capture.</b> {@code firstUnresolvedAncestor} is a one-slot mutable
     * box, shared across the whole recursive walk (not per-branch), that {@link #neighborOrNull} fills on
     * its FIRST resolution failure only — a later failure elsewhere in the same walk leaves the slot
     * untouched. So when this walk returns {@link EntityReach#UNRESOLVED}, the slot is guaranteed non-null
     * and names the very first unresolvable ancestor the DFS (interfaces before superclass, each walked
     * depth-first) actually hit; {@link #handle(Context)} feeds it straight to the WARN.
     *
     * @param firstUnresolvedAncestor a one-element box the walk fills with the first unresolvable
     *                                ancestor it hits, or leaves as {@code {null}} when nothing is
     *                                unresolved; the box (array) itself is never {@code null}, only its
     *                                one element may be
     */
    private EntityReach reachOfKekropEntity(
            @NotNull Context ctx,
            @NotNull KekropClass<?> class_,
            @NotNull Set<String> visited,
            @Nullable UnresolvedAncestor @NotNull [] firstUnresolvedAncestor) {
        if (!visited.add(class_.getQName())) {
            return EntityReach
                    .DOES_NOT_IMPLEMENT; // already walked this qName — no new information.
        }
        boolean unresolved = false;
        for (KekropComplexType interfaceType : directInterfacesOf(class_)) {
            if (KEKROP_ENTITY_TYPE.getName().equals(interfaceType.getName())) {
                return EntityReach.IMPLEMENTS;
            }
            KekropClass<?> interfaceClass =
                    neighborOrNull(ctx, interfaceType.getName(), firstUnresolvedAncestor);
            if (interfaceClass == null) {
                unresolved = true;
                continue;
            }
            EntityReach interfaceReach =
                    reachOfKekropEntity(ctx, interfaceClass, visited, firstUnresolvedAncestor);
            if (interfaceReach == EntityReach.IMPLEMENTS) {
                return EntityReach.IMPLEMENTS;
            }
            if (interfaceReach == EntityReach.UNRESOLVED) {
                unresolved = true;
            }
        }
        if (class_ instanceof KekropPlainClass plainClass) {
            KekropComplexType superClassType = plainClass.getSuperClassType();
            if (superClassType != null) {
                KekropClass<?> superClass =
                        neighborOrNull(ctx, superClassType.getName(), firstUnresolvedAncestor);
                if (superClass == null) {
                    unresolved = true;
                } else {
                    EntityReach superReach =
                            reachOfKekropEntity(ctx, superClass, visited, firstUnresolvedAncestor);
                    if (superReach == EntityReach.IMPLEMENTS) {
                        return EntityReach.IMPLEMENTS;
                    }
                    if (superReach == EntityReach.UNRESOLVED) {
                        unresolved = true;
                    }
                }
            }
        }
        return unresolved ? EntityReach.UNRESOLVED : EntityReach.DOES_NOT_IMPLEMENT;
    }

    /**
     * The interfaces {@code class_} directly declares/extends — {@link
     * KekropPlainClass#getInterfaceList} or {@link KekropInterface#getInterfaceList} — or an empty
     * list for any other {@link KekropClass} kind reached while walking the hierarchy: an {@code
     * enum}, a {@code record}, or an annotation type.
     * <p>
     * This fallback does NOT rest on "structurally unreachable" (supersedes
     * an earlier, false claim here): an annotation type IS an interface at the bytecode level ({@code
     * ACC_INTERFACE | ACC_ANNOTATION}) and {@code class X implements SomeAnnotation} is legal Java (JLS
     * §9.6, §8.1.5), so the model's dedicated {@code org.kekrop.model.ast.class_.annotation} kind CAN
     * legitimately appear on an interfaces list and reach this branch. The {@code empty} fallback holds
     * on the weaker, still sufficient ground that none of the three — enum, record, annotation type — can
     * itself extend {@link KekropEntity}, so there is nothing to gain by walking further into one.
     */
    @NotNull
    private static ReadOnlyKekropClassInterfaceList directInterfacesOf(
            @NotNull KekropClass<?> class_) {
        if (class_ instanceof KekropPlainClass plainClass) {
            return plainClass.getInterfaceList();
        }
        if (class_ instanceof KekropInterface interfaceClass) {
            return interfaceClass.getInterfaceList();
        }
        return ReadOnlyKekropClassInterfaceList.empty();
    }

    /**
     * {@link Context#neighbor(String)}, returning {@code null} instead of throwing when {@code qName} is
     * not resolvable from this build's compiled-output folder — either of the two documented {@link
     * EngineException} cases (its {@code .class} file is absent, e.g. a JDK/dependency class or an
     * ancestor compiled by a different module's build; or it IS present but fails to read) — the
     * hierarchy walk treats either as an unresolvable ancestor: a dead end for this branch, not a build
     * error (see {@link #reachOfKekropEntity}'s Javadoc for how that propagates to {@link
     * EntityReach#UNRESOLVED}).
     * <p>
     * <b>supersedes "deliberately not surfaced anywhere":</b> the swallowed {@link
     * EngineException} is no longer a dead letter — on a resolution failure this fills {@code
     * firstUnresolvedAncestor}'s single slot, but ONLY the first time it is called with that slot still
     * empty; every later failure in the same walk is swallowed exactly as, unrecorded. The captured
     * cause is {@code e}'s own cause's {@link Throwable#toString} where one is present — the exception
     * TYPE plus its message, e.g. {@code "java.nio.file.NoSuchFileException: <path>"} or {@code
     * "org.kekrop.bytecode.BytecodeException: Cannot read class bytes: ..."} — deliberately NOT the
     * bare {@link Throwable#getMessage}: for the dominant absent-{@code .class} cause the message alone
     * is only a file path, with no word about what kind of failure it names, which reads as noise rather
     * than a diagnostic. Both documented failure paths ({@code
     * ClassWorld#loadNeighbor}'s absent-file {@link java.io.IOException} and unreadable-bytecode {@code
     * BytecodeException}) wrap a non-null cause, so in practice the cause is always available here; the
     * {@code null} fallback stays defensive rather than assumed.
     */
    @Nullable
    private static KekropClass<?> neighborOrNull(
            @NotNull Context ctx,
            @NotNull String qName,
            @Nullable UnresolvedAncestor @NotNull [] firstUnresolvedAncestor) {
        try {
            return ctx.neighbor(qName);
        } catch (EngineException e) {
            if (firstUnresolvedAncestor[0] == null) {
                Throwable cause = e.getCause();
                firstUnresolvedAncestor[0] =
                        new UnresolvedAncestor(qName, cause != null ? cause.toString() : null);
            }
            return null;
        }
    }

    /**
     * The hierarchy walk's FIRST unresolvable ancestor: its qualified name and, where
     * available, the {@link Throwable#toString} of the swallowed {@link EngineException}'s own cause
     * (type + message, not the bare message — {@link #neighborOrNull}'s Javadoc). Captured once per
     * {@link #handle(Context)} call by {@link #neighborOrNull} into a one-slot box threaded through {@link
     * #reachOfKekropEntity}, and consumed by {@link #warnUnresolvedHierarchy} to address the WARN.
     */
    private static final class UnresolvedAncestor {

        @NotNull private final String qName;

        @Nullable private final String causeText;

        private UnresolvedAncestor(@NotNull String qName, @Nullable String causeText) {
            this.qName = qName;
            this.causeText = causeText;
        }
    }

    /**
     * Emits the build-time WARN for an entity whose {@link KekropEntity} hierarchy walk
     * ended {@link EntityReach#UNRESOLVED}: exactly ONE {@link org.kekrop.engine.EngineLog#warn(String)}
     * line, addressed by the entity's qualified name and the first unresolvable ancestor {@link
     * #reachOfKekropEntity} hit, carrying the ancestor's swallowed-exception cause text where one was
     * captured, and stating that the {@link KekropEntity} check was skipped for this entity. {@code
     * UNRESOLVED} still never fails the build (tri-state posture is unchanged) — this
     * WARN is the only build-time signal an entity in this situation gets; the runtime NPE-free diagnostic
     * remains the backstop.
     */
    private static void warnUnresolvedHierarchy(
            @NotNull Context ctx,
            @NotNull KekropPlainClass entity,
            @NotNull UnresolvedAncestor firstUnresolvedAncestor) {
        StringBuilder warn =
                new StringBuilder()
                        .append("KekropEntity check skipped for ")
                        .append(entity.getQName())
                        .append(": its hierarchy walk could not resolve ancestor '")
                        .append(firstUnresolvedAncestor.qName)
                        .append(
                                "' (outside this build's compiled-output folder, or its .class file is present but "
                                        + "unreadable)");
        if (firstUnresolvedAncestor.causeText != null) {
            warn.append(" — cause: ").append(firstUnresolvedAncestor.causeText);
        }
        ctx.log().warn(warn.toString());
    }

    /**
     * Runs every per-attribute check against one {@code @Attribute}-annotated field, appending an
     * addressed line to {@code violations} for each broken rule, and — when the logical type resolves —
     * appends the field's baked {@link AttributeInfo} to {@code attributeInfos} for the later codegen
     * phase. All checks run regardless of an earlier one failing on the same field — the
     * "complete in one pass" rule. The type-pairing checks include the two-way {@code UUID} rule
     * ({@code DATABASE-TYPE-18}): a {@link ColumnType#UUID} attribute needs a {@code java.util.UUID} field
     * and a {@code java.util.UUID} field needs {@link ColumnType#UUID}. A {@code referencesParameter}
     * member is not judged here: it is the donor build's ({@link #validateDonorReferencesParameter}) and
     * the entity build's ({@link #resolveParameterReference}) concern.
     *
     * @param ctx              the handler context, used for the read-only neighbour lookup of a
     *                         {@code references} target.
     * @param field            the {@code @Attribute}-annotated field to check.
     * @param values           that field's {@code @Attribute} member values.
     * @param logicalName      the attribute's logical (snake_case or explicit) column name.
     * @param violations       the addressed violation lines of the whole build, appended to in place.
     * @param attributeInfos   the baked attribute list, appended to in place when the logical type resolves.
     * @param createdAtFlag    the subject entity's EFFECTIVE (monotone-OR) createdAt flag —
     *                         see {@link #checkReservedTimestampName}'s Javadoc.
     * @param updatedAtFlag    the subject entity's EFFECTIVE updatedAt flag, symmetric to {@code
     *                         createdAtFlag}.
     * @param ownCreatedAtFlag the subject entity's OWN {@code @Table(createdAt = ...)}
     *                         value alone, never OR-ed with a donor's — passed through unchanged to
     *                         {@link #checkReservedTimestampName} so a reported violation can name WHERE
     *                         the effective flag actually came, instead of always attributing it to
     *                         "this entity's own @Table(...)" even when the flag is entirely donor-derived.
     * @param ownUpdatedAtFlag symmetric to {@code ownCreatedAtFlag}, for updatedAt.
     * @param externalIdFlag    the subject entity's EFFECTIVE (monotone-OR, extended to
     *                         {@code externalId}) externalId flag, symmetric to
     *                         {@code createdAtFlag}.
     * @param ownExternalIdFlag symmetric to {@code ownCreatedAtFlag}, for externalId.
     */
    static void validateAttribute(
            @NotNull Context ctx,
            @NotNull KekropField field,
            @NotNull ReadOnlyKekropAnnotationParameterMap values,
            @NotNull String logicalName,
            @NotNull List<String> violations,
            @NotNull List<AttributeInfo> attributeInfos,
            boolean createdAtFlag,
            boolean updatedAtFlag,
            boolean ownCreatedAtFlag,
            boolean ownUpdatedAtFlag,
            boolean externalIdFlag,
            boolean ownExternalIdFlag) {
        // 1. A primitive entity field is a build error (wrapper/reference types only).
        if (field.getType() instanceof KekropSimpleType) {
            violations.add(
                    addressed(
                            "field '" + field.getName() + "'",
                            "declared with the primitive Java type '"
                                    + field.getType().getName()
                                    + "'",
                            "a wrapper/reference Java type (a primitive entity field is a build error)"));
        }

        // 2. A final @Attribute field — kekropFromRow writes every attribute
        //    field outside <init>, which the JVM spec forbids for a final field.
        if (field.getModifierList().contains(KekropModifier.FINAL)) {
            violations.add(
                    addressed(
                            "field '" + field.getName() + "'",
                            "is declared final",
                            "a non-final field — the generated kekropFromRow(ResultSet) writes every attribute field "
                                    + "outside <init>, which the JVM spec forbids for a final field"));
        }

        // 3. An attribute named 'id' is a build error (the surrogate id is implicit and
        //    framework-owned). Checked against the resolved LOGICAL name, not the bare Java field
        // name,
        //    so an explicit @Attribute(name = "id") is caught even off a differently named field,
        // while a
        //    field literally called 'id' that is explicitly renamed away from 'id' is correctly
        // allowed.
        if ("id".equals(logicalName)) {
            violations.add(
                    addressed(
                            "field '" + field.getName() + "'",
                            "resolves to the logical attribute name 'id'",
                            "any name other than 'id' — the surrogate id column is implicit and framework-owned "
                                    + "(no-@Id contract)"));
        }

        // 3b. An attribute named 'version' is a build error, symmetric to the 'id' check above: the
        // implicit version column is implicit and framework-owned exactly
        //     like the surrogate id, and buildAttributeMetaListExpression bakes it into
        // TableMeta.attributes()
        //     unconditionally. Without this guard a user @Attribute resolving to "version"
        // (explicitly or
        //     via the snake_case-of-the-field-name default) would silently duplicate the reserved
        //     AttributeMeta("version", ...) entry — the same metadata-corruption class the
        // duplicate-name
        //     check above (lines 378-390) already guards against for two user fields colliding with
        // each
        //     other.
        if (VERSION_ATTRIBUTE_NAME.equals(logicalName)) {
            violations.add(
                    addressed(
                            "field '" + field.getName() + "'",
                            "resolves to the logical attribute name 'version'",
                            "any name other than 'version' — reserved for the implicit framework-owned version "
                                    + "column"));
        }

        // 3c/3d. An attribute named 'created_at'/'updated_at' is a build error ONLY while the
        // matching
        //        @Table(createdAt = true)/@Table(updatedAt = true) flag is set on THIS SAME entity
        //        — unlike the 'version' guard above, which fires unconditionally. Without
        //        this guard a user @Attribute resolving to one of these names, on an entity that
        // also opts
        //        into the matching flag, would silently duplicate the reserved AttributeMeta this
        // handler
        //        bakes for that column (buildCreatedAtAttributeMetaExpression/
        //        buildUpdatedAtAttributeMetaExpression). While the flag stays false these names are
        //        perfectly ordinary — the kekrop-database-e2e AuditedItem sample entity hand-stamps
        // its own
        //        same-named attributes with both flags off, and own regression fixture
        //        (UserOwnedTimestampNamedEntity) pins exactly this at the kekrop-database-core
        // level.
        //        createdAtFlag/updatedAtFlag (ownCreatedAtFlag/ownUpdatedAtFlag) are
        //        always false for a @TableSuperclass donor's own fields (TableSuperclassHandler/
        //        collectDonorChainAttributeInfos both pass false, false, false, false here for THIS
        //        per-field-shape call) — irrelevant to a donor's own field-shape correctness even
        // since
        //        gave @TableSuperclass its own createdAt/updatedAt pair. A donor-contributed
        //        name is instead checked against the SUBJECT entity's own EFFECTIVE (monotone-OR)
        //        flags directly inside collectDonorChainAttributeInfos, via the same
        // checkReservedTimestampName
        //        helper called
        //        here (defect fix) — never through this call.
        checkReservedTimestampName(
                "field '" + field.getName() + "'",
                logicalName,
                createdAtFlag,
                updatedAtFlag,
                ownCreatedAtFlag,
                ownUpdatedAtFlag,
                externalIdFlag,
                ownExternalIdFlag,
                violations);

        // 'type' is mandatory (no default), so a compiled @Attribute always carries it explicitly.
        KekropAnnotationParameter typeParameter =
                Objects.requireNonNull(
                        values.get("type"),
                        "@Attribute.type() is mandatory and must always be present on compiled bytecode");
        String constantName = typeParameter.getEnumConstant().getConstantName();
        ColumnType logicalType;
        try {
            logicalType = ColumnType.valueOf(constantName);
        } catch (IllegalArgumentException e) {
            // A version mismatch between the compiled @Attribute (built against some
            // kekrop-database
            // release) and this handler's own kekrop-database dependency: ColumnType is
            // additive-only
            // so an unrecognized constant name means the two were compiled against different
            // releases. Addressed and non-fatal to the sweep — the parameter-applicability and
            // references checks below need a resolved type and are skipped for this one field, but
            // the
            // rest of the entity (other fields, indexes) is still walked. No AttributeInfo is
            // collected
            // for this field either — moot, since codegen never runs once any violation exists.
            violations.add(
                    addressed(
                            "field '" + field.getName() + "'",
                            "declares an unrecognized @Attribute.type() constant '"
                                    + constantName
                                    + "'",
                            "one of the ColumnType constants known to this build's kekrop-database dependency "
                                    + "(likely an api/handler version mismatch)"));
            return;
        }

        // 4. An inapplicable length/precision/scale parameter, per ColumnType.ParameterKind.
        int length = readInt(field, "length", values, violations);
        int precision = readInt(field, "precision", values, violations);
        int scale = readInt(field, "scale", values, violations);
        validateParameterApplicability(field, logicalType, length, precision, scale, violations);

        // 4b. A ColumnType.ENUM attribute: the field's own declared type must genuinely be an enum,
        // and
        //     every one of its declared constants must fit the declared length.
        if (logicalType == ColumnType.ENUM) {
            int effectiveLength = length == -1 ? logicalType.defaultLength() : length;
            validateEnumAttribute(ctx, field, effectiveLength, violations);
        }

        // 4c. A ColumnType.JSONB attribute's field must be a String
        // (DATABASE-HANDLER-VALIDATION-18): its
        //     hydration assigns a String reader result straight into the field, so any other field
        // type
        //     would only surface as a bytecode type error.
        if (logicalType == ColumnType.JSONB
                && !"java.lang.String".equals(field.getType().getName())) {
            violations.add(
                    addressed(
                            "field '" + field.getName() + "'",
                            "declares ColumnType.JSONB but its own declared type is '"
                                    + field.getType().getName()
                                    + "'",
                            "a String field for a ColumnType.JSONB attribute"));
        }

        // 4c2. BYTES and byte[] pair up both ways (DATABASE-HANDLER-VALIDATION-24): the generated
        //     hydration assigns a byte[] reader result straight into the field and the snapshot
        //     copy passes the field as a byte[], so any other pairing would only surface as a
        //     bytecode type error.
        boolean bytesField =
                field.getType() instanceof KekropArrayType arrayType
                        && arrayType.getType() instanceof KekropSimpleType componentType
                        && componentType.is(KekropSimpleType.SimpleTypeEnum.BYTE);
        if (logicalType == ColumnType.BYTES && !bytesField) {
            violations.add(
                    addressed(
                            "field '" + field.getName() + "'",
                            "declares ColumnType.BYTES but its own declared type is '"
                                    + field.getType()
                                    + "'",
                            "a byte[] field for a ColumnType.BYTES attribute"));
        } else if (logicalType != ColumnType.BYTES && bytesField) {
            violations.add(
                    addressed(
                            "field '" + field.getName() + "'",
                            "is a byte[] field but declares ColumnType." + logicalType,
                            "ColumnType.BYTES for a byte[] field"));
        }

        // 4d. UUID and java.util.UUID pair up both ways (DATABASE-TYPE-18): a UUID attribute needs
        // a
        //     java.util.UUID field, and a java.util.UUID field needs the UUID logical type — any
        // other
        //     pairing would only surface as a bytecode type error or a wrong column type.
        boolean uuidField = "java.util.UUID".equals(field.getType().getName());
        if (logicalType == ColumnType.UUID && !uuidField) {
            violations.add(
                    addressed(
                            "field '" + field.getName() + "'",
                            "declares ColumnType.UUID but its own declared type is '"
                                    + field.getType().getName()
                                    + "'",
                            "a java.util.UUID field for a ColumnType.UUID attribute"));
        } else if (logicalType != ColumnType.UUID && uuidField) {
            violations.add(
                    addressed(
                            "field '" + field.getName() + "'",
                            "is a java.util.UUID field but declares ColumnType." + logicalType,
                            "ColumnType.UUID for a java.util.UUID field"));
        }

        // 5. A 'references' attribute that is not LONG-typed, or that targets a non-@Table class.
        String referencesTargetQName = referencesTargetQName(values);
        validateReferences(
                ctx,
                "field '" + field.getName() + "'",
                logicalType,
                referencesTargetQName,
                "references=" + referencesTargetQName,
                violations);

        // 6. A collation only on a STRING or TEXT attribute (DATABASE-HANDLER-VALIDATION-23).
        String collation = collationName(values);
        if (collation != null
                && logicalType != ColumnType.STRING
                && logicalType != ColumnType.TEXT) {
            violations.add(
                    addressed(
                            "field '" + field.getName() + "'",
                            "declares collation=\""
                                    + collation
                                    + "\" on a ColumnType."
                                    + logicalType
                                    + " attribute",
                            "no collation, or ColumnType.STRING / ColumnType.TEXT for a collated column"));
        }

        boolean notNull = readBooleanOrDefault(values, "notNull");
        attributeInfos.add(
                new AttributeInfo(
                        field,
                        logicalName,
                        logicalType,
                        length,
                        precision,
                        scale,
                        notNull,
                        referencesTargetQName,
                        collation));
    }

    /**
     * reserved-timestamp-name check, shared by {@link #validateAttribute} (a
     * field declared directly on the subject entity) and {@link #collectDonorChainAttributeInfos} (a
     * field contributed by a {@code @TableSuperclass} donor somewhere up the subject entity's chain).
     * Appends a violation to {@code violations} when {@code logicalName} resolves to {@link
     * #CREATED_AT_ATTRIBUTE_NAME}/{@link #UPDATED_AT_ATTRIBUTE_NAME} while the matching EFFECTIVE flag is
     * {@code true}.
     * <p>
     * {@code effectiveCreatedAtFlag}/{@code effectiveUpdatedAtFlag} is always the SUBJECT entity's own
     * single resolved EFFECTIVE flag value — resolved once, in {@link #handle(Context)}, as the entity's
     * own {@link Table} annotation OR-ed with {@link #resolveDonorChainTimestampFlags}'s walk of its
     * {@code @TableSuperclass} donor chain (monotone-OR resolution rule) — never re-read or
     * re-resolved inside this method or either caller. A donor class carries its OWN {@link
     * TableSuperclass#createdAt}/{@link TableSuperclass#updatedAt} pair, but that pair is
     * folded into the subject entity's effective value at the ONE resolution point in {@link
     * #handle(Context)}; a donor-contributed field is still checked against this same effective
     * subject-entity value, threaded down through {@link #collectDonorChainAttributeInfos}'s recursion
     * unchanged. Keeping the flag a single value the caller resolves once, rather than a hard-coded read
     * of {@code @Table}'s own annotation repeated at each call site, is exactly what let widen
     * only that ONE resolution point — this check itself, and both of its call sites, stayed unchanged.
     * <p>
     * <p>Reserved names and flags: {@code DATABASE-HANDLER-FLAGS-4}.
     *
     * @param fieldLabel the addressed location text for the reported field — the bare field for the
     *                    subject entity's own field, or a donor-qualified label (naming the donor class)
     *                    for a donor-contributed one, so the reader is never left guessing where the
     *                    colliding attribute actually came from
     * @param effectiveExternalIdFlag the third axis on the same monotone-OR
     *                    machinery, symmetric to {@code effectiveCreatedAtFlag}/{@code effectiveUpdatedAtFlag}.
     * @param ownExternalIdFlag symmetric to {@code ownCreatedAtFlag}/{@code ownUpdatedAtFlag}, for externalId.
     */
    private static void checkReservedTimestampName(
            @NotNull String fieldLabel,
            @NotNull String logicalName,
            boolean effectiveCreatedAtFlag,
            boolean effectiveUpdatedAtFlag,
            boolean ownCreatedAtFlag,
            boolean ownUpdatedAtFlag,
            boolean effectiveExternalIdFlag,
            boolean ownExternalIdFlag,
            @NotNull List<String> violations) {
        if (effectiveCreatedAtFlag && CREATED_AT_ATTRIBUTE_NAME.equals(logicalName)) {
            violations.add(
                    reservedTimestampNameViolation(
                            fieldLabel, "created_at", "createdAt", ownCreatedAtFlag));
        }
        if (effectiveUpdatedAtFlag && UPDATED_AT_ATTRIBUTE_NAME.equals(logicalName)) {
            violations.add(
                    reservedTimestampNameViolation(
                            fieldLabel, "updated_at", "updatedAt", ownUpdatedAtFlag));
        }
        // The reserved column-name ban, extended to external_id — same
        // shape/wording as the two above, via the same reservedTimestampNameViolation message
        // builder.
        if (effectiveExternalIdFlag && EXTERNAL_ID_ATTRIBUTE_NAME.equals(logicalName)) {
            violations.add(
                    reservedTimestampNameViolation(
                            fieldLabel, "external_id", "externalId", ownExternalIdFlag));
        }
    }

    /**
     * Builds one {@link #checkReservedTimestampName} violation line, worded according to WHERE the
     * effective flag actually came from (see that method's own Javadoc for the false-
     * attribution/impossible-remedy defect this replaces).
     *
     * @param columnName the reserved logical/column name ({@code "created_at"}/{@code "updated_at"})
     * @param flagName   the matching {@link Table}/{@link TableSuperclass} member name ({@code
     *                   "createdAt"}/{@code "updatedAt"})
     * @param ownFlag    {@code true} when THIS entity's own {@code @Table(...)} annotation alone already
     *                   set the flag — the effective flag is then this entity's own doing (whether or not
     *                   a donor also sets it), and the historical wording/remedy still applies verbatim.
     *                   {@code false} means the effective flag is entirely donor-derived: this entity's
     *                   own {@code @Table} sets no such flag, and monotone-OR means this
     *                   entity cannot turn a donor's already-on flag back off — renaming the attribute is
     *                   the only available remedy.
     */
    @NotNull
    private static String reservedTimestampNameViolation(
            @NotNull String fieldLabel,
            @NotNull String columnName,
            @NotNull String flagName,
            boolean ownFlag) {
        if (ownFlag) {
            return addressed(
                    fieldLabel,
                    "resolves to the logical attribute name '"
                            + columnName
                            + "', reserved by this entity's own "
                            + "@Table("
                            + flagName
                            + " = true)",
                    "any name other than '"
                            + columnName
                            + "' — either rename this attribute, or set "
                            + "@Table("
                            + flagName
                            + " = false) if this entity does not need the framework-owned "
                            + columnName
                            + " column");
        }
        return addressed(
                fieldLabel,
                "resolves to the logical attribute name '"
                        + columnName
                        + "', reserved by a @TableSuperclass("
                        + flagName
                        + " = true) donor somewhere in this entity's chain — NOT by this entity's own "
                        + "@Table annotation, which sets no such flag",
                "rename this attribute to any name other than '"
                        + columnName
                        + "' — this entity's own "
                        + "@Table("
                        + flagName
                        + " = false) cannot lift the reservation: monotone-OR resolution "
                        + "never lets a subclass turn a donor's already-true flag back off");
    }

    /**
     * Checks the {@code length}/{@code precision}/{@code scale} members against what {@code
     * logicalType}'s {@link ColumnType.ParameterKind} actually accepts. The three ints are already
     * resolved by the caller (shared with the {@link AttributeInfo} baked for codegen, avoiding a
     * duplicate read).
     */
    private static void validateParameterApplicability(
            @NotNull KekropField field,
            @NotNull ColumnType logicalType,
            int length,
            int precision,
            int scale,
            @NotNull List<String> violations) {
        switch (logicalType.parameterKind()) {
            case NONE -> {
                if (length != -1) {
                    violations.add(
                            addressed(
                                    "field '" + field.getName() + "'",
                                    "declares length="
                                            + length
                                            + " but ColumnType."
                                            + logicalType
                                            + " accepts no type parameter (ParameterKind.NONE)",
                                    "no length/precision/scale for this type"));
                }
                if (precision != -1 || scale != -1) {
                    violations.add(
                            addressed(
                                    "field '" + field.getName() + "'",
                                    "declares precision/scale but ColumnType."
                                            + logicalType
                                            + " accepts no type parameter (ParameterKind.NONE)",
                                    "no length/precision/scale for this type"));
                }
            }
            case LENGTH -> {
                // DATABASE-HANDLER-VALIDATION-22: a BYTES length is a maximum size in bytes, so 0
                // and anything below the -1 "no limit" marker is meaningless.
                if (logicalType == ColumnType.BYTES && (length == 0 || length < -1)) {
                    violations.add(
                            addressed(
                                    "field '" + field.getName() + "'",
                                    "declares length=" + length + " on ColumnType.BYTES",
                                    "a positive length (maximum size in bytes) or -1 for no limit"));
                }
                if (precision != -1 || scale != -1) {
                    violations.add(
                            addressed(
                                    "field '" + field.getName() + "'",
                                    "declares precision/scale but ColumnType."
                                            + logicalType
                                            + " only accepts 'length' (ParameterKind.LENGTH)",
                                    "length only, no precision/scale"));
                }
            }
            case PRECISION_SCALE -> {
                if (length != -1) {
                    violations.add(
                            addressed(
                                    "field '" + field.getName() + "'",
                                    "declares length="
                                            + length
                                            + " but ColumnType."
                                            + logicalType
                                            + " only accepts 'precision'/'scale' (ParameterKind.PRECISION_SCALE)",
                                    "precision/scale only, no length"));
                }
            }
        }
    }

    /**
     * The {@code collation} member's value, or {@code null} when absent or empty (the default, "none
     * declared"; the {@code ""} default is never stored in bytecode).
     *
     * @param values the attribute's {@code @Attribute} member values
     * @return the collation name, or {@code null} when none is declared
     * @throws KekropDatabaseException if the stored member value is not a {@link String}
     */
    @Nullable
    static String collationName(@NotNull ReadOnlyKekropAnnotationParameterMap values) {
        KekropAnnotationParameter parameter = values.get("collation");
        if (parameter == null) {
            return null;
        }
        Object value = parameter.getValue();
        if (!(value instanceof String name)) {
            throw new KekropDatabaseException(
                    "@Attribute.collation() carries a stored value of type "
                            + actualTypeNameOf(value)
                            + ", not String — a malformed/mismatched compiled annotation.");
        }
        return name.isEmpty() ? null : name;
    }

    /**
     * The {@code referencesParameter} member's value, or {@code null} when absent or empty (the default,
     * "not a parameter reference"). The {@code ""} default is never stored in bytecode, so an explicit
     * {@code ""} is read exactly like an absent member.
     *
     * @param values the attribute's {@code @Attribute} member values
     * @return the type-parameter name, or {@code null} when the attribute is not a parameter reference
     * @throws KekropDatabaseException if the stored member value is not a {@link String} (a malformed or
     *                                 mismatched compiled annotation)
     */
    @Nullable
    static String referencesParameterName(@NotNull ReadOnlyKekropAnnotationParameterMap values) {
        KekropAnnotationParameter parameter = values.get("referencesParameter");
        if (parameter == null) {
            return null; // the "" default is never stored in bytecode.
        }
        Object value = parameter.getValue();
        if (!(value instanceof String name)) {
            throw new KekropDatabaseException(
                    "@Attribute.referencesParameter() carries a stored value of type "
                            + actualTypeNameOf(value)
                            + ", not String — a malformed/mismatched compiled annotation.");
        }
        return name.isEmpty() ? null : name;
    }

    /**
     * Donor-build checks of one attribute's {@code referencesParameter} (DATABASE-HANDLER-VALIDATION-19):
     * it must not be combined with a non-{@code void} {@code references}, must name a type parameter the
     * donor class itself declares, and must sit on a {@code LONG} attribute. Each is an addressed violation
     * against the donor, in the same pass as every other one. A name the donor does not declare is reported
     * here only; the entity build never re-reports it (DATABASE-HANDLER-DONOR-6). An attribute without a
     * {@code referencesParameter} is a no-op.
     *
     * @param donor      the {@code @TableSuperclass} class declaring {@code field}
     * @param field      the {@code @Attribute}-annotated donor field to check
     * @param values     that field's {@code @Attribute} member values
     * @param violations the addressed violation lines of the donor's build, appended to in place
     * @throws KekropDatabaseException if the stored {@code referencesParameter} value is not a {@link String}
     */
    static void validateDonorReferencesParameter(
            @NotNull KekropPlainClass donor,
            @NotNull KekropField field,
            @NotNull ReadOnlyKekropAnnotationParameterMap values,
            @NotNull List<String> violations) {
        String parameterName = referencesParameterName(values);
        if (parameterName == null) {
            return;
        }
        String location = "field '" + field.getName() + "'";
        String fixedTarget = referencesTargetQName(values);
        if (fixedTarget != null) {
            violations.add(
                    addressed(
                            location,
                            "declares both references="
                                    + fixedTarget
                                    + " and referencesParameter=\""
                                    + parameterName
                                    + "\"",
                            "exactly one reference member: references for a fixed target, referencesParameter for a "
                                    + "target bound by each @Table subclass"));
        }
        boolean declared = false;
        for (KekropTypeParameter typeParameter : donor.getTypeParameterList()) {
            declared |= typeParameter.getName().equals(parameterName);
        }
        if (!declared) {
            violations.add(
                    addressed(
                            location,
                            "declares referencesParameter=\""
                                    + parameterName
                                    + "\", which names no type parameter "
                                    + "declared by "
                                    + donor.getQName()
                                    + " itself",
                            "the name of a type parameter declared on the donor class itself (a parameter of another "
                                    + "class does not count)"));
        }
        KekropAnnotationParameter typeMember = values.get("type");
        if (typeMember != null && !"LONG".equals(typeMember.getEnumConstant().getConstantName())) {
            violations.add(
                    addressed(
                            location,
                            "declares referencesParameter=\""
                                    + parameterName
                                    + "\" but its own type is ColumnType."
                                    + typeMember.getEnumConstant().getConstantName()
                                    + ", not LONG",
                            "type = ColumnType.LONG for a referencing attribute "
                                    + "(every FK reference is LONG onto an id)"));
        }
    }

    /**
     * The type arguments a donor's type parameters receive through {@code supertype} (the donor as written
     * in its subclass's {@code extends} clause), keyed by parameter name. A type variable argument is
     * substituted through {@code callerBindings} (the subclass's own bindings; {@code null} for an entity,
     * whose own type variables stay variables). A parameter missing from the result was bound through a
     * raw supertype, or through a type variable the caller leaves unbound.
     *
     * @param donor          the donor whose type parameters are bound
     * @param supertype      the donor as it appears in the subclass's {@code extends} clause
     * @param callerBindings the subclass's own parameter bindings for substituting a type-variable argument,
     *                       or {@code null} at an entity
     * @return the bound type argument per donor type-parameter name, in declaration order; the map is
     *         freshly built and not shared
     */
    @NotNull
    private static Map<String, KekropType> donorBindings(
            @NotNull KekropPlainClass donor,
            @NotNull KekropComplexType supertype,
            @Nullable Map<String, KekropType> callerBindings) {
        Map<String, KekropType> bindings = new LinkedHashMap<>();
        ReadOnlyKekropTypeParameterList parameters = donor.getTypeParameterList();
        if (supertype.getArgumentList().size() != parameters.size()) {
            return bindings; // raw supertype: no parameter is bound.
        }
        for (int i = 0; i < parameters.size(); i++) {
            KekropType argument = supertype.getArgumentList().get(i).getType();
            if (argument instanceof KekropTypeVariable variable && callerBindings != null) {
                KekropType substituted = callerBindings.get(variable.getName());
                if (substituted != null) {
                    bindings.put(parameters.get(i).getName(), substituted);
                }
            } else {
                bindings.put(parameters.get(i).getName(), argument);
            }
        }
        return bindings;
    }

    /**
     * Resolves one donor attribute's {@code referencesParameter} against the subject entity's bindings
     * (DATABASE-HANDLER-VALIDATION-21) into the referenced class's qualified name, or {@code null} after an
     * addressed violation against the subject entity (never the donor). An unbound name the donor does not
     * declare at all yields {@code null} with no violation: that is the donor's own error
     * (DATABASE-HANDLER-VALIDATION-19, DATABASE-HANDLER-DONOR-6).
     *
     * @param ctx           the handler context, for the read-only {@code @Table} lookup of the bound class
     * @param donor         the donor declaring the attribute
     * @param field         the donor attribute's field
     * @param parameterName the {@code referencesParameter} value, never empty
     * @param bindings      the donor's type-parameter bindings as seen from the entity
     * @param violations    the entity build's violation lines, appended to in place
     * @return the bound entity class's qualified name, or {@code null} after a violation or a donor-side error
     */
    @Nullable
    private static String resolveParameterReference(
            @NotNull Context ctx,
            @NotNull KekropPlainClass donor,
            @NotNull KekropField field,
            @NotNull String parameterName,
            @NotNull Map<String, KekropType> bindings,
            @NotNull List<String> violations) {
        String location =
                "field '"
                        + field.getName()
                        + "' on "
                        + donor.getQName()
                        + " (contributed via @TableSuperclass)";
        String declaration = "referencesParameter=\"" + parameterName + "\"";
        KekropType bound = bindings.get(parameterName);
        if (bound == null) {
            // A name the donor does not declare is the donor's own violation (VALIDATION-19),
            // reported at the
            // donor's build; never re-reported here as a raw supertype (DATABASE-HANDLER-DONOR-6).
            boolean declared = false;
            for (KekropTypeParameter typeParameter : donor.getTypeParameterList()) {
                declared |= typeParameter.getName().equals(parameterName);
            }
            if (!declared) {
                return null;
            }
            violations.add(
                    addressed(
                            location,
                            declaration
                                    + " is unbound: this entity reaches "
                                    + donor.getQName()
                                    + " through a raw supertype (no type arguments)",
                            "a parameterized supertype that binds '"
                                    + parameterName
                                    + "' to a @Table class"));
            return null;
        }
        if (bound instanceof KekropTypeVariable) {
            violations.add(
                    addressed(
                            location,
                            declaration
                                    + " is bound to the type variable '"
                                    + bound.getName()
                                    + "' (this entity is itself generic), not a concrete class",
                            "a concrete @Table class as the type argument — an entity cannot be generic"));
            return null;
        }
        if (!(bound instanceof KekropComplexType)) {
            violations.add(
                    addressed(
                            location,
                            declaration
                                    + " is bound to '"
                                    + bound.getName()
                                    + "', which is not a @Table class",
                            "a @Table class as the type argument"));
            return null;
        }
        int before = violations.size();
        validateReferences(
                ctx,
                location,
                ColumnType.LONG,
                bound.getName(),
                declaration + " bound to " + bound.getName(),
                violations);
        return violations.size() == before ? bound.getName() : null;
    }

    /**
     * Extracts the {@code references} member's target qualified name, or {@code null} when the
     * attribute is not a reference (the member absent, or explicitly {@code void.class} — redundant
     * with the default).
     */
    @Nullable
    private static String referencesTargetQName(
            @NotNull ReadOnlyKekropAnnotationParameterMap values) {
        KekropAnnotationParameter referencesParameter = values.get("references");
        if (referencesParameter == null) {
            return null; // not a reference: the void.class default is never stored in bytecode.
        }
        KekropType referencedType = referencesParameter.getTypeValue();
        if ("void".equals(referencedType.getName())) {
            return null; // an explicit references = void.class, redundant with the default: not a
            // reference.
        }
        return referencedType.getName();
    }

    /**
     * Checks the {@code references} member: when present, the attribute's own type must be {@link
     * ColumnType#LONG} and the referenced class must itself carry {@link Table} — checked read-only via
     * {@link Context#neighbor(String)}, which never marks the neighbor changed.
     * <p>
     * A target absent from the compiled-output folder (a JDK/dependency class, or any class outside
     * this build) IS the recorded "references targeting a non-@Table class" violation: {@link
     * Context#neighbor(String)} throws {@link EngineException} for such a target, which is caught here
     * and turned into an addressed line rather than left to escape and abort the per-entity sweep.
     * Shared by a fixed {@code references} and a resolved {@code referencesParameter}; only the wording of
     * the violation differs.
     *
     * @param ctx                  the handler context, for the read-only neighbour lookup
     * @param location             the violation's address, e.g. {@code field 'x'}
     * @param logicalType          the referencing attribute's own logical type
     * @param referencesTargetQName the referenced class's qualified name, or {@code null} for no reference
     *                             (a no-op)
     * @param declaration          how the reference was declared, quoted in the violation text
     * @param violations           the violation lines, appended to in place
     */
    private static void validateReferences(
            @NotNull Context ctx,
            @NotNull String location,
            @NotNull ColumnType logicalType,
            @Nullable String referencesTargetQName,
            @NotNull String declaration,
            @NotNull List<String> violations) {
        if (referencesTargetQName == null) {
            return;
        }

        if (logicalType != ColumnType.LONG) {
            violations.add(
                    addressed(
                            location,
                            "declares "
                                    + declaration
                                    + " but its own type is ColumnType."
                                    + logicalType
                                    + ", not LONG",
                            "type = ColumnType.LONG for a referencing attribute "
                                    + "(every FK reference is LONG onto an id)"));
        }

        KekropClass<?> referenced;
        try {
            referenced = ctx.neighbor(referencesTargetQName);
        } catch (EngineException e) {
            // Not a compiled entity of this build at all (JDK/dependency/primitive class) —
            // addressed as
            // exactly the same "target carries no @Table" violation as an existing-but-unannotated
            // neighbor, and the sweep continues (the rest of this entity's checks still run).
            violations.add(
                    addressed(
                            location,
                            "declares "
                                    + declaration
                                    + ", which is not a compiled @Table entity of "
                                    + "this build ("
                                    + e.getMessage()
                                    + ")",
                            "the referenced class must itself be an @Table-annotated entity (references contract)"));
            return;
        }
        if (!referenced.hasAnnotation(TABLE_TYPE)) {
            violations.add(
                    addressed(
                            location,
                            "declares " + declaration + ", which carries no @Table annotation",
                            "the referenced class must itself be annotated @Table (references contract)"));
        }
    }

    /**
     * Checks a {@code ColumnType.ENUM} attribute's field type and constant lengths.
     * The enum class is resolved from the field's OWN declared type — there is no separate
     * {@code enumClass} annotation member, and records why that analogy with {@code
     * references} does not transfer — through the read-only {@link Context#neighbor(String)}, which
     * reads the class through the Class-File API only (this module's {@code classesDir} first, falling back to the
     * compile classpath) and never classloads it.
     * <p>
     * <b>Verified against the class itself, never trusted off the field's declared type.</b> {@code
     * ctx.neighbor(qName)} dispatches on the resolved class's own the Class-File API access flags
     * ({@code ClassModelVisitor.build}) and returns a {@link KekropEnum} exactly when {@code ACC_ENUM}
     * is set — {@code instanceof KekropEnum} is therefore a genuine is-an-enum check, not a name-based
     * guess.
     * <p>
     * <b>Constant enumeration is the {@code kekrop-bytecode} read side's capability.</b> {@link
     * KekropEnum#getEnumConstantList} already excludes the synthetic {@code $VALUES} backing array —
     * detected by its {@code ACC_SYNTHETIC} flag carrying no {@code ACC_ENUM}, never by matching its
     * compiler-chosen name — so this method performs no filtering of its own
     * ({@code DATABASE-HANDLER-ENUM-5}).
     *
     * @param effectiveLength the attribute's EFFECTIVE {@code length} — the declared value, or {@link
     *                        ColumnType#defaultLength()} when unspecified — the same value {@link
     *                        #buildAttributeMetaExpression} bakes into the column's metadata, so the
     *                        check matches what the column will actually accept
     */
    private static void validateEnumAttribute(
            @NotNull Context ctx,
            @NotNull KekropField field,
            int effectiveLength,
            @NotNull List<String> violations) {
        String enumQName = field.getType().getName();
        KekropClass<?> referenced;
        try {
            referenced = ctx.neighbor(enumQName);
        } catch (EngineException e) {
            // Not a compiled class of this build at all (reachable neither under classesDir nor on
            // the
            // compile classpath) — addressed rather than left to escape as a raw EngineException,
            // the
            // same fail-open-and-continue shape validateReferences above uses for its own neighbor
            // lookup.
            violations.add(
                    addressed(
                            "field '" + field.getName() + "'",
                            "declares ColumnType.ENUM but its own declared type '"
                                    + enumQName
                                    + "' is not a "
                                    + "resolvable compiled class of this build ("
                                    + e.getMessage()
                                    + ")",
                            "a compiled enum type reachable from this module's classesDir or compile classpath "
                                    + "(ColumnType.ENUM contract)"));
            return;
        }
        if (!(referenced instanceof KekropEnum enumClass)) {
            violations.add(
                    addressed(
                            "field '" + field.getName() + "'",
                            "declares ColumnType.ENUM but its own declared type '"
                                    + enumQName
                                    + "' is not an enum "
                                    + "(verified against the resolved class's own ACC_ENUM flag, never trusted off "
                                    + "the field's declared type)",
                            "an enum-typed field for a ColumnType.ENUM attribute"));
            return;
        }
        for (KekropEnumConstant constant : enumClass.getEnumConstantList()) {
            String constantName = constant.getName();
            if (constantName.length() > effectiveLength) {
                violations.add(
                        addressed(
                                "field '" + field.getName() + "'",
                                "declares ColumnType.ENUM(length="
                                        + effectiveLength
                                        + ") but constant '"
                                        + enumQName
                                        + "."
                                        + constantName
                                        + "' has name() of length "
                                        + constantName.length(),
                                "a declared length of at least "
                                        + constantName.length()
                                        + " — every declared "
                                        + "constant's name() must fit the declared length"));
            }
        }
    }

    /**
     * Checks every {@code @Index.columns} entry declared on {@code annotation}'s {@code indexes}
     * parameter against every logical attribute name VISIBLE to {@code subject} — addressing each
     * unmatched column by its index location. {@code visibleAttributeNames} MUST already reflect the
     * full donor chain the subject sees (i.e. this is called only after {@link
     * #collectDonorChainAttributeInfos} has populated it).
     * <p>
     * Reused for TWO distinct subjects, distinguished only by {@code subject} (the message text) and by
     * which annotation/chain the caller passes in — the check logic itself does not otherwise care which
     * kind of {@code indexes} member it is reading, since {@link Table#indexes} and {@link
     * TableSuperclass#indexes} share the same {@code "indexes"} key:
     * <ul>
     *   <li>{@link TableHandler#handle} — an entity's OWN {@code @Table.indexes} against the FULL
     *       visible chain (its own fields plus every ancestor donor's, scope
     *       addition 6), {@code subject = "this entity"};</li>
     *   <li>{@link TableSuperclassHandler#handle} — a donor's OWN {@code @TableSuperclass.indexes}
     *       against that donor's OWN visible chain (its own fields plus its ANCESTOR donors' — never a
     *       subclass's, per the design's induction that a donor must not name a column only one
     *       subclass happens to have), {@code subject = "this donor"}.</li>
     * </ul>
     * Each index's method, operator-class and {@code nullsNotDistinct} rules are checked in the same pass
     * ({@link #validateIndexMethod}).
     *
     * @param annotation            the compiled {@code @Table} or {@code @TableSuperclass} annotation whose
     *                              {@code indexes} member is read; an absent member means no indexes
     * @param visibleAttributeNames the logical attribute names visible to {@code subject}, mapped to their
     *                              physical column names
     * @param visibleColumnTypes    the logical type of each visible attribute, by logical name
     * @param violations            receives one addressed message per violated rule, never throws itself
     * @param subject               {@code "this entity"} or {@code "this donor"}, naming the subject in
     *                              the messages
     */
    static void validateIndexes(
            @NotNull KekropAnnotation annotation,
            @NotNull Map<String, String> visibleAttributeNames,
            @NotNull Map<String, ColumnType> visibleColumnTypes,
            @NotNull List<String> violations,
            @NotNull String subject) {
        KekropAnnotationParameter indexesParameter = annotation.getValues().get("indexes");
        if (indexesParameter == null) {
            return; // indexes() left at its default {}: never stored in bytecode.
        }
        for (Object indexValue : indexesParameter.getValues()) {
            if (!(indexValue instanceof KekropAnnotation indexAnnotation)) {
                continue; // structurally unreachable: an Index[] element is always a nested
                // annotation.
            }
            KekropAnnotationParameter columnsParameter = indexAnnotation.getValues().get("columns");
            if (columnsParameter == null) {
                continue; // 'columns' is mandatory (no default): always present on a compiled
                // @Index.
            }
            List<String> declaredColumns = new ArrayList<>();
            for (Object columnValue : columnsParameter.getValues()) {
                if (!(columnValue instanceof String column)) {
                    // A malformed/mismatched compiled annotation: 'columns' is declared String[],
                    // so this
                    // should be structurally unreachable, but addressed rather than left to a raw
                    // ClassCastException (fail-fast precedent).
                    violations.add(
                            addressed(
                                    "@Index columns entry",
                                    "carries a stored value of type "
                                            + columnValue.getClass().getName()
                                            + ", not String",
                                    "a String-valued @Index.columns() entry (a malformed/mismatched compiled annotation)"));
                    continue;
                }
                declaredColumns.add(column);
                if (!visibleAttributeNames.containsKey(column)) {
                    violations.add(
                            addressed(
                                    "@Index column '" + column + "'",
                                    "matches no @Attribute visible in "
                                            + subject
                                            + "'s @TableSuperclass chain",
                                    "a column name equal to an existing @Attribute's explicit name() or its derived "
                                            + "snake_case default, declared on "
                                            + subject
                                            + " or on any @TableSuperclass "
                                            + "donor in its chain (@Index.columns contract)"));
                }
            }
            validateIndexMethod(
                    indexAnnotation, declaredColumns, visibleColumnTypes, violations, subject);
        }
    }

    /**
     * The method, operator-class and {@code nullsNotDistinct} rules of one {@code @Index}, as recorded in
     * {@code DATABASE-HANDLER-INDEXES-8} to {@code DATABASE-HANDLER-INDEXES-10},
     * {@code DATABASE-HANDLER-INDEXES-13}, {@code DATABASE-HANDLER-INDEXES-15} and
     * {@code DATABASE-HANDLER-INDEXES-16}:
     * <ul>
     *   <li>a {@code GIN} index with a JSONB operator class only over {@code JSONB} columns, and with
     *       {@code TRGM_OPS} only over {@code STRING} or {@code TEXT} columns;</li>
     *   <li>a {@code GIN} index is neither unique nor {@code nullsNotDistinct};</li>
     *   <li>a non-default operator class only with method {@code GIN};</li>
     *   <li>{@code nullsNotDistinct} only together with {@code unique}.</li>
     * </ul>
     * Every rule is reported independently so one pass lists them all. A column that matches no attribute
     * has no entry in {@code visibleColumnTypes} and is reported by the existence rule alone. An
     * unrecognized method or operator-class constant (a version mismatch with the compiled annotation) is
     * reported and ends the check for that index, except that the {@code nullsNotDistinct}-without-
     * {@code unique} rule is checked first because it needs neither constant.
     *
     * @param indexAnnotation    one compiled {@code @Index}
     * @param columns            its declared column names, in order
     * @param visibleColumnTypes the logical type of each visible attribute, by logical name
     * @param violations         receives one addressed message per violated rule
     * @param subject            the subject named in the messages
     */
    private static void validateIndexMethod(
            @NotNull KekropAnnotation indexAnnotation,
            @NotNull List<String> columns,
            @NotNull Map<String, ColumnType> visibleColumnTypes,
            @NotNull List<String> violations,
            @NotNull String subject) {
        ReadOnlyKekropAnnotationParameterMap values = indexAnnotation.getValues();
        String location = "@Index on columns " + columns + " of " + subject;
        IndexMethod method = readIndexMethod(values, location, violations);
        GinOperatorClass operatorClass = readGinOperatorClass(values, location, violations);
        // DATABASE-HANDLER-INDEXES-15: independent of the method and the column types, so it
        // precedes
        // the early return below.
        if (readBooleanOrDefault(values, "nullsNotDistinct")
                && !readBooleanOrDefault(values, "unique")) {
            violations.add(
                    addressed(
                            location,
                            "declares nullsNotDistinct = true without unique = true",
                            "nullsNotDistinct only together with unique = true (@Index.nullsNotDistinct contract)"));
        }
        // DATABASE-HANDLER-INDEXES-19: a BYTES column has no index of any kind, plain or unique,
        // of any method, so this too is independent of the method and precedes the early return
        // below.
        for (String column : columns) {
            if (visibleColumnTypes.get(column) == ColumnType.BYTES) {
                violations.add(
                        addressed(
                                location,
                                "includes column '" + column + "' of logical type BYTES",
                                "no @Index over a ColumnType.BYTES column, plain or unique, of any method"));
            }
        }
        if (method == null || operatorClass == null) {
            return; // an unrecognized constant is already reported; the rules below need both
            // resolved.
        }
        if (method == IndexMethod.GIN) {
            boolean trigram = operatorClass == GinOperatorClass.TRGM_OPS;
            for (String column : columns) {
                ColumnType type = visibleColumnTypes.get(column);
                if (type == null) {
                    continue; // reported by the existence rule alone.
                }
                if (trigram) {
                    if (type != ColumnType.STRING && type != ColumnType.TEXT) {
                        violations.add(
                                addressed(
                                        location,
                                        "declares method GIN with operatorClass TRGM_OPS but column '"
                                                + column
                                                + "' has logical type "
                                                + type,
                                        "a GIN index with TRGM_OPS only over ColumnType.STRING or ColumnType.TEXT "
                                                + "columns (@Index.operatorClass contract)"));
                    }
                } else if (type != ColumnType.JSONB) {
                    violations.add(
                            addressed(
                                    location,
                                    "declares method GIN with operatorClass "
                                            + operatorClass
                                            + " but column '"
                                            + column
                                            + "' has logical type "
                                            + type,
                                    "a GIN index with a JSONB operator class only over ColumnType.JSONB columns "
                                            + "(@Index.method contract)"));
                }
            }
            if (readBooleanOrDefault(values, "unique")) {
                violations.add(
                        addressed(
                                location,
                                "declares method GIN together with unique = true, which PostgreSQL GIN does not support",
                                "unique = false on a GIN index (@Index.method contract)"));
            }
            if (readBooleanOrDefault(values, "nullsNotDistinct")) {
                violations.add(
                        addressed(
                                location,
                                "declares method GIN together with nullsNotDistinct = true, which PostgreSQL GIN does not support",
                                "nullsNotDistinct = false on a GIN index (@Index.nullsNotDistinct contract)"));
            }
        } else if (operatorClass != GinOperatorClass.JSONB_OPS) {
            violations.add(
                    addressed(
                            location,
                            "declares operatorClass " + operatorClass + " on a BTREE index",
                            "operatorClass "
                                    + operatorClass
                                    + " only with method GIN (@Index.operatorClass contract)"));
        }
    }

    /**
     * Reads the {@code @Index.method} constant, {@code BTREE} when left at its default (an absent value).
     *
     * @param values     the compiled {@code @Index} members
     * @param location   the addressing text of the index, for the violation message
     * @param violations receives a violation for an unrecognized constant
     * @return the method, or {@code null} when the stored constant is unknown to this handler's
     *         {@code kekrop-database} version
     */
    private static @Nullable IndexMethod readIndexMethod(
            @NotNull ReadOnlyKekropAnnotationParameterMap values,
            @NotNull String location,
            @NotNull List<String> violations) {
        KekropAnnotationParameter parameter = values.get("method");
        if (parameter == null) {
            return IndexMethod.BTREE;
        }
        String constantName = parameter.getEnumConstant().getConstantName();
        try {
            return IndexMethod.valueOf(constantName);
        } catch (IllegalArgumentException e) {
            // A version mismatch between the compiled @Index and this handler's kekrop-database
            // dependency.
            violations.add(
                    addressed(
                            location,
                            "carries the unrecognized @Index.method constant '"
                                    + constantName
                                    + "'",
                            "one of " + Arrays.toString(IndexMethod.values())));
            return null;
        }
    }

    /**
     * Reads the {@code @Index.operatorClass} constant, {@code JSONB_OPS} when left at its default (an
     * absent value).
     *
     * @param values     the compiled {@code @Index} members
     * @param location   the addressing text of the index, for the violation message
     * @param violations receives a violation for an unrecognized constant
     * @return the operator class, or {@code null} when the stored constant is unknown to this handler's
     *         {@code kekrop-database} version
     */
    private static @Nullable GinOperatorClass readGinOperatorClass(
            @NotNull ReadOnlyKekropAnnotationParameterMap values,
            @NotNull String location,
            @NotNull List<String> violations) {
        KekropAnnotationParameter parameter = values.get("operatorClass");
        if (parameter == null) {
            return GinOperatorClass.JSONB_OPS;
        }
        String constantName = parameter.getEnumConstant().getConstantName();
        try {
            return GinOperatorClass.valueOf(constantName);
        } catch (IllegalArgumentException e) {
            violations.add(
                    addressed(
                            location,
                            "carries the unrecognized @Index.operatorClass constant '"
                                    + constantName
                                    + "'",
                            "one of " + Arrays.toString(GinOperatorClass.values())));
            return null;
        }
    }

    /**
     * Reads an {@code int} annotation parameter, falling back to {@code -1} ("not specified") when the
     * parameter was left at its default and is therefore absent from the stored value map. A stored
     * value that is present but not an {@code Integer} (a malformed/mismatched compiled annotation) is
     * addressed as a violation rather than left to a raw {@link ClassCastException}, and is likewise
     * treated as {@code -1} — non-fatal to the sweep, matching {@link #validateAttribute}'s handling of
     * the sibling enum-parse failure above. The reported type text is computed null-safely via {@link
     * #actualTypeNameOf} — a {@code null} stored value falls through the same
     * {@code instanceof} miss as any other mismatched type, and {@code value.getClass} on a {@code null}
     * value is itself an NPE, not the addressed violation message this method exists to produce.
     */
    private static int readInt(
            @NotNull KekropField field,
            @NotNull String key,
            @NotNull ReadOnlyKekropAnnotationParameterMap values,
            @NotNull List<String> violations) {
        KekropAnnotationParameter parameter = values.get(key);
        if (parameter == null) {
            return -1;
        }
        Object value = parameter.getValue();
        if (value instanceof Integer intValue) {
            return intValue;
        }
        violations.add(
                addressed(
                        "field '" + field.getName() + "'",
                        "@Attribute."
                                + key
                                + "() carries a stored value of type "
                                + actualTypeNameOf(value)
                                + ", not Integer",
                        "an Integer-valued "
                                + key
                                + "() (a malformed/mismatched compiled annotation)"));
        return -1;
    }

    /**
     * {@code value == null ? "null" : value.getClass.getName} — the null-safe "actual type" text
     * every addressed malformed-compiled-annotation message in this class reports:
     * {@link #readInt} and {@link #readWhereOrDefault} previously called {@code
     * value.getClass.getName} unconditionally after an {@code instanceof} miss, which throws a raw
     * {@link NullPointerException} instead of the addressed message when the stored value is itself
     * {@code null} (a {@code null instanceof T} miss is not distinguished from any other type miss).
     */
    @NotNull
    private static String actualTypeNameOf(@Nullable Object value) {
        return value == null ? "null" : value.getClass().getName();
    }

    /**
     * Reads a {@code boolean} annotation parameter, defaulting to {@code false} when the parameter was
     * left at its default (absent from the stored value map) — used only in the codegen (bake) phase,
     * reached with zero violations, so no malformed-value addressing is needed here. {@code false} is
     * hardcoded, not a caller-supplied degree of freedom: every current boolean {@code @Attribute}/
     * {@code @Index} member this helper reads ({@code notNull}, {@code unique}) itself defaults to {@code false}
     * at the annotation level, so both call sites pass the SAME value — {@code SameParameterValue}
     * (qodana).
     */
    private static boolean readBooleanOrDefault(
            @NotNull ReadOnlyKekropAnnotationParameterMap values, @NotNull String key) {
        KekropAnnotationParameter parameter = values.get(key);
        return parameter != null && parameter.getBooleanValue();
    }

    /**
     * Reads the {@code @Index.where} annotation parameter, defaulting to {@code ""} when the parameter
     * was left at its default (absent from the stored value map) — used only in the codegen (bake)
     * phase, reached with zero violations, so there is no {@code violations} list left to append to; a
     * stored value that is present but not a {@code String} (a malformed/mismatched compiled annotation)
     * is therefore addressed as a thrown {@link KekropDatabaseException} rather than left to a raw
     * {@link ClassCastException} — the same fail-fast stance {@link #readInt} applies on the
     * validation-sweep side. Narrowed from a general {@code (key, defaultValue)}
     * helper to this single actual call form — {@code @Index.where} is its only caller, "where"/{@code
     * ""} the only key/default ever passed — collapsing the now-{@code SameParameterValue} parameters
     * (qodana) rather than suppressing the finding. The reported type text
     * is computed null-safely via {@link #actualTypeNameOf} — a {@code null}
     * stored value previously reached {@code value.getClass} directly, an NPE rather than this method's
     * own addressed exception.
     */
    @NotNull
    private static String readWhereOrDefault(@NotNull ReadOnlyKekropAnnotationParameterMap values) {
        KekropAnnotationParameter parameter = values.get("where");
        if (parameter == null) {
            return "";
        }
        Object value = parameter.getValue();
        if (value instanceof String stringValue) {
            return stringValue;
        }
        throw new KekropDatabaseException(
                "Annotation parameter 'where' carries a stored value of type "
                        + actualTypeNameOf(value)
                        + ", not String — a malformed/mismatched compiled annotation.");
    }

    /**
     * Resolves an attribute's logical name: the explicit {@code @Attribute.name} override when
     * present and non-empty, else the naming default — {@link #toSnakeCase(String)} of the Java
     * field's own name. A stored {@code name} value that is present but not a {@code String} (a
     * malformed/mismatched compiled annotation) is addressed as a thrown {@link KekropDatabaseException}
     * rather than left to a raw, unaddressed {@link ClassCastException} — the same fail-fast stance
     * {@link #tableLogicalName}/{@link #readWhereOrDefault} already apply, this was the one stored-String
     * read left as a bare cast.
     */
    @NotNull
    static String attributeLogicalName(
            @NotNull KekropField field, @NotNull ReadOnlyKekropAnnotationParameterMap values) {
        KekropAnnotationParameter nameParameter = values.get("name");
        if (nameParameter != null) {
            Object value = nameParameter.getValue();
            if (!(value instanceof String explicit)) {
                throw new KekropDatabaseException(
                        "@Attribute.name() on field '"
                                + field.getName()
                                + "' carries a stored value of type "
                                + actualTypeNameOf(value)
                                + ", not String — a malformed/mismatched compiled annotation.");
            }
            if (!explicit.isEmpty()) {
                return explicit;
            }
        }
        return toSnakeCase(field.getName());
    }

    /**
     * Resolves a table's logical name: the explicit {@code @Table.name} override when present and
     * non-empty, else the naming default — {@link #toSnakeCase(String)} of the entity class's
     * simple name. A stored {@code name} value that is present but not a {@code String} (a
     * malformed/mismatched compiled annotation) is addressed as a thrown {@link
     * KekropDatabaseException} rather than left to a raw {@link ClassCastException} — same fail-fast
     * stance as {@link #readWhereOrDefault}; this codegen-phase helper has no
     * {@code violations} list to append to instead.
     */
    @NotNull
    private static String tableLogicalName(
            @NotNull String entityQName, @NotNull KekropAnnotation tableAnnotation) {
        KekropAnnotationParameter nameParameter = tableAnnotation.getValues().get("name");
        if (nameParameter != null) {
            Object value = nameParameter.getValue();
            if (!(value instanceof String explicit)) {
                throw new KekropDatabaseException(
                        "@Table.name() on "
                                + entityQName
                                + " carries a stored value of type "
                                + value.getClass().getName()
                                + ", not String — a malformed/mismatched compiled annotation.");
            }
            if (!explicit.isEmpty()) {
                return explicit;
            }
        }
        return toSnakeCase(simpleNameOf(entityQName));
    }

    /**
     * The simple (unqualified) name of {@code qName} — the substring after the last {@code '.'}, or the
     * whole string when there is no package.
     */
    @NotNull
    private static String simpleNameOf(@NotNull String qName) {
        int lastDot = qName.lastIndexOf('.');
        return lastDot >= 0 ? qName.substring(lastDot + 1) : qName;
    }

    /**
     * The package of {@code qName} — the substring before the last {@code '.'}, or {@code ""} when
     * there is no package.
     */
    @NotNull
    private static String packageOf(@NotNull String qName) {
        int lastDot = qName.lastIndexOf('.');
        return lastDot >= 0 ? qName.substring(0, lastDot) : "";
    }

    /**
     * Derives the naming default — "column name = snake_case of the field name" — from a Java
     * identifier: lower-cases every character and inserts an underscore at each camelCase word
     * boundary. Digits are passed through unchanged (a digit run does not itself trigger a split, but a
     * capital letter directly after one does, e.g. {@code "order2Date"} -> {@code "order2_date"}). A run
     * of consecutive capitals is treated as one acronym word, splitting only before the last capital of
     * the run when it is itself followed by a lowercase letter (e.g. {@code "userID"} ->
     * {@code "user_id"}, {@code "URLPath"} -> {@code "url_path"}).
     * <p>
     * Pure string function — no I/O, no model/annotation access — reused as-is by the table-name
     * resolution above. Package-private (not {@code private}) so its boundary cases are unit-tested
     * directly, without routing every case through a full {@link #handle(Context)} fixture.
     */
    @NotNull
    static String toSnakeCase(@NotNull String fieldName) {
        StringBuilder result = new StringBuilder(fieldName.length() + 4);
        for (int i = 0; i < fieldName.length(); i++) {
            char c = fieldName.charAt(i);
            if (Character.isUpperCase(c)) {
                boolean precededByLowerOrDigit =
                        i > 0
                                && (Character.isLowerCase(fieldName.charAt(i - 1))
                                        || Character.isDigit(fieldName.charAt(i - 1)));
                boolean endOfAcronymRun =
                        i > 0
                                && Character.isUpperCase(fieldName.charAt(i - 1))
                                && i + 1 < fieldName.length()
                                && Character.isLowerCase(fieldName.charAt(i + 1));
                if (i > 0 && (precededByLowerOrDigit || endOfAcronymRun)) {
                    result.append('_');
                }
                result.append(Character.toLowerCase(c));
            } else {
                result.append(c);
            }
        }
        return result.toString();
    }

    /**
     * Formats one addressed violation line: {@code location}, {@code reason} and {@code expected}.
     */
    @NotNull
    static String addressed(
            @NotNull String location, @NotNull String reason, @NotNull String expected) {
        return location + ": " + reason + "; expected: " + expected;
    }

    /**
     * Formats the single {@link KekropDatabaseException} message thrown for {@code entity}, naming the
     * class once and listing every collected violation.
     */
    @NotNull
    static String buildReport(@NotNull KekropClass<?> entity, @NotNull List<String> violations) {
        StringBuilder message =
                new StringBuilder("database validation failed for entity ")
                        .append(entity.getQName())
                        .append(" (")
                        .append(violations.size())
                        .append(" violation(s)):");
        for (String violation : violations) {
            message.append("\n  - ").append(violation);
        }
        return message.toString();
    }

    // =====================================================================================================
    // — mapping-glue codegen (reached only once the entity carries zero violations)
    // =====================================================================================================

    /**
     * One {@code @Attribute} field's resolved, baked facts — collected during validation, consumed only
     * by the codegen phase below (reached with zero violations).
     *
     * @param field                the declaring Java field (also the assignment target in
     *                             {@code kekropFromRow} and the read target in {@code
     *                             kekropAttributeValue})
     * @param logicalName          the resolved logical/column name
     * @param logicalType          the resolved {@link ColumnType}
     * @param length               the RAW (possibly {@code -1} "unspecified") {@code length} member
     * @param precision            the RAW (possibly {@code -1}) {@code precision} member
     * @param scale                the RAW (possibly {@code -1}) {@code scale} member
     * @param notNull              the {@code notNull} member
     * @param referencesTargetQName the {@code references} target's qualified name, or {@code null} if
     *                             this attribute is not a reference
     * @param collation            the declared {@code collation} member, or {@code null} when none is
     *                             declared (the empty default never reaches this record)
     */
    // Package-private (not private): TableSuperclassHandler builds a donor's own list of
    // these through the same validateAttribute resolution, and collectDonorChainAttributeInfos
    // (above)
    // returns donor-owned instances of this same record for TableMeta baking — see that method's
    // Javadoc
    // for the "never feed a donor-owned .field() into entity-own-field codegen" rule this widening
    // relies
    // on callers respecting.
    record AttributeInfo(
            @NotNull KekropField field,
            @NotNull String logicalName,
            @NotNull ColumnType logicalType,
            int length,
            int precision,
            int scale,
            boolean notNull,
            @Nullable String referencesTargetQName,
            @Nullable String collation) {}

    /**
     * One resolved {@code @Index} DEFINITION — {@link #columns}, {@link #unique}, {@link #where}, {@link
     * #method}, {@link #operatorClass}, {@link #nullsNotDistinct} — with no reference back to the {@link KekropAnnotation} it was read
     * from. This is deliberately a plain value record (not, like {@link AttributeInfo}, carrying a
     * {@link KekropField}): an index has no owning field, and its identity — per {@code @Index}'s own
     * "no name" contract — IS this tuple, so the record's generated {@code equals}/
     * {@code hashCode} are exactly the definitional-equality {@link #buildIndexMetaListExpression} dedupes
     * a donor chain's and an entity's own indexes; no custom {@code equals} is needed or written.
     */
    record IndexInfo(
            @NotNull List<String> columns,
            boolean unique,
            @NotNull String where,
            @NotNull IndexMethod method,
            @NotNull GinOperatorClass operatorClass,
            boolean nullsNotDistinct) {

        /** The synthesized {@code externalId} index: a plain, unique, unfiltered B-tree over that column. */
        static @NotNull IndexInfo externalId() {
            return new IndexInfo(
                    List.of(EXTERNAL_ID_ATTRIBUTE_NAME),
                    true,
                    "",
                    IndexMethod.BTREE,
                    GinOperatorClass.JSONB_OPS,
                    false);
        }
    }

    /**
     * The generated hydration members just added to the entity — passed to the shell builder below so
     * its delegating methods can reference the SAME method objects (cross-class {@code
     * MethodInvocationExpression}, resolved by {@code ownClass} at the write side, see
     * BYTECODE-CALLS-1). The three original members ({@code kekropFromRow}/{@code
     * kekropAttributeValue}/{@code kekropWriteId}) are always present; the six hook/flag-related ones
     * ({@code kekropWriteCreatedAt}/{@code
     * kekropWriteUpdatedAt}, {@code kekropWriteExternalId}) are
     * {@code null} whenever NEITHER the entity itself NOR its visible {@code @TableSuperclass} donor chain
     * declares a hook/opts into the matching flag — {@code kekropSnapshotValue}/{@code
     * kekropRefreshSnapshot} are non-{@code null} iff {@code kekropBeforeUpdate} is, since the typed
     * snapshot copy exists only where the {@code @BeforeUpdate} machinery does.
     */
    private record HydrationMembers(
            @NotNull KekropPlainMethod kekropFromRow,
            @NotNull KekropPlainMethod kekropAttributeValue,
            @NotNull KekropPlainMethod kekropWriteId,
            @NotNull KekropPlainMethod kekropVersionValue,
            @NotNull KekropPlainMethod kekropWriteVersion,
            @Nullable KekropPlainMethod kekropWriteCreatedAt,
            @Nullable KekropPlainMethod kekropWriteUpdatedAt,
            @Nullable KekropPlainMethod kekropWriteExternalId,
            @Nullable KekropPlainMethod kekropBeforeInsert,
            @Nullable KekropPlainMethod kekropBeforeUpdate,
            @Nullable KekropPlainMethod kekropBeforeDelete,
            @Nullable KekropPlainMethod kekropSnapshotValue,
            @Nullable KekropPlainMethod kekropRefreshSnapshot) {}

    /**
     * Generates the full mapping glue for one validated entity: the hydration members on the
     * entity itself (which, per {@link #generateHydrationMembers}'s Javadoc, also carries the
     * contract-method overrides and the hook glue), the {@code EntityAccess} shell, and this
     * entity's own {@code <Entity>KekropRegistrar} (one registrar per entity, see {@link
     * #generateEntityRegistrar}).
     */
    private void generateMappingGlue(
            @NotNull Context ctx,
            @NotNull KekropPlainClass entity,
            @NotNull KekropAnnotation table,
            @NotNull List<AttributeInfo> attributeInfos,
            @NotNull List<AttributeInfo> donorChainAttributeInfos,
            @NotNull List<IndexInfo> donorChainIndexInfos,
            @NotNull HookInfo hooks,
            boolean createdAtFlag,
            boolean updatedAtFlag,
            boolean externalIdFlag) {
        KekropComplexType entityType =
                new KekropComplexTypeBuilder().withQName(entity.getQName()).build();
        String shellQName =
                packageOf(entity.getQName()).isEmpty()
                        ? simpleNameOf(entity.getQName()) + "KekropAccess"
                        : packageOf(entity.getQName())
                                + "."
                                + simpleNameOf(entity.getQName())
                                + "KekropAccess";
        KekropComplexType shellType = new KekropComplexTypeBuilder().withQName(shellQName).build();

        HydrationMembers hydration =
                generateHydrationMembers(
                        ctx,
                        entity,
                        entityType,
                        attributeInfos,
                        hooks,
                        createdAtFlag,
                        updatedAtFlag,
                        externalIdFlag);
        // The shell's returned kekropEntityType method object is not captured here any
        // more — see generateEntityRegistrar's Javadoc for why the per-entity registrar no longer
        // needs
        // it. The shell still generates that member unchanged.
        generateEntityAccessShell(ctx, entityType, shellType, hydration);

        KekropExpression tableMetaExpression =
                buildTableMetaExpression(
                        ctx,
                        entity,
                        table,
                        attributeInfos,
                        donorChainAttributeInfos,
                        donorChainIndexInfos,
                        createdAtFlag,
                        updatedAtFlag,
                        externalIdFlag);
        generateEntityRegistrar(
                ctx,
                entityType,
                shellType,
                tableMetaExpression,
                donorChainAttributeInfos,
                attributeInfos);
    }

    /**
     * Adds the package-private hydration members to the entity itself, via {@link Context#editClass}:
     * the private {@link #KEKROP_ID_FIELD} backing field, static {@link
     * #KEKROP_FROM_ROW_METHOD}, instance {@link #KEKROP_ATTRIBUTE_VALUE_METHOD} and instance {@link
     * #KEKROP_WRITE_ID_METHOD}.
     * <p>
     * <b>Also generates the public contract-method overrides here, not as a separate step.</b>
     * {@link #generateContractMethodOverrides} needs the SAME {@link KekropPlainClassBuilder} this
     * method already holds open (both mutate the one entity class via one {@link Context#editClass})
     * and the {@code kekropIdField} this method just built — {@code id}'s generated body reads that
     * exact field, so it must exist before the override can be generated.
     * <p>
     * <p>Java-field/logical-type correspondence: {@code DATABASE-HANDLER-VALIDATION-17}.
     */
    @NotNull
    private HydrationMembers generateHydrationMembers(
            @NotNull Context ctx,
            @NotNull KekropPlainClass entity,
            @NotNull KekropComplexType entityType,
            @NotNull List<AttributeInfo> attributeInfos,
            @NotNull HookInfo hooks,
            boolean createdAtFlag,
            boolean updatedAtFlag,
            boolean externalIdFlag) {
        KekropClassBuilder<?, ?, ?> rawBuilder = ctx.editClass();
        if (!(rawBuilder instanceof KekropPlainClassBuilder entityBuilder)) {
            // Unreachable in practice: entity was already confirmed a KekropPlainClass in handle(),
            // and
            // editClass() on the same class returns that class's own builder kind.
            throw new KekropDatabaseException(
                    "@Table codegen requires a plain class builder; "
                            + entity.getQName()
                            + " did not yield one.");
        }

        KekropClassField kekropIdField =
                new KekropClassFieldBuilder()
                        .withName(KEKROP_ID_FIELD)
                        .withAccessLevel(AccessLevel.PRIVATE)
                        .withType(LONG_WRAPPER_TYPE)
                        .build();
        entityBuilder.withField(kekropIdField);

        // implicit version column: the hidden backing field joins every entity unconditionally, no
        // annotation, mirroring kekropId's own shape (nullable Long — NULL marks a pre-upgrade row
        // never
        // yet given a version by an INSERT).
        KekropClassField kekropVersionField =
                new KekropClassFieldBuilder()
                        .withName(KEKROP_VERSION_FIELD)
                        .withAccessLevel(AccessLevel.PRIVATE)
                        .withType(LONG_WRAPPER_TYPE)
                        .build();
        entityBuilder.withField(kekropVersionField);

        // The two hidden timestamp backing fields, UNLIKE kekropVersion above,
        // join the entity only when its OWN @Table flag is set — an entity with both flags off pays
        // nothing beyond what it already carried (the byte-for-byte regression the
        // oracle names).
        KekropClassField kekropCreatedAtField = null;
        if (createdAtFlag) {
            kekropCreatedAtField =
                    new KekropClassFieldBuilder()
                            .withName(KEKROP_CREATED_AT_FIELD)
                            .withAccessLevel(AccessLevel.PRIVATE)
                            .withType(INSTANT_TYPE)
                            .build();
            entityBuilder.withField(kekropCreatedAtField);
        }
        KekropClassField kekropUpdatedAtField = null;
        if (updatedAtFlag) {
            kekropUpdatedAtField =
                    new KekropClassFieldBuilder()
                            .withName(KEKROP_UPDATED_AT_FIELD)
                            .withAccessLevel(AccessLevel.PRIVATE)
                            .withType(INSTANT_TYPE)
                            .build();
            entityBuilder.withField(kekropUpdatedAtField);
        }

        // The hidden external_id backing field, the same conditional shape as the
        // two timestamp fields above — joins the entity only when its EFFECTIVE externalId flag is
        // set.
        // String-typed (canonical 36-char lowercase hyphenated UUIDv7 form), never Instant.
        KekropClassField kekropExternalIdField = null;
        if (externalIdFlag) {
            kekropExternalIdField =
                    new KekropClassFieldBuilder()
                            .withName(KEKROP_EXTERNAL_ID_FIELD)
                            .withAccessLevel(AccessLevel.PRIVATE)
                            .withType(STRING_TYPE)
                            .build();
            entityBuilder.withField(kekropExternalIdField);
        }

        // Whether this entity's IMMEDIATE superclass is a @TableSuperclass donor
        // — computed once here and threaded into both buildKekropFromRow (which chains into the
        // donor's
        // own kekropHydrateAttributes) and buildKekropAttributeValue (which chains into the donor's
        // own
        // kekropAttributeValue instead of throwing at the end). An entity with no donor superclass
        // gets
        // byte-for-byte the same generated bodies as without donors.
        boolean hasDonorSuperclass = hasImmediateDonorSuperclass(ctx, entity);
        KekropComplexType immediateSuperclassType = entity.getSuperClassType();

        KekropPlainMethod kekropFromRowMethod =
                buildKekropFromRow(
                        entity,
                        entityType,
                        attributeInfos,
                        kekropIdField,
                        kekropVersionField,
                        kekropCreatedAtField,
                        kekropUpdatedAtField,
                        kekropExternalIdField,
                        hasDonorSuperclass,
                        immediateSuperclassType);
        entityBuilder.withMethod(kekropFromRowMethod);

        KekropPlainMethod kekropAttributeValueMethod =
                buildKekropAttributeValue(
                        entity,
                        attributeInfos,
                        kekropVersionField,
                        kekropCreatedAtField,
                        kekropUpdatedAtField,
                        kekropExternalIdField,
                        hasDonorSuperclass,
                        immediateSuperclassType);
        entityBuilder.withMethod(kekropAttributeValueMethod);

        KekropPlainMethod kekropWriteIdMethod = buildKekropWriteId(entity, kekropIdField);
        entityBuilder.withMethod(kekropWriteIdMethod);

        // The two accessors the core write path needs — a read accessor mirroring
        // kekropSnapshotValue()'s naming shape, and a write accessor mirroring
        // kekropWriteId(long)'s.
        // Wired into the EntityAccess shell below (generateEntityAccessShell), unconditionally, the
        // same
        // way kekropWriteId is — the UPDATE ... AND version = ? conflict detection itself lives in
        // CrudExecutor (kekrop-database-core).
        KekropPlainMethod kekropVersionValueMethod =
                buildKekropVersionValue(entity, kekropVersionField);
        entityBuilder.withMethod(kekropVersionValueMethod);
        KekropPlainMethod kekropWriteVersionMethod =
                buildKekropWriteVersion(entity, kekropVersionField);
        entityBuilder.withMethod(kekropWriteVersionMethod);

        // The two write accessors CrudExecutor's write path reaches through
        // the EntityAccess shell below, mirroring kekropWriteVersion's own shape — generated iff
        // the
        // matching field above was (i.e. iff the matching @Table flag is set).
        KekropPlainMethod kekropWriteCreatedAtMethod = null;
        if (kekropCreatedAtField != null) {
            kekropWriteCreatedAtMethod = buildKekropWriteCreatedAt(entity, kekropCreatedAtField);
            entityBuilder.withMethod(kekropWriteCreatedAtMethod);
        }
        KekropPlainMethod kekropWriteUpdatedAtMethod = null;
        if (kekropUpdatedAtField != null) {
            kekropWriteUpdatedAtMethod = buildKekropWriteUpdatedAt(entity, kekropUpdatedAtField);
            entityBuilder.withMethod(kekropWriteUpdatedAtMethod);
        }

        // The write accessor CrudExecutor's INSERT-only write path reaches
        // through the EntityAccess shell below, mirroring
        // kekropWriteCreatedAt/kekropWriteUpdatedAt's own
        // shape — generated iff the matching field above was (i.e. iff the matching @Table flag is
        // set).
        KekropPlainMethod kekropWriteExternalIdMethod = null;
        if (kekropExternalIdField != null) {
            kekropWriteExternalIdMethod = buildKekropWriteExternalId(entity, kekropExternalIdField);
            entityBuilder.withMethod(kekropWriteExternalIdMethod);
        }

        // hook glue, extended by generated whenever this entity itself
        // declares the matching hook OR the visible donor chain (this entity's own IMMEDIATE
        // superclass,
        // and upward) already carries one — an entity with NEITHER pays nothing beyond the three
        // members
        // above, exactly as without hooks. ancestorHookNames also drives buildKekropHookGlue's
        // access-level/super-relay/double-fire-suppression decisions — see its own Javadoc.
        DonorChainHookNames ancestorHookNames =
                collectDonorChainHookNames(ctx, immediateSuperclassType);

        boolean chainsBeforeInsert = ancestorHookNames.beforeInsert() != null;
        KekropPlainMethod kekropBeforeInsertMethod = null;
        if (hooks.beforeInsert() != null || chainsBeforeInsert) {
            // Name equality alone is not an override — isGenuineHookOverride
            // also checks the ancestor's own access level (and, for package-private, the package).
            boolean overridesAncestor =
                    hooks.beforeInsert() != null
                            && isGenuineHookOverride(
                                    hooks.beforeInsert(), entity, ancestorHookNames.beforeInsert());
            kekropBeforeInsertMethod =
                    buildKekropHookGlue(
                            entity,
                            KEKROP_BEFORE_INSERT_METHOD,
                            immediateSuperclassType,
                            chainsBeforeInsert,
                            false,
                            hooks.beforeInsert(),
                            overridesAncestor,
                            null);
            entityBuilder.withMethod(kekropBeforeInsertMethod);
        }

        boolean chainsBeforeDelete = ancestorHookNames.beforeDelete() != null;
        KekropPlainMethod kekropBeforeDeleteMethod = null;
        if (hooks.beforeDelete() != null || chainsBeforeDelete) {
            // See the beforeInsert arm above for the rationale.
            boolean overridesAncestor =
                    hooks.beforeDelete() != null
                            && isGenuineHookOverride(
                                    hooks.beforeDelete(), entity, ancestorHookNames.beforeDelete());
            kekropBeforeDeleteMethod =
                    buildKekropHookGlue(
                            entity,
                            KEKROP_BEFORE_DELETE_METHOD,
                            immediateSuperclassType,
                            chainsBeforeDelete,
                            false,
                            hooks.beforeDelete(),
                            overridesAncestor,
                            null);
            entityBuilder.withMethod(kekropBeforeDeleteMethod);
        }

        // The typed snapshot copy (whole reason hooks are annotations, not an interface): the
        // hidden field and its two accessor methods exist iff a @BeforeUpdate hook is present
        // ANYWHERE in
        // the visible chain (this entity's own, or an ancestor donor's) — never for an
        // entity/chain declaring none. @BeforeUpdate never needs the override-suppression flag —
        // see
        // buildKekropHookGlue's Javadoc for why two classes' own @BeforeUpdate hooks can never
        // collide.
        boolean chainsBeforeUpdate = ancestorHookNames.beforeUpdate() != null;
        KekropPlainMethod kekropBeforeUpdateMethod = null;
        KekropPlainMethod kekropSnapshotValueMethod = null;
        KekropPlainMethod kekropRefreshSnapshotMethod = null;
        if (hooks.beforeUpdate() != null || chainsBeforeUpdate) {
            KekropMethodParameter oldParameter =
                    new KekropMethodParameterBuilder("old", entityType).build();
            kekropBeforeUpdateMethod =
                    buildKekropHookGlue(
                            entity,
                            KEKROP_BEFORE_UPDATE_METHOD,
                            immediateSuperclassType,
                            chainsBeforeUpdate,
                            false,
                            hooks.beforeUpdate(),
                            false,
                            oldParameter);
            entityBuilder.withMethod(kekropBeforeUpdateMethod);

            KekropClassField kekropSnapshotField =
                    new KekropClassFieldBuilder()
                            .withName(KEKROP_SNAPSHOT_FIELD)
                            .withAccessLevel(AccessLevel.PRIVATE)
                            .withType(entityType)
                            .build();
            entityBuilder.withField(kekropSnapshotField);

            kekropSnapshotValueMethod =
                    buildKekropSnapshotValue(entity, entityType, kekropSnapshotField);
            entityBuilder.withMethod(kekropSnapshotValueMethod);

            kekropRefreshSnapshotMethod =
                    buildKekropRefreshSnapshot(
                            entity,
                            entityType,
                            attributeInfos,
                            kekropIdField,
                            kekropCreatedAtField,
                            kekropUpdatedAtField,
                            kekropExternalIdField,
                            kekropSnapshotField,
                            hasDonorSuperclass,
                            immediateSuperclassType);
            entityBuilder.withMethod(kekropRefreshSnapshotMethod);
        }

        generateContractMethodOverrides(
                entity,
                entityBuilder,
                kekropIdField,
                kekropCreatedAtField,
                kekropUpdatedAtField,
                kekropExternalIdField);

        return new HydrationMembers(
                kekropFromRowMethod,
                kekropAttributeValueMethod,
                kekropWriteIdMethod,
                kekropVersionValueMethod,
                kekropWriteVersionMethod,
                kekropWriteCreatedAtMethod,
                kekropWriteUpdatedAtMethod,
                kekropWriteExternalIdMethod,
                kekropBeforeInsertMethod,
                kekropBeforeUpdateMethod,
                kekropBeforeDeleteMethod,
                kekropSnapshotValueMethod,
                kekropRefreshSnapshotMethod);
    }

    /**
     * Builds one hook-glue method for ONE class in a donor/entity chain: {@code void
     * kekrop<Kind>([DeclaringClass old]) { [super.kekrop<Kind>([old]);] [this.<ownHook>
     * ([old]);] }} — the same-class invocation of the user's own hook (any access level, including {@code
     * private}: the call site is generated INSIDE {@code declaringClass}'s own class, so no accessor is
     * needed — {@code LoggableHandler}'s helper-call precedent) preceded,
     * when {@code chainsToAncestor}, by a chain call into the ancestor donor's own same-named glue.
     * <p>
     * {@code chainsToAncestor} — whether the ancestor {@code @TableSuperclass} donor chain visible from
     * {@code declaringClass}'s own IMMEDIATE superclass already carries a hook of this kind ({@link
     * #collectDonorChainHookNames}) — governs the {@code super} relay statement itself and, together with
     * {@code isDonor}, the access level (see below). The chain reference's parameter type, when {@code
     * oldParameter} is non-{@code null}, is {@code immediateSuperclassType} itself — the ancestor's OWN
     * declared {@code old} parameter is always typed to the ancestor's OWN qualified name (mirroring
     * {@link #validateBeforeUpdateHook}'s rule one layer up), so the invoke descriptor must name that
     * exact type, not {@code declaringClass}'s own (a legal widening reference conversion at the call
     * site — {@code declaringClass}'s own {@code old} is always a subtype of its immediate superclass).
     * <p>
     * <b>{@code isDonor} — the access level.</b> A
     * {@code @TableSuperclass} donor's own glue method is ALWAYS a legal {@code super.&lt;hook&gt;} target for
     * whatever entity or further donor eventually extends it — including a subclass in a DIFFERENT
     * package, which {@link #hasImmediateDonorSuperclass}/{@link #collectDonorChainHookNames} never
     * restrict to the same package as their donor. A donor's own glue must therefore be {@code PROTECTED}
     * UNCONDITIONALLY, exactly like {@code TableSuperclassHandler}'s own already-unconditional {@code
     * kekropHydrateAttributes}/{@code kekropAttributeValue} ({@code generateDonorMembers}) — {@code
     * chainsToAncestor} alone is wrong here: a donor at the TOP of its own chain
     * (nothing to chain into) still needs to be reachable via {@code super} from below. An {@code @Table}
     * entity is always a chain LEAF (a further {@code @Table} subclass is banned — {@link
     * #validateSuperclassIsNotAlsoTable}; a donor's own immediate superclass must not be {@code @Table}
     * either — {@code TableSuperclassHandler#validateImmediateSuperclassIsNotTable}), so nothing ever
     * chains INTO an entity's own glue: {@code chainsToAncestor ? PROTECTED : PACKAGE_PRIVATE} remains
     * correct and unchanged for {@code isDonor == false}.
     * <p>
     * <b>{@code ownHookOverridesAncestor} — the double-fire guard, verified against the emitted
     * bytecode rather than assumed.</b> {@code kekrop-bytecode} lowers a non-{@code private} {@code
     * this.&lt;hook&gt;} call as {@code invokevirtual} ({@code ExpressionEmitter#emitInstanceInvoke}),
     * so the ancestor's OWN explicit call to its OWN hook method already dispatches, at runtime, to the
     * MOST DERIVED override — regardless of which class's bytecode that call site physically sits in. The
     * caller passes {@code true} here ONLY when {@link #isGenuineHookOverride} confirms {@code ownHook}
     * genuinely OVERRIDES (JLS 8.4.8.1) the ancestor's hook method of the same kind —
     * mere name equality is NOT enough, since a {@code private} (or cross-package
     * package-private) same-named ancestor hook is never actually overridden and both must fire. When it
     * IS a genuine override, adding a second explicit call here would fire that SAME override TWICE — the
     * override already fires exactly once, through the ancestor's own virtual dispatch, so this method
     * must omit the second call in that case only.
     */
    @NotNull
    static KekropPlainMethod buildKekropHookGlue(
            @NotNull KekropPlainClass declaringClass,
            @NotNull String glueMethodName,
            @Nullable KekropComplexType immediateSuperclassType,
            boolean chainsToAncestor,
            boolean isDonor,
            @Nullable KekropPlainMethod ownHook,
            boolean ownHookOverridesAncestor,
            @Nullable KekropMethodParameter oldParameter) {
        KekropPlainMethodBuilder builder =
                new KekropPlainMethodBuilder(glueMethodName, VOID_RETURN_TYPE)
                        .withOwnClass(declaringClass)
                        .withAccessLevel(
                                isDonor || chainsToAncestor
                                        ? AccessLevel.PROTECTED
                                        : AccessLevel.PACKAGE_PRIVATE);
        if (oldParameter != null) {
            builder.withParameter(oldParameter);
        }
        if (chainsToAncestor) {
            KekropPlainMethod superReference =
                    buildChainReferenceMethod(
                            Objects.requireNonNull(
                                            immediateSuperclassType,
                                            "chainsToAncestor implies a non-null immediate superclass")
                                    .getName(),
                            glueMethodName,
                            VOID_RETURN_TYPE,
                            oldParameter != null ? immediateSuperclassType : null);
            MethodInvocationExpressionBuilder superCall =
                    new MethodInvocationExpressionBuilder()
                            .withTarget(new SuperExpressionBuilder().build())
                            .withMethod(superReference);
            if (oldParameter != null) {
                superCall.withArgument(
                        new MethodParameterReferenceExpressionBuilder()
                                .withMethodParameter(oldParameter)
                                .build());
            }
            builder.withStatement(superCall.build());
        }
        if (ownHook != null && !ownHookOverridesAncestor) {
            MethodInvocationExpressionBuilder ownCall =
                    new MethodInvocationExpressionBuilder()
                            .withTarget(new ThisExpressionBuilder().build())
                            .withMethod(ownHook);
            if (oldParameter != null) {
                ownCall.withArgument(
                        new MethodParameterReferenceExpressionBuilder()
                                .withMethodParameter(oldParameter)
                                .build());
            }
            builder.withStatement(ownCall.build());
        }
        return builder.build();
    }

    /**
     * Builds {@code Entity kekropSnapshotValue() { return this.kekropSnapshot; } } — the shell's {@code
     * snapshot(KekropEntity)} override delegates here.
     */
    @NotNull
    private KekropPlainMethod buildKekropSnapshotValue(
            @NotNull KekropPlainClass entity,
            @NotNull KekropComplexType entityType,
            @NotNull KekropClassField kekropSnapshotField) {
        return new KekropPlainMethodBuilder(
                        KEKROP_SNAPSHOT_VALUE_METHOD,
                        new KekropReturnTypeBuilder(entityType).build())
                .withOwnClass(entity)
                .withAccessLevel(AccessLevel.PACKAGE_PRIVATE)
                .withStatement(
                        new ReturnStatementBuilder()
                                .withExpression(
                                        new FieldAccessorExpressionBuilder()
                                                .withTarget(new ThisExpressionBuilder().build())
                                                .withField(kekropSnapshotField)
                                                .build())
                                .build())
                .build();
    }

    /**
     * Builds {@code void kekropRefreshSnapshot} — the typed snapshot copy itself: allocates a fresh
     * instance through the entity's own no-arg constructor (the no-arg-constructor validation already guarantees
     * one exists), copies every {@code @Attribute} field's CURRENT value plus the framework-owned id
     * straight across (instance-to-instance, no JDBC involved — unlike {@link #buildKekropFromRow}, which
     * reads from a {@code ResultSet}), then stores the copy into {@code this.kekropSnapshot}. The copy is
     * an ordinary, fully independent instance: mutating it afterward (the generated API's javadoc says so
     * — {@code EntityAccess#snapshot}) never reaches back into this entity, and this method never reads
     * from it — only ever writes a brand-new one.
     * <p>
     * <b>(defect fix).</b> Before copying this entity's own fields, the donor chain
     * (if any) is copied first: {@code this.kekropCopySnapshotFields(kekropCopy)} — invoked on {@code
     * this} (not {@code super}: the entity never overrides this inherited donor member, so ordinary
     * virtual dispatch already reaches the nearest donor's own implementation, which cascades into its own
     * parent donor via {@code super} in turn) — mirroring {@link #buildKekropFromRow}'s own donor-chain
     * call into {@link #KEKROP_HYDRATE_ATTRIBUTES_METHOD}. An entity with no donor superclass is entirely
     * unaffected — byte-for-byte the same generated body as without donors.
     * <p>
     * <b>(defect fix).</b> The two hidden framework timestamp fields ({@code kekropCreatedAt} /
     * {@code kekropUpdatedAt}) are copied across exactly like the id field above, mirroring
     * {@link #buildKekropFromRow}'s own {@code kekropCreatedAtField}/{@code kekropUpdatedAtField} arms —
     * present iff the matching {@code @Table} flag is set, absent (and thus generating neither statement)
     * otherwise. Before this fix the snapshot's copies of these two fields stayed on the Java default
     * ({@code null}) forever, so {@code KekropEntities.changedAttributes(old, this)} reported {@code
     * created_at}/{@code updated_at} as changed on every {@code save} from the second one onward, even
     * when only the framework's own stamp had moved — this method is the only writer of the snapshot, so
     * that was the sole place the omission could be fixed.
     */
    @NotNull
    private KekropPlainMethod buildKekropRefreshSnapshot(
            @NotNull KekropPlainClass entity,
            @NotNull KekropComplexType entityType,
            @NotNull List<AttributeInfo> attributeInfos,
            @NotNull KekropClassField kekropIdField,
            @Nullable KekropClassField kekropCreatedAtField,
            @Nullable KekropClassField kekropUpdatedAtField,
            @Nullable KekropClassField kekropExternalIdField,
            @NotNull KekropClassField kekropSnapshotField,
            boolean hasDonorSuperclass,
            @Nullable KekropComplexType immediateSuperclassType) {
        KekropLocalVariable copyLocal =
                new KekropLocalVariableBuilder("kekropCopy", entityType).build();
        KekropPlainMethodBuilder builder =
                new KekropPlainMethodBuilder(KEKROP_REFRESH_SNAPSHOT_METHOD, VOID_RETURN_TYPE)
                        .withOwnClass(entity)
                        .withAccessLevel(AccessLevel.PACKAGE_PRIVATE);

        builder.withStatement(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(copyLocal)
                        .withInitializer(new NewExpressionBuilder().withType(entityType).build())
                        .build());

        // (defect fix): copy the whole visible donor chain into the fresh copy BEFORE
        // this entity's own fields below — the donor's own kekropCopySnapshotFields cascades into
        // its own
        // parent donor via super, all the way up, exactly like buildKekropFromRow's own donor-chain
        // call.
        if (hasDonorSuperclass) {
            KekropPlainMethod copySnapshotReference =
                    buildChainReferenceMethod(
                            Objects.requireNonNull(
                                            immediateSuperclassType,
                                            "hasDonorSuperclass implies a non-null immediate superclass")
                                    .getName(),
                            KEKROP_COPY_SNAPSHOT_FIELDS_METHOD,
                            VOID_RETURN_TYPE,
                            immediateSuperclassType);
            builder.withStatement(
                    new MethodInvocationExpressionBuilder()
                            .withTarget(new ThisExpressionBuilder().build())
                            .withMethod(copySnapshotReference)
                            .withArgument(
                                    new LocalVariableReferenceExpressionBuilder()
                                            .withLocalVariable(copyLocal)
                                            .build())
                            .build());
        }

        for (AttributeInfo info : attributeInfos) {
            builder.withStatement(
                    new VariableAssignmentStatementBuilder()
                            .withTarget(
                                    new FieldAccessorExpressionBuilder()
                                            .withTarget(
                                                    new LocalVariableReferenceExpressionBuilder()
                                                            .withLocalVariable(copyLocal)
                                                            .build())
                                            .withField(info.field())
                                            .build())
                            .withValue(
                                    snapshotCopyValue(
                                            info,
                                            new FieldAccessorExpressionBuilder()
                                                    .withTarget(new ThisExpressionBuilder().build())
                                                    .withField(info.field())
                                                    .build()))
                            .build());
        }

        builder.withStatement(
                new VariableAssignmentStatementBuilder()
                        .withTarget(
                                new FieldAccessorExpressionBuilder()
                                        .withTarget(
                                                new LocalVariableReferenceExpressionBuilder()
                                                        .withLocalVariable(copyLocal)
                                                        .build())
                                        .withField(kekropIdField)
                                        .build())
                        .withValue(
                                new FieldAccessorExpressionBuilder()
                                        .withTarget(new ThisExpressionBuilder().build())
                                        .withField(kekropIdField)
                                        .build())
                        .build());

        // Copy the two hidden framework timestamp fields exactly like the id field above,
        // mirroring buildKekropFromRow's own kekropCreatedAtField/kekropUpdatedAtField arms —
        // present iff
        // the matching @Table flag is set, absent (and generating no statement) otherwise.
        if (kekropCreatedAtField != null) {
            builder.withStatement(
                    new VariableAssignmentStatementBuilder()
                            .withTarget(
                                    new FieldAccessorExpressionBuilder()
                                            .withTarget(
                                                    new LocalVariableReferenceExpressionBuilder()
                                                            .withLocalVariable(copyLocal)
                                                            .build())
                                            .withField(kekropCreatedAtField)
                                            .build())
                            .withValue(
                                    new FieldAccessorExpressionBuilder()
                                            .withTarget(new ThisExpressionBuilder().build())
                                            .withField(kekropCreatedAtField)
                                            .build())
                            .build());
        }
        if (kekropUpdatedAtField != null) {
            builder.withStatement(
                    new VariableAssignmentStatementBuilder()
                            .withTarget(
                                    new FieldAccessorExpressionBuilder()
                                            .withTarget(
                                                    new LocalVariableReferenceExpressionBuilder()
                                                            .withLocalVariable(copyLocal)
                                                            .build())
                                            .withField(kekropUpdatedAtField)
                                            .build())
                            .withValue(
                                    new FieldAccessorExpressionBuilder()
                                            .withTarget(new ThisExpressionBuilder().build())
                                            .withField(kekropUpdatedAtField)
                                            .build())
                            .build());
        }
        // (item 6 — the precedent for timestamps, applied to external_id): copy
        // the hidden external_id field too, exactly like the two timestamp fields above — otherwise
        // KekropEntities.changedAttributes(old, this) would report external_id as changed on every
        // save from the second one onward, even though the value is immutable after INSERT.
        if (kekropExternalIdField != null) {
            builder.withStatement(
                    new VariableAssignmentStatementBuilder()
                            .withTarget(
                                    new FieldAccessorExpressionBuilder()
                                            .withTarget(
                                                    new LocalVariableReferenceExpressionBuilder()
                                                            .withLocalVariable(copyLocal)
                                                            .build())
                                            .withField(kekropExternalIdField)
                                            .build())
                            .withValue(
                                    new FieldAccessorExpressionBuilder()
                                            .withTarget(new ThisExpressionBuilder().build())
                                            .withField(kekropExternalIdField)
                                            .build())
                            .build());
        }

        builder.withStatement(
                new VariableAssignmentStatementBuilder()
                        .withTarget(
                                new FieldAccessorExpressionBuilder()
                                        .withTarget(new ThisExpressionBuilder().build())
                                        .withField(kekropSnapshotField)
                                        .build())
                        .withValue(
                                new LocalVariableReferenceExpressionBuilder()
                                        .withLocalVariable(copyLocal)
                                        .build())
                        .build());

        return builder.build();
    }

    /**
     * Generates public overrides for each {@link KekropEntity} contract method ({@code id}, {@code
     * save}, {@code delete}, {@code deleteIfExists}) the entity does NOT already
     * declare itself: the per-method skip is mechanical — a method
     * is generated iff no plain method of the same name and (empty) parameter list is already declared
     * on the entity, checked independently per method, so any mix of hand-written/generated across the
     * four is legal. A declared method's body is never inspected (method-body opacity, fact {@code
     * FRAMEWORK-OPACITY-1}) — its mere declaration is enough to skip it.
     */
    private void generateContractMethodOverrides(
            @NotNull KekropPlainClass entity,
            @NotNull KekropPlainClassBuilder entityBuilder,
            @NotNull KekropClassField kekropIdField,
            @Nullable KekropClassField kekropCreatedAtField,
            @Nullable KekropClassField kekropUpdatedAtField,
            @Nullable KekropClassField kekropExternalIdField) {
        if (entity.getMethod("id", KekropFieldList.empty()) == null) {
            entityBuilder.withMethod(buildIdOverride(entity, kekropIdField));
        }
        if (entity.getMethod("save", KekropFieldList.empty()) == null) {
            entityBuilder.withMethod(buildSaveOverride(entity));
        }
        if (entity.getMethod("delete", KekropFieldList.empty()) == null) {
            entityBuilder.withMethod(buildDeleteOverride(entity));
        }
        if (entity.getMethod("deleteIfExists", KekropFieldList.empty()) == null) {
            entityBuilder.withMethod(buildDeleteIfExistsOverride(entity));
        }
        // Generated for EVERY @Table entity, unlike the hidden field/writer above —
        // generating nothing here would leave KekropEntity's own default in place, whose message
        // claims the
        // class was never processed by the kekrop build (false, and it points at the wrong fix);
        // the D3
        // per-method skip above (id/save/delete) applies here too, for the same reason it applies
        // to them.
        if (entity.getMethod("createdAt", KekropFieldList.empty()) == null) {
            entityBuilder.withMethod(
                    buildTimestampAccessorOverride(
                            entity, "createdAt", kekropCreatedAtField, INSTANT_TYPE));
        }
        if (entity.getMethod("updatedAt", KekropFieldList.empty()) == null) {
            entityBuilder.withMethod(
                    buildTimestampAccessorOverride(
                            entity, "updatedAt", kekropUpdatedAtField, INSTANT_TYPE));
        }
        // Generated for EVERY @Table entity, exactly like createdAt/updatedAt above
        // (same rationale — KekropEntity's own default points at the wrong fix). String-typed,
        // unlike its
        // two Instant-typed siblings.
        if (entity.getMethod("externalId", KekropFieldList.empty()) == null) {
            entityBuilder.withMethod(
                    buildTimestampAccessorOverride(
                            entity, "externalId", kekropExternalIdField, STRING_TYPE));
        }
    }

    /**
     * Builds {@code public Long id { return this.kekropId; }} — reads the backing field directly
     * (same-class private access, no accessor needed).
     */
    @NotNull
    private KekropPlainMethod buildIdOverride(
            @NotNull KekropPlainClass entity, @NotNull KekropClassField kekropIdField) {
        return new KekropPlainMethodBuilder(
                        "id", new KekropReturnTypeBuilder(LONG_WRAPPER_TYPE).build())
                .withOwnClass(entity)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withStatement(
                        new ReturnStatementBuilder()
                                .withExpression(
                                        new FieldAccessorExpressionBuilder()
                                                .withTarget(new ThisExpressionBuilder().build())
                                                .withField(kekropIdField)
                                                .build())
                                .build())
                .build();
    }

    /**
     * Builds {@code public void save() { KekropDatabase.get().save(this); } }:
     * default-database resolution happens per call via the registry, never cached; "database not open"
     * fail-fast comes from {@code KekropDatabase.get()} for free.
     */
    @NotNull
    private KekropPlainMethod buildSaveOverride(@NotNull KekropPlainClass entity) {
        return new KekropPlainMethodBuilder("save", VOID_RETURN_TYPE)
                .withOwnClass(entity)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withStatement(buildDatabaseDelegationCall("save", VOID_RETURN_TYPE))
                .build();
    }

    /**
     * Builds {@code public void delete() { KekropDatabase.get().delete(this); } }.
     */
    @NotNull
    private KekropPlainMethod buildDeleteOverride(@NotNull KekropPlainClass entity) {
        return new KekropPlainMethodBuilder("delete", VOID_RETURN_TYPE)
                .withOwnClass(entity)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withStatement(buildDatabaseDelegationCall("delete", VOID_RETURN_TYPE))
                .build();
    }

    /**
     * Builds {@code public boolean deleteIfExists { return KekropDatabase.get.deleteIfExists(this); } }
     * — the first generated contract-method override with a non-{@code void}
     * return: unlike {@link #buildSaveOverride}/{@link #buildDeleteOverride}, the delegation call's
     * result is wrapped in a {@code return} rather than used as a bare statement.
     */
    @NotNull
    private KekropPlainMethod buildDeleteIfExistsOverride(@NotNull KekropPlainClass entity) {
        return new KekropPlainMethodBuilder("deleteIfExists", BOOLEAN_RETURN_TYPE)
                .withOwnClass(entity)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withStatement(
                        new ReturnStatementBuilder()
                                .withExpression(
                                        buildDatabaseDelegationCall(
                                                "deleteIfExists", BOOLEAN_RETURN_TYPE))
                                .build())
                .build();
    }

    /**
     * {@code KekropDatabase.get.<methodName>(this);} — the invocation shared by {@link
     * #buildSaveOverride}/{@link #buildDeleteOverride}/{@link #buildDeleteIfExistsOverride}: a static
     * {@code KekropDatabase.get} call chained into the erased {@code KekropEntity}-parameter instance
     * method (a non-generic call site, no bridge-method concerns). {@code
     * returnType} lets the caller pick the invocation's own return type — {@link #VOID_RETURN_TYPE} for
     * {@code save}/{@code delete}, used directly as a statement (an expression IS a statement), or {@link #BOOLEAN_RETURN_TYPE} for {@code deleteIfExists},
     * wrapped in a {@code return} by the caller instead.
     */
    @NotNull
    private static KekropExpression buildDatabaseDelegationCall(
            @NotNull String methodName, @NotNull KekropReturnType returnType) {
        KekropExpression getCall =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(null)
                        .withOwnerType(KEKROP_DATABASE_TYPE)
                        .withMethodName("get")
                        .withReturnType(new KekropReturnTypeBuilder(KEKROP_DATABASE_TYPE).build())
                        .build();
        return new ExternalMethodInvocationExpressionBuilder()
                .withTarget(getCall)
                .withOwnerType(KEKROP_DATABASE_TYPE)
                .withMethodName(methodName)
                .withReturnType(returnType)
                .withParameterType(KEKROP_ENTITY_TYPE)
                .withArgument(new ThisExpressionBuilder().build())
                .build();
    }

    /**
     * Builds the {@code public Instant createdAt}/{@code public Instant updatedAt} override,
     * and the {@code public String externalId} override
     * ({@code returnType} parameterized accordingly) — generated for EVERY {@code @Table} entity,
     * regardless of the matching flag:
     * <ul>
     * <li>flag on ({@code backingField} non-{@code null}): {@code return this.kekrop<Name>;}</li>
     * <li>flag off ({@code backingField} {@code null}): throws an addressed {@link
     * KekropDatabaseException} naming the entity class and the {@code @Table} flag that would enable it —
     * generating nothing here would leave {@link KekropEntity}'s own default in place, whose message
     * claims the class was never processed by the kekrop build (false, and it points at the wrong fix:
     * the flag, not a missing build step).</li>
     * </ul>
     *
     * @param accessorName the contract method's own name, {@code "createdAt"}/{@code "updatedAt"}/{@code
     *                     "externalId"} — doubles as the {@code @Table} flag's own name in the flag-off
     *                     message, since each pair is spelled identically by design ({@link
     *                     Table#createdAt}/{@link Table#updatedAt}/{@link Table#externalId})
     * @param backingField the hidden backing field to read when the flag is on, or {@code null} when it
     *                     is off
     * @param returnType   the contract method's own declared return type — {@link #INSTANT_TYPE} for
     *                     {@code createdAt}/{@code updatedAt}, {@link #STRING_TYPE} for {@code externalId}
     */
    @NotNull
    private KekropPlainMethod buildTimestampAccessorOverride(
            @NotNull KekropPlainClass entity,
            @NotNull String accessorName,
            @Nullable KekropClassField backingField,
            @NotNull KekropComplexType returnType) {
        KekropPlainMethodBuilder builder =
                new KekropPlainMethodBuilder(
                                accessorName, new KekropReturnTypeBuilder(returnType).build())
                        .withOwnClass(entity)
                        .withAccessLevel(AccessLevel.PUBLIC);
        if (backingField != null) {
            builder.withStatement(
                    new ReturnStatementBuilder()
                            .withExpression(
                                    new FieldAccessorExpressionBuilder()
                                            .withTarget(new ThisExpressionBuilder().build())
                                            .withField(backingField)
                                            .build())
                            .build());
        } else {
            builder.withStatement(
                    new ThrowStatementBuilder()
                            .withExpression(
                                    new NewExpressionBuilder()
                                            .withType(KEKROP_DATABASE_EXCEPTION_TYPE)
                                            .withArgument(
                                                    new StringLiteralExpressionBuilder()
                                                            .withValue(
                                                                    "Entity class '"
                                                                            + entity.getQName()
                                                                            + "' does not opt into the "
                                                                            + "framework-owned "
                                                                            + accessorName
                                                                            + " column: its @Table annotation "
                                                                            + "does not set "
                                                                            + accessorName
                                                                            + " = true. Set @Table("
                                                                            + accessorName
                                                                            + " = true) on this entity to enable KekropEntity."
                                                                            + accessorName
                                                                            + "().")
                                                            .build())
                                            .build())
                            .build());
        }
        return builder.build();
    }

    /**
     * Builds {@code void kekropWriteCreatedAt(Instant createdAt) { this.kekropCreatedAt = createdAt; } }
     * — the write accessor {@code CrudExecutor}'s write path calls, through
     * the {@code EntityAccess.writeCreatedAt} shell override below (see {@link
     * #generateEntityAccessShell}), to store the stamped creation instant after a successful INSERT.
     * Package-private, exactly like {@link #buildKekropWriteVersion}'s own shape — the parameter is
     * already the reference type {@code java.time.Instant} (unlike {@code long version}), so no boxing cast is
     * needed here.
     */
    @NotNull
    private KekropPlainMethod buildKekropWriteCreatedAt(
            @NotNull KekropPlainClass entity, @NotNull KekropClassField kekropCreatedAtField) {
        return buildTimestampWriter(
                entity, KEKROP_WRITE_CREATED_AT_METHOD, kekropCreatedAtField, INSTANT_TYPE);
    }

    /**
     * Builds {@code void kekropWriteUpdatedAt(Instant updatedAt) { this.kekropUpdatedAt = updatedAt; } }
     * — identical shape to {@link #buildKekropWriteCreatedAt}, called at both
     * INSERT and UPDATE by {@code CrudExecutor}'s write path.
     */
    @NotNull
    private KekropPlainMethod buildKekropWriteUpdatedAt(
            @NotNull KekropPlainClass entity, @NotNull KekropClassField kekropUpdatedAtField) {
        return buildTimestampWriter(
                entity, KEKROP_WRITE_UPDATED_AT_METHOD, kekropUpdatedAtField, INSTANT_TYPE);
    }

    /**
     * Builds {@code void kekropWriteExternalId(String externalId) { this.kekropExternalId = externalId; } }
     * — identical shape to {@link #buildKekropWriteCreatedAt}/{@link
     * #buildKekropWriteUpdatedAt}, but {@link #STRING_TYPE}-parameterized: the write accessor {@code
     * CrudExecutor}'s write path calls, through the {@code EntityAccess.writeExternalId} shell
     * override below (see {@link #generateEntityAccessShell}), to store the freshly generated value after
     * a successful INSERT only — never called at UPDATE (the value is immutable afterwards, {@code
     * Table#externalId}'s own contract).
     */
    @NotNull
    private KekropPlainMethod buildKekropWriteExternalId(
            @NotNull KekropPlainClass entity, @NotNull KekropClassField kekropExternalIdField) {
        return buildTimestampWriter(
                entity, KEKROP_WRITE_EXTERNAL_ID_METHOD, kekropExternalIdField, STRING_TYPE);
    }

    /**
     * Shared shape behind {@link #buildKekropWriteCreatedAt}/{@link #buildKekropWriteUpdatedAt}/{@link
     * #buildKekropWriteExternalId} — {@code valueType}-parameterized since widened this method
     * beyond {@code Instant} (created_at/updated_at) to also serve {@code String} (external_id).
     */
    @NotNull
    private KekropPlainMethod buildTimestampWriter(
            @NotNull KekropPlainClass entity,
            @NotNull String methodName,
            @NotNull KekropClassField backingField,
            @NotNull KekropComplexType valueType) {
        KekropMethodParameter valueParameter =
                new KekropMethodParameterBuilder("value", valueType).build();
        return new KekropPlainMethodBuilder(methodName, VOID_RETURN_TYPE)
                .withOwnClass(entity)
                .withAccessLevel(AccessLevel.PACKAGE_PRIVATE)
                .withParameter(valueParameter)
                .withStatement(
                        new VariableAssignmentStatementBuilder()
                                .withTarget(
                                        new FieldAccessorExpressionBuilder()
                                                .withTarget(new ThisExpressionBuilder().build())
                                                .withField(backingField)
                                                .build())
                                .withValue(
                                        new MethodParameterReferenceExpressionBuilder()
                                                .withMethodParameter(valueParameter)
                                                .build())
                                .build())
                .build();
    }

    /**
     * Builds {@code static Entity kekropFromRow(ResultSet row) throws SQLException}: allocates a new
     * instance through the entity's own no-arg constructor, assigns every
     * {@code @Attribute} field from {@code row} via the matching {@code
     * org.kekrop.database.core.metadata.JdbcValues} reader (not an {@code @link} — see {@link
     * #generateHydrationMembers}'s Javadoc for why: no main-sources dependency on
     * {@code kekrop-database-core}) (addressed by the attribute's logical/column
     * name), assigns the framework-owned id and the implicit version, then returns the instance.
     */
    @NotNull
    private KekropPlainMethod buildKekropFromRow(
            @NotNull KekropPlainClass entity,
            @NotNull KekropComplexType entityType,
            @NotNull List<AttributeInfo> attributeInfos,
            @NotNull KekropClassField kekropIdField,
            @NotNull KekropClassField kekropVersionField,
            @Nullable KekropClassField kekropCreatedAtField,
            @Nullable KekropClassField kekropUpdatedAtField,
            @Nullable KekropClassField kekropExternalIdField,
            boolean hasDonorSuperclass,
            @Nullable KekropComplexType immediateSuperclassType) {
        KekropMethodParameter rowParameter =
                new KekropMethodParameterBuilder("row", RESULT_SET_TYPE).build();
        KekropLocalVariable entityLocal =
                new KekropLocalVariableBuilder("kekropEntity", entityType).build();

        KekropPlainMethodBuilder builder =
                new KekropPlainMethodBuilder(
                                KEKROP_FROM_ROW_METHOD,
                                new KekropReturnTypeBuilder(entityType).build())
                        .withOwnClass(entity)
                        .withAccessLevel(AccessLevel.PACKAGE_PRIVATE)
                        .withModifier(KekropModifier.STATIC)
                        .withThrowable(SQL_EXCEPTION_TYPE)
                        .withParameter(rowParameter);

        builder.withStatement(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(entityLocal)
                        .withInitializer(new NewExpressionBuilder().withType(entityType).build())
                        .build());

        // Hydrate the whole donor chain in ONE call — the immediate donor's own
        // kekropHydrateAttributes cascades into its own parent donor via super, all the way up —
        // BEFORE
        // this entity's own fields below. entityLocal is a plain (non-super) target:
        // kekropHydrateAttributes
        // is PROTECTED on the donor and this call site sits inside entityLocal's own declared type
        // (JLS 6.6.2), so the access is legal regardless of which package the donor lives in.
        if (hasDonorSuperclass) {
            KekropPlainMethod hydrateReference =
                    buildChainReferenceMethod(
                            Objects.requireNonNull(
                                            immediateSuperclassType,
                                            "hasDonorSuperclass implies a non-null immediate superclass")
                                    .getName(),
                            KEKROP_HYDRATE_ATTRIBUTES_METHOD,
                            VOID_RETURN_TYPE,
                            RESULT_SET_TYPE);
            builder.withStatement(
                    new MethodInvocationExpressionBuilder()
                            .withTarget(
                                    new LocalVariableReferenceExpressionBuilder()
                                            .withLocalVariable(entityLocal)
                                            .build())
                            .withMethod(hydrateReference)
                            .withArgument(
                                    new MethodParameterReferenceExpressionBuilder()
                                            .withMethodParameter(rowParameter)
                                            .build())
                            .build());
        }

        for (AttributeInfo info : attributeInfos) {
            builder.withStatement(
                    new VariableAssignmentStatementBuilder()
                            .withTarget(
                                    new FieldAccessorExpressionBuilder()
                                            .withTarget(
                                                    new LocalVariableReferenceExpressionBuilder()
                                                            .withLocalVariable(entityLocal)
                                                            .build())
                                            .withField(info.field())
                                            .build())
                            .withValue(buildJdbcReadCall(info, rowParameter))
                            .build());
        }

        builder.withStatement(
                new VariableAssignmentStatementBuilder()
                        .withTarget(
                                new FieldAccessorExpressionBuilder()
                                        .withTarget(
                                                new LocalVariableReferenceExpressionBuilder()
                                                        .withLocalVariable(entityLocal)
                                                        .build())
                                        .withField(kekropIdField)
                                        .build())
                        .withValue(
                                new ExternalMethodInvocationExpressionBuilder()
                                        .withTarget(null)
                                        .withOwnerType(JDBC_VALUES_TYPE)
                                        .withMethodName("longValue")
                                        .withReturnType(
                                                new KekropReturnTypeBuilder(LONG_WRAPPER_TYPE)
                                                        .build())
                                        .withParameterType(RESULT_SET_TYPE)
                                        .withParameterType(STRING_TYPE)
                                        .withArgument(
                                                new MethodParameterReferenceExpressionBuilder()
                                                        .withMethodParameter(rowParameter)
                                                        .build())
                                        .withArgument(
                                                new StringLiteralExpressionBuilder()
                                                        .withValue("id")
                                                        .build())
                                        .build())
                        .build());

        // The implicit version column, read exactly like the id above — a present-but-NULL column
        // (a row that existed before the upgrade, or any row's column not yet backfilled) hydrates
        // as a
        // null Long, never a fail-fast; JdbcValues.longValue's own contract already covers that
        // case.
        builder.withStatement(
                new VariableAssignmentStatementBuilder()
                        .withTarget(
                                new FieldAccessorExpressionBuilder()
                                        .withTarget(
                                                new LocalVariableReferenceExpressionBuilder()
                                                        .withLocalVariable(entityLocal)
                                                        .build())
                                        .withField(kekropVersionField)
                                        .build())
                        .withValue(
                                new ExternalMethodInvocationExpressionBuilder()
                                        .withTarget(null)
                                        .withOwnerType(JDBC_VALUES_TYPE)
                                        .withMethodName("longValue")
                                        .withReturnType(
                                                new KekropReturnTypeBuilder(LONG_WRAPPER_TYPE)
                                                        .build())
                                        .withParameterType(RESULT_SET_TYPE)
                                        .withParameterType(STRING_TYPE)
                                        .withArgument(
                                                new MethodParameterReferenceExpressionBuilder()
                                                        .withMethodParameter(rowParameter)
                                                        .build())
                                        .withArgument(
                                                new StringLiteralExpressionBuilder()
                                                        .withValue(VERSION_ATTRIBUTE_NAME)
                                                        .build())
                                        .build())
                        .build());

        // Hydrate the two hidden timestamp fields, mirroring the version arm above,
        // but ONLY when the matching @Table flag is set (kekropCreatedAtField/kekropUpdatedAtField
        // are
        // non-null exactly then) — an entity with both flags off adds neither statement,
        // byte-for-byte
        // unchanged.
        if (kekropCreatedAtField != null) {
            builder.withStatement(
                    new VariableAssignmentStatementBuilder()
                            .withTarget(
                                    new FieldAccessorExpressionBuilder()
                                            .withTarget(
                                                    new LocalVariableReferenceExpressionBuilder()
                                                            .withLocalVariable(entityLocal)
                                                            .build())
                                            .withField(kekropCreatedAtField)
                                            .build())
                            .withValue(
                                    buildJdbcInstantReadCall(
                                            rowParameter, CREATED_AT_ATTRIBUTE_NAME))
                            .build());
        }
        if (kekropUpdatedAtField != null) {
            builder.withStatement(
                    new VariableAssignmentStatementBuilder()
                            .withTarget(
                                    new FieldAccessorExpressionBuilder()
                                            .withTarget(
                                                    new LocalVariableReferenceExpressionBuilder()
                                                            .withLocalVariable(entityLocal)
                                                            .build())
                                            .withField(kekropUpdatedAtField)
                                            .build())
                            .withValue(
                                    buildJdbcInstantReadCall(
                                            rowParameter, UPDATED_AT_ATTRIBUTE_NAME))
                            .build());
        }

        // Hydrate the hidden external_id field, mirroring the two timestamp arms
        // above but via JdbcValues.string (the value already round-trips as a plain 36-char string)
        // —
        // ONLY when the matching @Table flag is set (kekropExternalIdField is non-null exactly
        // then). A
        // present-but-NULL column (an earlier row not yet backfilled) hydrates as a null String,
        // never a
        // fail-fast — JdbcValues.string's own contract already covers that case, mirroring the
        // version
        // arm's own NULL tolerance above.
        if (kekropExternalIdField != null) {
            builder.withStatement(
                    new VariableAssignmentStatementBuilder()
                            .withTarget(
                                    new FieldAccessorExpressionBuilder()
                                            .withTarget(
                                                    new LocalVariableReferenceExpressionBuilder()
                                                            .withLocalVariable(entityLocal)
                                                            .build())
                                            .withField(kekropExternalIdField)
                                            .build())
                            .withValue(
                                    buildJdbcStringReadCall(
                                            rowParameter, EXTERNAL_ID_ATTRIBUTE_NAME))
                            .build());
        }

        builder.withStatement(
                new ReturnStatementBuilder()
                        .withExpression(
                                new LocalVariableReferenceExpressionBuilder()
                                        .withLocalVariable(entityLocal)
                                        .build())
                        .build());

        return builder.build();
    }

    /**
     * The value the snapshot copy assigns for one attribute ({@code DATABASE-HANDLER-SNAPSHOT-11}): the
     * field read itself for every type, except {@code BYTES}, whose array is copied through the null-safe
     * {@code JdbcValues.copyBytes(byte[])} so a later in-place change of the entity's array never reaches
     * the snapshot.
     *
     * @param info the attribute
     * @param read the expression reading the attribute's field off the entity being copied
     * @return {@code read} itself, or the copying call around it for a {@code BYTES} attribute
     */
    @NotNull
    static KekropExpression snapshotCopyValue(
            @NotNull AttributeInfo info, @NotNull KekropExpression read) {
        if (info.logicalType() != ColumnType.BYTES) {
            return read;
        }
        return new ExternalMethodInvocationExpressionBuilder()
                .withTarget(null)
                .withOwnerType(JDBC_VALUES_TYPE)
                .withMethodName("copyBytes")
                .withReturnType(new KekropReturnTypeBuilder(BYTE_ARRAY_TYPE).build())
                .withParameterType(BYTE_ARRAY_TYPE)
                .withArgument(read)
                .build();
    }

    /** {@code JdbcValues.instant(row, "columnName")} — shared by the created_at/updated_at hydration arms. */
    @NotNull
    private static KekropExpression buildJdbcInstantReadCall(
            @NotNull KekropMethodParameter rowParameter, @NotNull String columnName) {
        return new ExternalMethodInvocationExpressionBuilder()
                .withTarget(null)
                .withOwnerType(JDBC_VALUES_TYPE)
                .withMethodName("instant")
                .withReturnType(new KekropReturnTypeBuilder(INSTANT_TYPE).build())
                .withParameterType(RESULT_SET_TYPE)
                .withParameterType(STRING_TYPE)
                .withArgument(
                        new MethodParameterReferenceExpressionBuilder()
                                .withMethodParameter(rowParameter)
                                .build())
                .withArgument(new StringLiteralExpressionBuilder().withValue(columnName).build())
                .build();
    }

    /**
     * {@code JdbcValues.string(row, "columnName")} — the external_id hydration arm,
     * mirroring {@link #buildJdbcInstantReadCall}'s shape exactly, one logical type over (the same reader
     * {@link #jdbcValuesMethodFor} already selects for an ordinary {@code ColumnType.STRING} attribute).
     */
    @NotNull
    @SuppressWarnings("SameParameterValue")
    private static KekropExpression buildJdbcStringReadCall(
            @NotNull KekropMethodParameter rowParameter, @NotNull String columnName) {
        return new ExternalMethodInvocationExpressionBuilder()
                .withTarget(null)
                .withOwnerType(JDBC_VALUES_TYPE)
                .withMethodName("string")
                .withReturnType(new KekropReturnTypeBuilder(STRING_TYPE).build())
                .withParameterType(RESULT_SET_TYPE)
                .withParameterType(STRING_TYPE)
                .withArgument(
                        new MethodParameterReferenceExpressionBuilder()
                                .withMethodParameter(rowParameter)
                                .build())
                .withArgument(new StringLiteralExpressionBuilder().withValue(columnName).build())
                .build();
    }

    /**
     * Builds the {@code JdbcValues.<reader>(row, "column")} call for one attribute, selecting the
     * reader method and its declared return type from the attribute's LOGICAL type (never the Java
     * field's own declared type — see {@link #generateHydrationMembers}'s Javadoc). An {@code ENUM}
     * attribute is special-cased into {@link #buildJdbcEnumReadCall} before either helper below is
     * reached — its reader signature differs from every other logical type's (a third {@code Class}
     * argument, and a return type needing an explicit narrowing cast — see that method's own Javadoc).
     */
    @NotNull
    static KekropExpression buildJdbcReadCall(
            @NotNull AttributeInfo info, @NotNull KekropMethodParameter rowParameter) {
        if (info.logicalType() == ColumnType.ENUM) {
            return buildJdbcEnumReadCall(info, rowParameter);
        }
        return new ExternalMethodInvocationExpressionBuilder()
                .withTarget(null)
                .withOwnerType(JDBC_VALUES_TYPE)
                .withMethodName(jdbcValuesMethodFor(info.logicalType()))
                .withReturnType(
                        new KekropReturnTypeBuilder(jdbcValuesJavaType(info.logicalType())).build())
                .withParameterType(RESULT_SET_TYPE)
                .withParameterType(STRING_TYPE)
                .withArgument(
                        new MethodParameterReferenceExpressionBuilder()
                                .withMethodParameter(rowParameter)
                                .build())
                .withArgument(
                        new StringLiteralExpressionBuilder().withValue(info.logicalName()).build())
                .build();
    }

    /**
     * Builds {@code (EnumType) JdbcValues.enumValue(row, "column", EnumType.class)} for a {@code
     * ColumnType.ENUM} attribute ({@code DATABASE-HANDLER-ENUM-7}). The generated {@link
     * ExternalMethodInvocationExpressionBuilder} call declares {@link #ENUM_TYPE} as its return type and
     * an explicit reference-target {@code checkcast} narrows the result down to the field's own declared
     * enum type before assignment ({@code DATABASE-HANDLER-ENUM-8}; the same reference-target-cast shape
     * {@link #buildKekropWriteId} already uses for its {@code (Long)} box). The {@code Class} literal
     * argument is the field's own declared type — the field IS the enum class (no separate {@code
     * enumClass} member).
     */
    @NotNull
    private static KekropExpression buildJdbcEnumReadCall(
            @NotNull AttributeInfo info, @NotNull KekropMethodParameter rowParameter) {
        KekropExpression call =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(null)
                        .withOwnerType(JDBC_VALUES_TYPE)
                        .withMethodName("enumValue")
                        .withReturnType(new KekropReturnTypeBuilder(ENUM_TYPE).build())
                        .withParameterType(RESULT_SET_TYPE)
                        .withParameterType(STRING_TYPE)
                        .withParameterType(CLASS_TYPE)
                        .withArgument(
                                new MethodParameterReferenceExpressionBuilder()
                                        .withMethodParameter(rowParameter)
                                        .build())
                        .withArgument(
                                new StringLiteralExpressionBuilder()
                                        .withValue(info.logicalName())
                                        .build())
                        .withArgument(
                                new ClassLiteralExpressionBuilder()
                                        .withType(info.field().getType())
                                        .build())
                        .build();
        return new CastExpressionBuilder()
                .withType(info.field().getType())
                .withExpression(call)
                .build();
    }

    /** The {@code org.kekrop.database.core.metadata.JdbcValues} reader method name for {@code logicalType}
     * (not an {@code @link} — see {@link #generateHydrationMembers}'s Javadoc: no main-sources
     * dependency on {@code kekrop-database-core}). Never invoked for {@link ColumnType#ENUM} — {@link
     * #buildJdbcReadCall} special-cases it into {@link #buildJdbcEnumReadCall} before reaching here; the
     * {@code ENUM} arm below exists only because the switch must stay exhaustive with no {@code default}
     * (adding a logical type without extending every mapping must be a compile error, never a
     * silent gap). {@code JSONB} reads through the string reader, which also covers the driver-native
     * object a {@code jsonb} column comes back as ({@code DATABASE-CORE-VALUES-1}).
     *
     * @param logicalType the attribute's logical type
     * @return the reader method's name
     * @throws IllegalStateException for {@link ColumnType#ENUM}, which never reaches this method
     */
    @NotNull
    private static String jdbcValuesMethodFor(@NotNull ColumnType logicalType) {
        return switch (logicalType) {
            case STRING, TEXT, JSONB -> "string";
            case INT -> "integer";
            case LONG -> "longValue";
            case BOOL -> "booleanValue";
            case DECIMAL -> "decimal";
            case TIMESTAMP -> "instant";
            case DATE -> "date";
            case UUID -> "uuid";
            case BYTES -> "bytes";
            case ENUM ->
                    throw new IllegalStateException(
                            "ColumnType.ENUM never reaches jdbcValuesMethodFor — buildJdbcReadCall special-cases it "
                                    + "into buildJdbcEnumReadCall first");
        };
    }

    /** The Java wrapper type {@link #jdbcValuesMethodFor(ColumnType)}'s reader actually returns. Never
     * invoked for {@link ColumnType#ENUM} — see that method's own Javadoc for why its {@code ENUM} arm
     * still exists. */
    @NotNull
    private static KekropType jdbcValuesJavaType(@NotNull ColumnType logicalType) {
        return switch (logicalType) {
            case STRING, TEXT, JSONB -> STRING_TYPE;
            case INT -> INTEGER_TYPE;
            case LONG -> LONG_WRAPPER_TYPE;
            case BOOL -> BOOLEAN_WRAPPER_TYPE;
            case DECIMAL -> BIG_DECIMAL_TYPE;
            case TIMESTAMP -> INSTANT_TYPE;
            case DATE -> LOCAL_DATE_TYPE;
            case UUID -> UUID_TYPE;
            case BYTES -> BYTE_ARRAY_TYPE;
            case ENUM ->
                    throw new IllegalStateException(
                            "ColumnType.ENUM never reaches jdbcValuesJavaType — buildJdbcReadCall special-cases it "
                                    + "into buildJdbcEnumReadCall first");
        };
    }

    /**
     * Builds {@code Object kekropAttributeValue(String attributeName)}: one {@code if
     * (attributeName.equals(logicalName)) return this.field;} per attribute (no {@code else} needed —
     * each arm returns), followed by an unconditional throw for an unrecognized name (structurally
     * unreachable through the framework's own generated callers, which only ever pass a name enumerated
     * in this entity's own {@code TableMeta}).
     * <p>
     * <p>The {@code version} arm: {@code DATABASE-HANDLER-VERSION-5}.
     * <p>
     * <b>Never actually reached for "version" once lands (kekrop-database-core).</b>
     * {@code CrudExecutor.bindSlots} special-cases exactly this one attribute name: it always substitutes
     * the NEW version being written (the literal {@code 1} on INSERT, or {@code current + 1} on UPDATE)
     * in place of calling this method, so this arm is dead code on the version-checked write path in
     * ordinary operation — kept as the honest fallback (any OTHER caller reaching {@code
     * kekropAttributeValue("version")} through the generic attribute lane still gets a real answer, not
     * a throw) and for symmetry with every other attribute's arm above.
     */
    @NotNull
    private KekropPlainMethod buildKekropAttributeValue(
            @NotNull KekropPlainClass entity,
            @NotNull List<AttributeInfo> attributeInfos,
            @NotNull KekropClassField kekropVersionField,
            @Nullable KekropClassField kekropCreatedAtField,
            @Nullable KekropClassField kekropUpdatedAtField,
            @Nullable KekropClassField kekropExternalIdField,
            boolean hasDonorSuperclass,
            @Nullable KekropComplexType immediateSuperclassType) {
        KekropMethodParameter attributeNameParameter =
                new KekropMethodParameterBuilder("attributeName", STRING_TYPE).build();
        // PROTECTED (never narrower) when this entity chains into a donor's own
        // kekropAttributeValue below — Java requires an override's access to be at least as visible
        // as
        // the method it overrides, and the donor declares its own kekropAttributeValue PROTECTED
        // (TableSuperclassHandler) so a cross-package donor/entity pair still compiles/links. An
        // entity
        // with no donor superclass keeps the earlier PACKAGE_PRIVATE access, unchanged.
        KekropPlainMethodBuilder builder =
                new KekropPlainMethodBuilder(KEKROP_ATTRIBUTE_VALUE_METHOD, OBJECT_RETURN_TYPE)
                        .withOwnClass(entity)
                        .withAccessLevel(
                                hasDonorSuperclass
                                        ? AccessLevel.PROTECTED
                                        : AccessLevel.PACKAGE_PRIVATE)
                        .withParameter(attributeNameParameter);

        appendAttributeValueFieldArms(builder, attributeInfos, attributeNameParameter);

        // The implicit version arm, mirroring the loop's own shape —
        // GeneratedSupport.stringEquals(attributeName, "version") guarding `return
        // this.kekropVersion;`.
        // Entity-only: a donor never carries the framework-owned version field, so this arm is
        // never
        // part of appendAttributeValueFieldArms/appendAttributeValueTail's shared shape.
        appendStringEqualsFieldArm(
                builder, attributeNameParameter, VERSION_ATTRIBUTE_NAME, kekropVersionField);

        // The two timestamp arms, same shape as the version arm above, but ONLY
        // when the matching @Table flag is set (the fields are non-null exactly then) — an entity
        // with
        // both flags off adds neither arm, byte-for-byte unchanged.
        if (kekropCreatedAtField != null) {
            appendStringEqualsFieldArm(
                    builder,
                    attributeNameParameter,
                    CREATED_AT_ATTRIBUTE_NAME,
                    kekropCreatedAtField);
        }
        if (kekropUpdatedAtField != null) {
            appendStringEqualsFieldArm(
                    builder,
                    attributeNameParameter,
                    UPDATED_AT_ATTRIBUTE_NAME,
                    kekropUpdatedAtField);
        }
        // The external_id arm, same shape as the two above.
        if (kekropExternalIdField != null) {
            appendStringEqualsFieldArm(
                    builder,
                    attributeNameParameter,
                    EXTERNAL_ID_ATTRIBUTE_NAME,
                    kekropExternalIdField);
        }

        appendAttributeValueTail(
                builder,
                attributeNameParameter,
                hasDonorSuperclass,
                immediateSuperclassType,
                entity.getQName());

        return builder.build();
    }

    /**
     * Appends {@code if (GeneratedSupport.stringEquals(attributeName, "literalName")) return
     * this.field;} to a {@code kekropAttributeValue}-shaped method under construction — the shared shape
     * behind the version arm and, since the created_at/updated_at arms: an attribute
     * with no backing Java field (framework-owned, no {@code @Attribute}), unlike {@link
     * #appendAttributeValueFieldArms} which reads {@link AttributeInfo#logicalName} off an actual
     * declared attribute.
     */
    private static void appendStringEqualsFieldArm(
            @NotNull KekropPlainMethodBuilder builder,
            @NotNull KekropMethodParameter attributeNameParameter,
            @NotNull String literalName,
            @NotNull KekropClassField field) {
        KekropExpression equalsCall =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(null)
                        .withOwnerType(GENERATED_SUPPORT_TYPE)
                        .withMethodName("stringEquals")
                        .withReturnType(BOOLEAN_RETURN_TYPE)
                        .withParameterType(STRING_TYPE)
                        .withParameterType(STRING_TYPE)
                        .withArgument(
                                new MethodParameterReferenceExpressionBuilder()
                                        .withMethodParameter(attributeNameParameter)
                                        .build())
                        .withArgument(
                                new StringLiteralExpressionBuilder().withValue(literalName).build())
                        .build();
        builder.withStatement(
                new IfStatementBuilder()
                        .withCondition(equalsCall)
                        .withThenStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new FieldAccessorExpressionBuilder()
                                                        .withTarget(
                                                                new ThisExpressionBuilder().build())
                                                        .withField(field)
                                                        .build())
                                        .build())
                        .build());
    }

    /**
     * Builds {@code void kekropWriteId(long id) { this.kekropId = (Long) id; }} — boxes the primitive
     * {@code long} parameter to {@link Long} via a reference-target cast (kekrop-bytecode lowers a
     * primitive-to-reference cast to {@code Wrapper.valueOf}).
     */
    @NotNull
    private KekropPlainMethod buildKekropWriteId(
            @NotNull KekropPlainClass entity, @NotNull KekropClassField kekropIdField) {
        KekropMethodParameter idParameter =
                new KekropMethodParameterBuilder("id", LONG_PRIMITIVE_TYPE).build();
        return new KekropPlainMethodBuilder(KEKROP_WRITE_ID_METHOD, VOID_RETURN_TYPE)
                .withOwnClass(entity)
                .withAccessLevel(AccessLevel.PACKAGE_PRIVATE)
                .withParameter(idParameter)
                .withStatement(
                        new VariableAssignmentStatementBuilder()
                                .withTarget(
                                        new FieldAccessorExpressionBuilder()
                                                .withTarget(new ThisExpressionBuilder().build())
                                                .withField(kekropIdField)
                                                .build())
                                .withValue(
                                        new CastExpressionBuilder()
                                                .withType(LONG_WRAPPER_TYPE)
                                                .withExpression(
                                                        new MethodParameterReferenceExpressionBuilder()
                                                                .withMethodParameter(idParameter)
                                                                .build())
                                                .build())
                                .build())
                .build();
    }

    /**
     * Builds {@code Long kekropVersionValue { return this.kekropVersion; } } — the read
     * accessor {@code CrudExecutor}'s write path ({@code kekrop-database-core}) reads the current
     * version off of, through the {@code EntityAccess.versionValue} shell override below (see {@link
     * #generateEntityAccessShell}), to bind into {@code UPDATE ... AND version = ?}. Returns the field's
     * boxed value as-is (nullable, never unboxed here) — mirrors {@link #buildKekropSnapshotValue}'s own
     * shape.
     */
    @NotNull
    private KekropPlainMethod buildKekropVersionValue(
            @NotNull KekropPlainClass entity, @NotNull KekropClassField kekropVersionField) {
        return new KekropPlainMethodBuilder(
                        KEKROP_VERSION_VALUE_METHOD,
                        new KekropReturnTypeBuilder(LONG_WRAPPER_TYPE).build())
                .withOwnClass(entity)
                .withAccessLevel(AccessLevel.PACKAGE_PRIVATE)
                .withStatement(
                        new ReturnStatementBuilder()
                                .withExpression(
                                        new FieldAccessorExpressionBuilder()
                                                .withTarget(new ThisExpressionBuilder().build())
                                                .withField(kekropVersionField)
                                                .build())
                                .build())
                .build();
    }

    /**
     * Builds {@code void kekropWriteVersion(long version) { this.kekropVersion = (Long) version; } }
     * — the write accessor {@code CrudExecutor}'s write path ({@code kekrop-database-core})
     * calls, through the {@code EntityAccess.writeVersion} shell override below (see {@link
     * #generateEntityAccessShell}), to store the new version after a successful INSERT/UPDATE; identical
     * shape to {@link #buildKekropWriteId}.
     */
    @NotNull
    private KekropPlainMethod buildKekropWriteVersion(
            @NotNull KekropPlainClass entity, @NotNull KekropClassField kekropVersionField) {
        KekropMethodParameter versionParameter =
                new KekropMethodParameterBuilder("version", LONG_PRIMITIVE_TYPE).build();
        return new KekropPlainMethodBuilder(KEKROP_WRITE_VERSION_METHOD, VOID_RETURN_TYPE)
                .withOwnClass(entity)
                .withAccessLevel(AccessLevel.PACKAGE_PRIVATE)
                .withParameter(versionParameter)
                .withStatement(
                        new VariableAssignmentStatementBuilder()
                                .withTarget(
                                        new FieldAccessorExpressionBuilder()
                                                .withTarget(new ThisExpressionBuilder().build())
                                                .withField(kekropVersionField)
                                                .build())
                                .withValue(
                                        new CastExpressionBuilder()
                                                .withType(LONG_WRAPPER_TYPE)
                                                .withExpression(
                                                        new MethodParameterReferenceExpressionBuilder()
                                                                .withMethodParameter(
                                                                        versionParameter)
                                                                .build())
                                                .build())
                                .build())
                .build();
    }

    /**
     * Creates the per-entity {@code <Entity>KekropAccess} shell, same package
     * as the entity, implementing {@code EntityAccess}: a public no-arg constructor plus one-line
     * delegations into the SAME entity's just-generated hydration members ({@code
     * MethodInvocationExpression} referencing those exact method objects — resolved by {@code ownClass}
     * at the write side, so it correctly targets the entity class regardless of the shell being a
     * different class). {@code attributeValue(KekropEntity, String)}, {@code writeId(KekropEntity,
     * long)}, {@code versionValue(KekropEntity)} and {@code writeVersion(KekropEntity, long)} cast the
     * erased entity parameter to the concrete entity and call the entity's {@code kekropAttributeValue},
     * {@code kekropWriteId}, {@code kekropVersionValue} and {@code kekropWriteVersion}; {@code
     * fromRow(ResultSet)} returns the entity's static {@code kekropFromRow} result directly, an {@code
     * Entity} to {@code KekropEntity} widening that needs no cast ({@code DATABASE-HANDLER-SHELL-2}).
     * <p>
     * The shell's own method signatures use the ERASED {@code EntityAccess<T>} parameter/return shapes
     * ({@code KekropEntity}, never the concrete entity type) — required for {@code
     * getMethod}/{@code invokeinterface} resolution to find them at all (no javac-style covariant-return
     * bridge method is generated; matching the interface's own erased descriptor exactly is what makes
     * these the ACTUAL override, not an unrelated overload).
     * <p>
     * Also generates {@code public static Class kekropEntityType}, whose single statement
     * returns the entity's class literal — <b>unchanged by the per-entity registrar
     * ("no change to any other generated member"), though it is no longer
     * called from the registrar.</b> Historically it existed so the FIXED, foreign-package
     * {@code org.kekrop.database.generated.KekropRegistrar} could obtain a package-private entity's
     * class literal without failing the JVM's link-time access check at its own (foreign) emission site
     * — see {@link #generateEntityRegistrar}'s Javadoc for why that constraint no longer binds now that
     * the registrar is per-entity and co-located in the SAME package as the entity, and therefore builds
     * its own class literal directly instead of calling back into this method's return value.
     * <p>
     * Returns the built {@code kekropEntityType} method object (unused by {@link
     * #generateEntityRegistrar}, kept only because this member itself is unchanged); a future caller
     * needing it may still reference the object directly, the same cross-class, same-run static-call
     * mechanism {@code fromRow} above already uses.
     */
    @NotNull
    private KekropPlainMethod generateEntityAccessShell(
            @NotNull Context ctx,
            @NotNull KekropComplexType entityType,
            @NotNull KekropComplexType shellType,
            @NotNull HydrationMembers hydration) {
        KekropPlainClassBuilder shellBuilder = ctx.createClass(shellType.getName());
        shellBuilder.withInterface(ENTITY_ACCESS_TYPE);
        KekropPlainClass shellSnapshot = shellBuilder.build();

        shellBuilder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(shellSnapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build());

        // (historical): public static Class kekropEntityType { return Entity.class; } —
        // kept unchanged (this method's own Javadoc above), though the per-entity registrar
        // no longer calls it.
        KekropPlainMethod kekropEntityTypeMethod =
                new KekropPlainMethodBuilder("kekropEntityType", CLASS_RETURN_TYPE)
                        .withOwnClass(shellSnapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new ClassLiteralExpressionBuilder()
                                                        .withType(entityType)
                                                        .build())
                                        .build())
                        .build();
        shellBuilder.withMethod(kekropEntityTypeMethod);

        KekropMethodParameter attrEntityParameter =
                new KekropMethodParameterBuilder("entity", KEKROP_ENTITY_TYPE).build();
        KekropMethodParameter attributeNameParameter =
                new KekropMethodParameterBuilder("attributeName", STRING_TYPE).build();
        shellBuilder.withMethod(
                new KekropPlainMethodBuilder("attributeValue", OBJECT_RETURN_TYPE)
                        .withOwnClass(shellSnapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withParameter(attrEntityParameter)
                        .withParameter(attributeNameParameter)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new MethodInvocationExpressionBuilder()
                                                        .withTarget(
                                                                castToEntity(
                                                                        entityType,
                                                                        attrEntityParameter))
                                                        .withMethod(
                                                                hydration.kekropAttributeValue())
                                                        .withArgument(
                                                                new MethodParameterReferenceExpressionBuilder()
                                                                        .withMethodParameter(
                                                                                attributeNameParameter)
                                                                        .build())
                                                        .build())
                                        .build())
                        .build());

        KekropMethodParameter writeEntityParameter =
                new KekropMethodParameterBuilder("entity", KEKROP_ENTITY_TYPE).build();
        KekropMethodParameter idParameter =
                new KekropMethodParameterBuilder("id", LONG_PRIMITIVE_TYPE).build();
        shellBuilder.withMethod(
                new KekropPlainMethodBuilder("writeId", VOID_RETURN_TYPE)
                        .withOwnClass(shellSnapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withParameter(writeEntityParameter)
                        .withParameter(idParameter)
                        .withStatement(
                                new MethodInvocationExpressionBuilder()
                                        .withTarget(castToEntity(entityType, writeEntityParameter))
                                        .withMethod(hydration.kekropWriteId())
                                        .withArgument(
                                                new MethodParameterReferenceExpressionBuilder()
                                                        .withMethodParameter(idParameter)
                                                        .build())
                                        .build())
                        .build());

        // VersionValue/writeVersion, generated UNCONDITIONALLY (same as attributeValue/writeId
        // above) — the hidden kekropVersion field and its two entity-side accessors exist on every
        // entity regardless of any hook declaration, so their shell overrides never need a
        // HydrationMembers-nullability gate the way the hook overrides below do.
        KekropMethodParameter versionValueEntityParameter =
                new KekropMethodParameterBuilder("entity", KEKROP_ENTITY_TYPE).build();
        shellBuilder.withMethod(
                new KekropPlainMethodBuilder(
                                "versionValue",
                                new KekropReturnTypeBuilder(LONG_WRAPPER_TYPE).build())
                        .withOwnClass(shellSnapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withParameter(versionValueEntityParameter)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new MethodInvocationExpressionBuilder()
                                                        .withTarget(
                                                                castToEntity(
                                                                        entityType,
                                                                        versionValueEntityParameter))
                                                        .withMethod(hydration.kekropVersionValue())
                                                        .build())
                                        .build())
                        .build());

        KekropMethodParameter writeVersionEntityParameter =
                new KekropMethodParameterBuilder("entity", KEKROP_ENTITY_TYPE).build();
        KekropMethodParameter versionParameter =
                new KekropMethodParameterBuilder("version", LONG_PRIMITIVE_TYPE).build();
        shellBuilder.withMethod(
                new KekropPlainMethodBuilder("writeVersion", VOID_RETURN_TYPE)
                        .withOwnClass(shellSnapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withParameter(writeVersionEntityParameter)
                        .withParameter(versionParameter)
                        .withStatement(
                                new MethodInvocationExpressionBuilder()
                                        .withTarget(
                                                castToEntity(
                                                        entityType, writeVersionEntityParameter))
                                        .withMethod(hydration.kekropWriteVersion())
                                        .withArgument(
                                                new MethodParameterReferenceExpressionBuilder()
                                                        .withMethodParameter(versionParameter)
                                                        .build())
                                        .build())
                        .build());

        // WriteCreatedAt/writeUpdatedAt shell overrides, generated ONLY when the
        // matching hidden field/writer exist (i.e. iff the matching @Table flag is set) — an entity
        // with
        // the flag off relies on EntityAccess's own no-op default instead, exactly like the hook
        // overrides just above rely on the interface's no-op defaults when no hook is declared.
        if (hydration.kekropWriteCreatedAt() != null) {
            KekropMethodParameter writeCreatedAtEntityParameter =
                    new KekropMethodParameterBuilder("entity", KEKROP_ENTITY_TYPE).build();
            KekropMethodParameter createdAtParameter =
                    new KekropMethodParameterBuilder("createdAt", INSTANT_TYPE).build();
            shellBuilder.withMethod(
                    new KekropPlainMethodBuilder("writeCreatedAt", VOID_RETURN_TYPE)
                            .withOwnClass(shellSnapshot)
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withParameter(writeCreatedAtEntityParameter)
                            .withParameter(createdAtParameter)
                            .withStatement(
                                    new MethodInvocationExpressionBuilder()
                                            .withTarget(
                                                    castToEntity(
                                                            entityType,
                                                            writeCreatedAtEntityParameter))
                                            .withMethod(hydration.kekropWriteCreatedAt())
                                            .withArgument(
                                                    new MethodParameterReferenceExpressionBuilder()
                                                            .withMethodParameter(createdAtParameter)
                                                            .build())
                                            .build())
                            .build());
        }
        if (hydration.kekropWriteUpdatedAt() != null) {
            KekropMethodParameter writeUpdatedAtEntityParameter =
                    new KekropMethodParameterBuilder("entity", KEKROP_ENTITY_TYPE).build();
            KekropMethodParameter updatedAtParameter =
                    new KekropMethodParameterBuilder("updatedAt", INSTANT_TYPE).build();
            shellBuilder.withMethod(
                    new KekropPlainMethodBuilder("writeUpdatedAt", VOID_RETURN_TYPE)
                            .withOwnClass(shellSnapshot)
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withParameter(writeUpdatedAtEntityParameter)
                            .withParameter(updatedAtParameter)
                            .withStatement(
                                    new MethodInvocationExpressionBuilder()
                                            .withTarget(
                                                    castToEntity(
                                                            entityType,
                                                            writeUpdatedAtEntityParameter))
                                            .withMethod(hydration.kekropWriteUpdatedAt())
                                            .withArgument(
                                                    new MethodParameterReferenceExpressionBuilder()
                                                            .withMethodParameter(updatedAtParameter)
                                                            .build())
                                            .build())
                            .build());
        }

        // WriteExternalId shell override, generated ONLY when the matching hidden
        // field/writer exist (i.e. iff the matching @Table flag is set) — same shape as
        // writeCreatedAt/
        // writeUpdatedAt above, String-typed instead of Instant-typed.
        if (hydration.kekropWriteExternalId() != null) {
            KekropMethodParameter writeExternalIdEntityParameter =
                    new KekropMethodParameterBuilder("entity", KEKROP_ENTITY_TYPE).build();
            KekropMethodParameter externalIdParameter =
                    new KekropMethodParameterBuilder("externalId", STRING_TYPE).build();
            shellBuilder.withMethod(
                    new KekropPlainMethodBuilder("writeExternalId", VOID_RETURN_TYPE)
                            .withOwnClass(shellSnapshot)
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withParameter(writeExternalIdEntityParameter)
                            .withParameter(externalIdParameter)
                            .withStatement(
                                    new MethodInvocationExpressionBuilder()
                                            .withTarget(
                                                    castToEntity(
                                                            entityType,
                                                            writeExternalIdEntityParameter))
                                            .withMethod(hydration.kekropWriteExternalId())
                                            .withArgument(
                                                    new MethodParameterReferenceExpressionBuilder()
                                                            .withMethodParameter(
                                                                    externalIdParameter)
                                                            .build())
                                            .build())
                            .build());
        }

        KekropMethodParameter rowParameter =
                new KekropMethodParameterBuilder("row", RESULT_SET_TYPE).build();
        shellBuilder.withMethod(
                new KekropPlainMethodBuilder("fromRow", KEKROP_ENTITY_RETURN_TYPE)
                        .withOwnClass(shellSnapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withThrowable(SQL_EXCEPTION_TYPE)
                        .withParameter(rowParameter)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new MethodInvocationExpressionBuilder()
                                                        .withTarget(null)
                                                        .withMethod(hydration.kekropFromRow())
                                                        .withArgument(
                                                                new MethodParameterReferenceExpressionBuilder()
                                                                        .withMethodParameter(
                                                                                rowParameter)
                                                                        .build())
                                                        .build())
                                        .build())
                        .build());

        // hook overrides — generated ONLY for the hook kinds this entity actually declares
        // (HydrationMembers' nullability mirrors HookInfo's, see its own Javadoc): an entity
        // declaring none
        // of the three shell-overrides none of EntityAccess's five hook/snapshot default methods,
        // which is the entire
        // mechanism behind an entity paying nothing for a hook it does not use — the interface's
        // own
        // no-op default answers every EntityAccess caller instead.
        // The declaration signal (DATABASE-HANDLER-HOOK-11): unlike the hook methods above, these
        // three are
        // generated for EVERY entity, because EntityAccess defaults them to true (the safe answer
        // for a
        // hand-written access) and a generated access must say false when it declares no hook,
        // which is
        // what lets core take a single-statement path. The glue member is non-null exactly when the
        // entity
        // or a donor above it declares the hook, so it is the answer.
        shellBuilder.withMethod(
                buildDeclaresOverride(
                        shellSnapshot,
                        "declaresBeforeInsert",
                        hydration.kekropBeforeInsert() != null));
        shellBuilder.withMethod(
                buildDeclaresOverride(
                        shellSnapshot,
                        "declaresBeforeUpdate",
                        hydration.kekropBeforeUpdate() != null));
        shellBuilder.withMethod(
                buildDeclaresOverride(
                        shellSnapshot,
                        "declaresBeforeDelete",
                        hydration.kekropBeforeDelete() != null));
        if (hydration.kekropBeforeInsert() != null) {
            shellBuilder.withMethod(
                    buildShellHookOverride(
                            shellSnapshot,
                            entityType,
                            "beforeInsert",
                            hydration.kekropBeforeInsert(),
                            false));
        }
        if (hydration.kekropBeforeDelete() != null) {
            shellBuilder.withMethod(
                    buildShellHookOverride(
                            shellSnapshot,
                            entityType,
                            "beforeDelete",
                            hydration.kekropBeforeDelete(),
                            false));
        }
        if (hydration.kekropBeforeUpdate() != null) {
            shellBuilder.withMethod(
                    buildShellHookOverride(
                            shellSnapshot,
                            entityType,
                            "beforeUpdate",
                            hydration.kekropBeforeUpdate(),
                            true));

            KekropMethodParameter snapshotEntityParameter =
                    new KekropMethodParameterBuilder("entity", KEKROP_ENTITY_TYPE).build();
            shellBuilder.withMethod(
                    new KekropPlainMethodBuilder("snapshot", KEKROP_ENTITY_RETURN_TYPE)
                            .withOwnClass(shellSnapshot)
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withParameter(snapshotEntityParameter)
                            .withStatement(
                                    new ReturnStatementBuilder()
                                            .withExpression(
                                                    new MethodInvocationExpressionBuilder()
                                                            .withTarget(
                                                                    castToEntity(
                                                                            entityType,
                                                                            snapshotEntityParameter))
                                                            .withMethod(
                                                                    Objects.requireNonNull(
                                                                            hydration
                                                                                    .kekropSnapshotValue(),
                                                                            "kekropSnapshotValue must be generated whenever kekropBeforeUpdate is"))
                                                            .build())
                                            .build())
                            .build());

            KekropMethodParameter refreshEntityParameter =
                    new KekropMethodParameterBuilder("entity", KEKROP_ENTITY_TYPE).build();
            shellBuilder.withMethod(
                    new KekropPlainMethodBuilder("refreshSnapshot", VOID_RETURN_TYPE)
                            .withOwnClass(shellSnapshot)
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withParameter(refreshEntityParameter)
                            .withStatement(
                                    new MethodInvocationExpressionBuilder()
                                            .withTarget(
                                                    castToEntity(
                                                            entityType, refreshEntityParameter))
                                            .withMethod(
                                                    Objects.requireNonNull(
                                                            hydration.kekropRefreshSnapshot(),
                                                            "kekropRefreshSnapshot must be generated whenever kekropBeforeUpdate is"))
                                            .build())
                            .build());
        }
        return kekropEntityTypeMethod;
    }

    /**
     * Builds one {@code boolean declaresBefore<Kind>() { return <declared>; }} shell override
     * (DATABASE-HANDLER-HOOK-11).
     */
    private static @NotNull KekropPlainMethod buildDeclaresOverride(
            @NotNull KekropPlainClass shellSnapshot, @NotNull String name, boolean declared) {
        return new KekropPlainMethodBuilder(name, BOOLEAN_RETURN_TYPE)
                .withOwnClass(shellSnapshot)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withStatement(
                        new ReturnStatementBuilder()
                                .withExpression(
                                        new BooleanLiteralExpressionBuilder()
                                                .withValue(declared)
                                                .build())
                                .build())
                .build();
    }

    /**
     * Builds one {@code EntityAccess} shell override — {@code void <name>(KekropEntity entity[,
     * KekropEntity snapshot])} — that casts the erased {@code entity} parameter down to the concrete
     * entity type and delegates into the SAME entity-side glue method {@link #buildKekropHookGlue} just
     * built ({@code kekropBeforeInsert}/{@code kekropBeforeUpdate}/{@code kekropBeforeDelete}). {@code
     * withSnapshotParameter} adds the interface's second, erased {@code snapshot} parameter (only {@code
     * beforeUpdate} carries one) and casts it down the same way before forwarding it as the glue method's
     * sole argument. A {@code null} snapshot ("no snapshot captured yet") passes through the cast
     * unchanged and reaches the hook as a {@code null} {@code old} parameter without throwing
     * ({@code DATABASE-HANDLER-HOOK-10}).
     */
    @NotNull
    private KekropPlainMethod buildShellHookOverride(
            @NotNull KekropPlainClass shellSnapshot,
            @NotNull KekropComplexType entityType,
            @NotNull String overrideName,
            @NotNull KekropPlainMethod glueMethod,
            boolean withSnapshotParameter) {
        KekropMethodParameter entityParameter =
                new KekropMethodParameterBuilder("entity", KEKROP_ENTITY_TYPE).build();
        KekropPlainMethodBuilder builder =
                new KekropPlainMethodBuilder(overrideName, VOID_RETURN_TYPE)
                        .withOwnClass(shellSnapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withParameter(entityParameter);
        MethodInvocationExpressionBuilder callBuilder =
                new MethodInvocationExpressionBuilder()
                        .withTarget(castToEntity(entityType, entityParameter))
                        .withMethod(glueMethod);
        if (withSnapshotParameter) {
            KekropMethodParameter snapshotParameter =
                    new KekropMethodParameterBuilder("snapshot", KEKROP_ENTITY_TYPE).build();
            builder.withParameter(snapshotParameter);
            callBuilder.withArgument(castToEntity(entityType, snapshotParameter));
        }
        builder.withStatement(callBuilder.build());
        return builder.build();
    }

    /** {@code (Entity) entityParameter} — narrows the erased {@code KekropEntity} parameter for the call. */
    @NotNull
    private static KekropExpression castToEntity(
            @NotNull KekropComplexType entityType, @NotNull KekropMethodParameter entityParameter) {
        return new CastExpressionBuilder()
                .withType(entityType)
                .withExpression(
                        new MethodParameterReferenceExpressionBuilder()
                                .withMethodParameter(entityParameter)
                                .build())
                .build();
    }

    /**
     * Bakes this entity's {@code org.kekrop.database.core.metadata.TableMeta} (not an {@code @link} —
     * see {@link #generateHydrationMembers}'s Javadoc: no main-sources dependency on
     * {@code kekrop-database-core}) as a {@code new TableMeta(...)}
     * expression: resolved logical name, {@link SchemaMode}, and its baked
     * {@code List<AttributeMeta>}/{@code List<IndexMeta>}.
     */
    @NotNull
    private KekropExpression buildTableMetaExpression(
            @NotNull Context ctx,
            @NotNull KekropPlainClass entity,
            @NotNull KekropAnnotation table,
            @NotNull List<AttributeInfo> attributeInfos,
            @NotNull List<AttributeInfo> donorChainAttributeInfos,
            @NotNull List<IndexInfo> donorChainIndexInfos,
            boolean createdAtFlag,
            boolean updatedAtFlag,
            boolean externalIdFlag) {
        String tableName = tableLogicalName(entity.getQName(), table);
        KekropAnnotationParameter schemaModeParameter = table.getValues().get("schemaMode");
        String schemaModeConstant =
                schemaModeParameter == null
                        ? SchemaMode.MANAGED.name()
                        : schemaModeParameter.getEnumConstant().getConstantName();

        return new NewExpressionBuilder()
                .withType(TABLE_META_TYPE)
                .withArgument(new StringLiteralExpressionBuilder().withValue(tableName).build())
                .withArgument(
                        new EnumLiteralExpressionBuilder()
                                .withEnumType(SCHEMA_MODE_TYPE)
                                .withEnumConstantName(schemaModeConstant)
                                .build())
                .withArgument(
                        buildAttributeMetaListExpression(
                                ctx,
                                attributeInfos,
                                donorChainAttributeInfos,
                                createdAtFlag,
                                updatedAtFlag,
                                externalIdFlag))
                .withArgument(
                        buildIndexMetaListExpression(table, donorChainIndexInfos, externalIdFlag))
                .build();
    }

    /**
     * {@code Arrays.asList(new AttributeMeta[]{..., version})} — one resolved {@code AttributeMeta} per
     * declared {@code @Attribute}, plus the implicit {@code version} attribute, unconditionally
     * appended last: every entity's baked list therefore always carries at least one element, so the
     * empty-array special case a purely {@code @Attribute}-driven list once needed is gone — {@code
     * sizedEmptyArray} is never reached from here any more (still used elsewhere, e.g. {@link
     * #buildFieldNamesMapExpression}).
     */
    @NotNull
    private KekropExpression buildAttributeMetaListExpression(
            @NotNull Context ctx,
            @NotNull List<AttributeInfo> attributeInfos,
            @NotNull List<AttributeInfo> donorChainAttributeInfos,
            boolean createdAtFlag,
            boolean updatedAtFlag,
            boolean externalIdFlag) {
        NewArrayExpressionBuilder arrayBuilder =
                new NewArrayExpressionBuilder().withType(ATTRIBUTE_META_TYPE);
        // The donor chain's own contribution (top-down: the topmost donor's
        // attributes first) is baked FIRST, ahead of this entity's own — "TableMeta for the entity
        // is
        // the donor chain's contribution plus its own" (design record). Empty for an entity
        // with no donor superclass, so this loop contributes nothing there — byte-for-byte
        // unchanged.
        for (AttributeInfo info : donorChainAttributeInfos) {
            arrayBuilder.withInitializer(buildAttributeMetaExpression(ctx, info));
        }
        for (AttributeInfo info : attributeInfos) {
            arrayBuilder.withInitializer(buildAttributeMetaExpression(ctx, info));
        }
        arrayBuilder.withInitializer(buildVersionAttributeMetaExpression());
        // Appended last, iff the matching @Table flag is set — an entity with both
        // flags off bakes byte-for-byte the same list as without them.
        if (createdAtFlag) {
            arrayBuilder.withInitializer(
                    buildTimestampAttributeMetaExpression(CREATED_AT_ATTRIBUTE_NAME, true, false));
        }
        if (updatedAtFlag) {
            arrayBuilder.withInitializer(
                    buildTimestampAttributeMetaExpression(UPDATED_AT_ATTRIBUTE_NAME, false, true));
        }
        // The framework-owned external_id column, appended last (after created_at/
        // updated_at, mirroring their own append order) iff the matching @Table flag is set — an
        // entity
        // with all three flags off bakes byte-for-byte the same list as without them.
        if (externalIdFlag) {
            arrayBuilder.withInitializer(buildExternalIdAttributeMetaExpression());
        }
        return arraysAsListCall(arrayBuilder.build());
    }

    /**
     * Bakes one framework-owned timestamp attribute: {@code new
     * AttributeMeta("created_at"/"updated_at", ColumnType.TIMESTAMP, -1, -1, -1, true, (String) null,
     * createdAtColumn, updatedAtColumn)} — {@code TIMESTAMP} has {@code ParameterKind.NONE} (no
     * length/precision/scale, same shape as {@link #buildVersionAttributeMetaExpression}), {@code notNull}
     * is {@code true} (both columns are {@code NOT NULL} in the schema by construction — {@code
     * CrudExecutor} always populates them itself before the statement runs, item 5), it is never a
     * reference, and the trailing pair is the explicit {@code
     * org.kekrop.database.core.metadata.AttributeMeta#createdAtColumn}/{@code
     * org.kekrop.database.core.metadata.AttributeMeta#updatedAtColumn} marker —
     * both inaccessible from this main-source javadoc's link resolution, same reason as above (this
     * module depends on {@code kekrop-database-core} at test scope only) —
     * mutually exclusive by construction here (each call site passes exactly one {@code true}), which
     * {@code CrudExecutor}'s write path keys its stamping on, never the column NAME alone
     * ({@code DATABASE-HANDLER-TIMESTAMP-6}, {@link #CREATED_AT_ATTRIBUTE_NAME}'s own Javadoc).
     */
    @NotNull
    private KekropExpression buildTimestampAttributeMetaExpression(
            @NotNull String columnName, boolean createdAtColumn, boolean updatedAtColumn) {
        return new NewExpressionBuilder()
                .withType(ATTRIBUTE_META_TYPE)
                .withArgument(new StringLiteralExpressionBuilder().withValue(columnName).build())
                .withArgument(
                        new EnumLiteralExpressionBuilder()
                                .withEnumType(KEKROP_TYPE_ENUM_TYPE)
                                .withEnumConstantName(ColumnType.TIMESTAMP.name())
                                .build())
                .withArgument(new IntLiteralExpressionBuilder().withValue(-1).build())
                .withArgument(new IntLiteralExpressionBuilder().withValue(-1).build())
                .withArgument(new IntLiteralExpressionBuilder().withValue(-1).build())
                .withArgument(new BooleanLiteralExpressionBuilder().withValue(true).build())
                // (String) null — same load-bearing cast as buildAttributeMetaExpression's own
                // referenceTableExpression: a bare null literal would report java.lang.Object and
                // mismatch
                // AttributeMeta's real constructor descriptor (ExpressionTypes.descriptorOf).
                .withArgument(
                        new CastExpressionBuilder()
                                .withType(STRING_TYPE)
                                .withExpression(new NullExpressionBuilder().build())
                                .build())
                .withArgument(
                        new BooleanLiteralExpressionBuilder().withValue(createdAtColumn).build())
                .withArgument(
                        new BooleanLiteralExpressionBuilder().withValue(updatedAtColumn).build())
                .build();
    }

    /**
     * Bakes one framework-owned {@code external_id} attribute: {@code new
     * AttributeMeta("external_id", ColumnType.STRING, 36, -1, -1, true, (String) null, false, false, true,
     * (Class) null)} — the CANONICAL 11-arg {@code AttributeMeta} constructor, the only one carrying the
     * {@code externalIdColumn} marker at all ({@link #buildTimestampAttributeMetaExpression}'s 9-arg call
     * reaches the earlier compatibility constructor instead, which has no such marker). {@code STRING}
     * with a fixed {@link #EXTERNAL_ID_LENGTH} (36, the canonical UUIDv7 hyphenated-string length) —
     * never {@link ColumnType#defaultLength()}'s 255, the column is always exactly 36 characters, never
     * more or less. {@code notNull} is {@code true} (the schema's real, final constraint — {@code
     * externalIdColumn} is exactly the marker that lets {@code CrudExecutor}'s shared {@code notNull}
     * pre-check skip this column at INSERT time despite that, since the value is generated, not caller-
     * supplied — see {@code AttributeMeta#externalIdColumn}'s own Javadoc), never a reference, and
     * {@code createdAtColumn}/{@code updatedAtColumn} are both {@code false} (mutually exclusive with
     * {@code externalIdColumn} by construction, {@code AttributeMeta}'s own compact constructor check).
     */
    @NotNull
    private KekropExpression buildExternalIdAttributeMetaExpression() {
        return new NewExpressionBuilder()
                .withType(ATTRIBUTE_META_TYPE)
                .withArgument(
                        new StringLiteralExpressionBuilder()
                                .withValue(EXTERNAL_ID_ATTRIBUTE_NAME)
                                .build())
                .withArgument(
                        new EnumLiteralExpressionBuilder()
                                .withEnumType(KEKROP_TYPE_ENUM_TYPE)
                                .withEnumConstantName(ColumnType.STRING.name())
                                .build())
                .withArgument(
                        new IntLiteralExpressionBuilder().withValue(EXTERNAL_ID_LENGTH).build())
                .withArgument(new IntLiteralExpressionBuilder().withValue(-1).build())
                .withArgument(new IntLiteralExpressionBuilder().withValue(-1).build())
                .withArgument(new BooleanLiteralExpressionBuilder().withValue(true).build())
                // (String) null — same load-bearing cast as buildAttributeMetaExpression's own
                // referenceTableExpression: a bare null literal would report java.lang.Object and
                // mismatch
                // AttributeMeta's real constructor descriptor (ExpressionTypes.descriptorOf).
                .withArgument(
                        new CastExpressionBuilder()
                                .withType(STRING_TYPE)
                                .withExpression(new NullExpressionBuilder().build())
                                .build())
                .withArgument(
                        new BooleanLiteralExpressionBuilder()
                                .withValue(false)
                                .build()) // createdAtColumn
                .withArgument(
                        new BooleanLiteralExpressionBuilder()
                                .withValue(false)
                                .build()) // updatedAtColumn
                .withArgument(
                        new BooleanLiteralExpressionBuilder()
                                .withValue(true)
                                .build()) // externalIdColumn
                // (Class) null — same load-bearing cast as buildEnumClassExpression's own non-ENUM
                // arm;
                // external_id is never enum-typed.
                .withArgument(
                        new CastExpressionBuilder()
                                .withType(CLASS_TYPE)
                                .withExpression(new NullExpressionBuilder().build())
                                .build())
                .build();
    }

    /**
     * Bakes the framework-owned {@code version} attribute: {@code new AttributeMeta("version",
     * ColumnType.LONG, -1, -1, -1, false, (String) null)} — {@code LONG} has {@code ParameterKind.NONE}
     * (no length/precision/scale), {@code notNull} is {@code false} UNIFORMLY ({@code
     * DATABASE-HANDLER-VERSION-3}), and it is never a reference. Joins {@link
     * #buildAttributeMetaListExpression}'s baked list unconditionally, for every entity, with no backing
     * Java field and no {@code @Attribute} — there is deliberately no annotation for this column.
     */
    @NotNull
    private KekropExpression buildVersionAttributeMetaExpression() {
        return new NewExpressionBuilder()
                .withType(ATTRIBUTE_META_TYPE)
                .withArgument(
                        new StringLiteralExpressionBuilder()
                                .withValue(VERSION_ATTRIBUTE_NAME)
                                .build())
                .withArgument(
                        new EnumLiteralExpressionBuilder()
                                .withEnumType(KEKROP_TYPE_ENUM_TYPE)
                                .withEnumConstantName(ColumnType.LONG.name())
                                .build())
                .withArgument(new IntLiteralExpressionBuilder().withValue(-1).build())
                .withArgument(new IntLiteralExpressionBuilder().withValue(-1).build())
                .withArgument(new IntLiteralExpressionBuilder().withValue(-1).build())
                .withArgument(new BooleanLiteralExpressionBuilder().withValue(false).build())
                // (String) null — same load-bearing cast as buildAttributeMetaExpression's own
                // referenceTableExpression: a bare null literal would report java.lang.Object and
                // mismatch
                // AttributeMeta's real constructor descriptor (ExpressionTypes.descriptorOf).
                .withArgument(
                        new CastExpressionBuilder()
                                .withType(STRING_TYPE)
                                .withExpression(new NullExpressionBuilder().build())
                                .build())
                .build();
    }

    /**
     * Bakes one {@code new AttributeMeta(name, type, length, precision, scale, notNull, referenceTable,
     * enumClass)} — framework defaults resolved for an applicable-but-unspecified {@code length}/{@code
     * precision}/{@code scale}, {@code referenceTable} resolved to the target's logical table
     * name when this attribute is a reference (the target is guaranteed to carry {@code @Table}, since
     * codegen is reached only with zero violations), {@code enumClass} a class literal off the
     * attribute's own declared field type for a {@code ColumnType.ENUM} attribute (no
     * separate annotation member, the field's own type IS the enum class) and {@code (Class) null}
     * otherwise. {@code enumClass} was filled here from the moment {@code ColumnType.ENUM} existed (item 12), before the read/write codegen did: the startup validation scan
     * reads registered metadata, not generated code, so the carrier had to be
     * correct the moment {@code ENUM} existed, independent of when the codegen itself landed.
     * has since removed temporary fail-fast and wired the real read/write codegen (see {@link
     * #buildJdbcReadCall}/{@link #buildJdbcEnumReadCall}), so this carrier and the codegen now agree.
     */
    @NotNull
    private KekropExpression buildAttributeMetaExpression(
            @NotNull Context ctx, @NotNull AttributeInfo info) {
        ColumnType type = info.logicalType();
        int length =
                type.parameterKind() == ColumnType.ParameterKind.LENGTH
                        ? (info.length() == -1 ? type.defaultLength() : info.length())
                        : -1;
        int precision =
                type.parameterKind() == ColumnType.ParameterKind.PRECISION_SCALE
                        ? (info.precision() == -1 ? type.defaultPrecision() : info.precision())
                        : -1;
        int scale =
                type.parameterKind() == ColumnType.ParameterKind.PRECISION_SCALE
                        ? (info.scale() == -1 ? type.defaultScale() : info.scale())
                        : -1;

        KekropExpression referenceTableExpression =
                info.referencesTargetQName() == null
                        // (String) null — the cast reports the CAST's target descriptor
                        // (java.lang.String), matching
                        // AttributeMeta's real constructor descriptor exactly; a bare null literal
                        // would report
                        // java.lang.Object and produce a NoSuchMethodError at runtime
                        // (ExpressionTypes.descriptorOf).
                        ? new CastExpressionBuilder()
                                .withType(STRING_TYPE)
                                .withExpression(new NullExpressionBuilder().build())
                                .build()
                        : new StringLiteralExpressionBuilder()
                                .withValue(
                                        resolveReferencedTableName(
                                                ctx, info.referencesTargetQName()))
                                .build();

        KekropExpression enumClassExpression = buildEnumClassExpression(type, info.field());

        NewExpressionBuilder attributeMeta =
                new NewExpressionBuilder()
                        .withType(ATTRIBUTE_META_TYPE)
                        .withArgument(
                                new StringLiteralExpressionBuilder()
                                        .withValue(info.logicalName())
                                        .build())
                        .withArgument(
                                new EnumLiteralExpressionBuilder()
                                        .withEnumType(KEKROP_TYPE_ENUM_TYPE)
                                        .withEnumConstantName(type.name())
                                        .build())
                        .withArgument(new IntLiteralExpressionBuilder().withValue(length).build())
                        .withArgument(
                                new IntLiteralExpressionBuilder().withValue(precision).build())
                        .withArgument(new IntLiteralExpressionBuilder().withValue(scale).build())
                        .withArgument(
                                new BooleanLiteralExpressionBuilder()
                                        .withValue(info.notNull())
                                        .build())
                        .withArgument(referenceTableExpression)
                        .withArgument(enumClassExpression);
        // Only a declared collation widens the constructor call, so an attribute without one bakes
        // exactly the bytecode it always did (DATABASE-ANNOTATION-5).
        if (info.collation() != null) {
            attributeMeta.withArgument(
                    new StringLiteralExpressionBuilder().withValue(info.collation()).build());
        }
        return attributeMeta.build();
    }

    /**
     * The {@code enumClass} constructor argument for one attribute's baked {@code AttributeMeta}:
     * a class literal off {@code field}'s own declared type when {@code type} is
     * {@link ColumnType#ENUM} — no separate annotation member, the field's own declared type IS the
     * enum class — or {@code (Class) null} for every other logical type, the same load-bearing-cast
     * shape {@link #buildAttributeMetaExpression}'s own {@code referenceTableExpression} uses (a bare
     * null literal would report {@code java.lang.Object} and mismatch {@code AttributeMeta}'s real
     * constructor descriptor, {@code ExpressionTypes.descriptorOf}). Package-private (not {@code
     * private}): kept directly unit-testable, though since the ENUM branch is also reachable
     * through the ordinary {@link #handle} codegen path (via {@link #buildJdbcReadCall}/{@link
     * #buildJdbcEnumReadCall}) for any entity genuinely declaring {@code ColumnType.ENUM},
     * entity-declared or {@code @TableSuperclass}-donor-declared alike.
     */
    @NotNull
    static KekropExpression buildEnumClassExpression(
            @NotNull ColumnType type, @NotNull KekropField field) {
        return type == ColumnType.ENUM
                ? new ClassLiteralExpressionBuilder().withType(field.getType()).build()
                : new CastExpressionBuilder()
                        .withType(CLASS_TYPE)
                        .withExpression(new NullExpressionBuilder().build())
                        .build();
    }

    /** The referenced entity's resolved logical table name, read via the read-only {@link Context#neighbor(String)}. */
    @NotNull
    private static String resolveReferencedTableName(
            @NotNull Context ctx, @NotNull String targetQName) {
        KekropClass<?> referenced = ctx.neighbor(targetQName);
        // Guaranteed non-null: validateReferences already confirmed the target carries @Table, and
        // codegen is reached only once every violation-free check (including that one) has passed.
        KekropAnnotation referencedTable =
                Objects.requireNonNull(referenced.getAnnotationMap().get(TABLE_TYPE));
        return tableLogicalName(targetQName, referencedTable);
    }

    /**
     * {@code Arrays.asList(new IndexMeta[]{...})} — one resolved {@code IndexMeta} per DISTINCT
     * {@code @Index} definition, the UNION of {@code donorChainIndexInfos} (every
     * ancestor donor's own {@link TableSuperclass#indexes}, already resolved and already validated at
     * each donor's own build) and {@code table}'s own {@code indexes} entries, DEDUPLICATED by {@link
     * IndexInfo}'s definitional equality (columns, unique, where — {@code @Index} carries no name,
     * via {@link LinkedHashSet}: a subclass re-declaring an index its donor chain already
     * contributes collapses to exactly one entry, never two, while insertion order is preserved (donor
     * chain first, then this entity's own — the same "chain's contribution, then its own" order {@link
     * #buildAttributeMetaListExpression} already establishes for attributes), plus
     * the implicit framework-owned unique index on {@code external_id}, appended LAST, iff {@code
     * externalIdFlag} is set — never a candidate for the dedup above, since {@code external_id} is a
     * reserved column name a user {@code @Index} can never legally name while the flag is on (the
     * reserved-name ban, {@link #checkReservedTimestampName}).
     */
    @NotNull
    private KekropExpression buildIndexMetaListExpression(
            @NotNull KekropAnnotation table,
            @NotNull List<IndexInfo> donorChainIndexInfos,
            boolean externalIdFlag) {
        LinkedHashSet<IndexInfo> mergedIndexInfos = new LinkedHashSet<>(donorChainIndexInfos);
        mergedIndexInfos.addAll(resolveIndexInfos(table));
        if (mergedIndexInfos.isEmpty() && !externalIdFlag) {
            return arraysAsListCall(sizedEmptyArray(INDEX_META_TYPE));
        }
        NewArrayExpressionBuilder arrayBuilder =
                new NewArrayExpressionBuilder().withType(INDEX_META_TYPE);
        for (IndexInfo info : mergedIndexInfos) {
            arrayBuilder.withInitializer(buildIndexMetaExpression(info));
        }
        if (externalIdFlag) {
            arrayBuilder.withInitializer(buildIndexMetaExpression(IndexInfo.externalId()));
        }
        return arraysAsListCall(arrayBuilder.build());
    }

    /** Bakes one {@code new IndexMeta(columns, unique, where, method, operatorClass, nullsNotDistinct)} from an already-resolved {@link IndexInfo}. */
    @NotNull
    private KekropExpression buildIndexMetaExpression(@NotNull IndexInfo info) {
        NewArrayExpressionBuilder columnsArrayBuilder =
                new NewArrayExpressionBuilder().withType(STRING_TYPE);
        for (String column : info.columns()) {
            columnsArrayBuilder.withInitializer(
                    new StringLiteralExpressionBuilder().withValue(column).build());
        }
        KekropExpression columnsArray =
                info.columns().isEmpty()
                        ? sizedEmptyArray(STRING_TYPE)
                        : columnsArrayBuilder.build();

        return new NewExpressionBuilder()
                .withType(INDEX_META_TYPE)
                .withArgument(arraysAsListCall(columnsArray))
                .withArgument(
                        new BooleanLiteralExpressionBuilder().withValue(info.unique()).build())
                .withArgument(new StringLiteralExpressionBuilder().withValue(info.where()).build())
                .withArgument(
                        new EnumLiteralExpressionBuilder()
                                .withEnumType(INDEX_METHOD_TYPE)
                                .withEnumConstantName(info.method().name())
                                .build())
                .withArgument(
                        new EnumLiteralExpressionBuilder()
                                .withEnumType(GIN_OPERATOR_CLASS_TYPE)
                                .withEnumConstantName(info.operatorClass().name())
                                .build())
                .withArgument(
                        new BooleanLiteralExpressionBuilder()
                                .withValue(info.nullsNotDistinct())
                                .build())
                .build();
    }

    /** {@code new elementType[0]} — the sized-empty-array form (an empty initializer list is not legal). */
    @NotNull
    private static KekropExpression sizedEmptyArray(@NotNull KekropComplexType elementType) {
        return new NewArrayExpressionBuilder()
                .withType(elementType)
                .withDimension(new IntLiteralExpressionBuilder().withValue(0).build())
                .build();
    }

    /**
     * {@code GeneratedSupport.listOf(arrayExpression)} — never a direct {@code Arrays.asList(...)} call;
     * see {@code GeneratedSupport}'s own Javadoc for why a generated body routes through this indirection
     * instead of calling {@code java.util.Arrays} directly. The parameter type is always the erased
     * {@code Object[]} (matching {@code listOf}'s real compiled signature exactly, per {@code
     * ExternalMethodInvocationExpression}'s own descriptor rule: it is built from the DECLARED parameter
     * types, not the argument's actual type), so passing a more specific array type (e.g. {@code
     * AttributeMeta[]}) here is safe — reference arrays are covariant, and the JVM verifier accepts the
     * narrower array wherever the wider one is expected.
     */
    @NotNull
    private static KekropExpression arraysAsListCall(@NotNull KekropExpression arrayExpression) {
        return new ExternalMethodInvocationExpressionBuilder()
                .withTarget(null)
                .withOwnerType(GENERATED_SUPPORT_TYPE)
                .withMethodName("listOf")
                .withReturnType(LIST_RETURN_TYPE)
                .withParameterType(OBJECT_ARRAY_TYPE)
                .withArgument(arrayExpression)
                .build();
    }

    /**
     * {@code GeneratedSupport.mapOf(new String[]{fieldName, ...}, new String[]{logicalName, ...})} — the
     * Java-field-name → column-name map {@code EntityRegistry.registerFieldNames(...)} needs.
     * The special sort key {@code "id"} is never emitted here — it is never
     * a Java field of the entity in the first place ({@code kekropIdField} is a separate, handler-owned
     * synthetic field, never an {@code AttributeInfo}), so the registry contract ("id" never a member of
     * this map, {@code EntityRegistry.registerFieldNames} Javadoc) holds without any explicit filtering.
     * <p>
     * <b>.</b> The map is built from the same list {@code TableMeta} is baked: the
     * {@code @TableSuperclass} donor chain's attributes first (top-down), then the entity's own, so a
     * {@code where(...)} or sort on an inherited attribute resolves and the map cannot drift from
     * {@code TableMeta}. A donor-owned {@link AttributeInfo} is safe here because only its field NAME and
     * logical name are read, both plain strings; the generated code never touches the donor's field. Java
     * field names are unique across the visible chain ({@link #collectDonorChainAttributeInfos} rejects a
     * duplicate), so no key collides.
     */
    @NotNull
    private KekropExpression buildFieldNamesMapExpression(
            @NotNull List<AttributeInfo> donorChainAttributeInfos,
            @NotNull List<AttributeInfo> ownAttributeInfos) {
        List<AttributeInfo> attributeInfos = new ArrayList<>(donorChainAttributeInfos);
        attributeInfos.addAll(ownAttributeInfos);
        NewArrayExpressionBuilder keysArrayBuilder =
                new NewArrayExpressionBuilder().withType(STRING_TYPE);
        NewArrayExpressionBuilder valuesArrayBuilder =
                new NewArrayExpressionBuilder().withType(STRING_TYPE);
        for (AttributeInfo info : attributeInfos) {
            keysArrayBuilder.withInitializer(
                    new StringLiteralExpressionBuilder().withValue(info.field().getName()).build());
            valuesArrayBuilder.withInitializer(
                    new StringLiteralExpressionBuilder().withValue(info.logicalName()).build());
        }
        KekropExpression keysArray =
                attributeInfos.isEmpty() ? sizedEmptyArray(STRING_TYPE) : keysArrayBuilder.build();
        KekropExpression valuesArray =
                attributeInfos.isEmpty()
                        ? sizedEmptyArray(STRING_TYPE)
                        : valuesArrayBuilder.build();

        return new ExternalMethodInvocationExpressionBuilder()
                .withTarget(null)
                .withOwnerType(GENERATED_SUPPORT_TYPE)
                .withMethodName("mapOf")
                .withReturnType(MAP_RETURN_TYPE)
                .withParameterType(STRING_ARRAY_TYPE)
                .withParameterType(STRING_ARRAY_TYPE)
                .withArgument(keysArray)
                .withArgument(valuesArray)
                .build();
    }

    /**
     * Generates this entity's own {@code <Entity>KekropRegistrar} (one registrar class
     * PER ENTITY, replacing the earlier single class accumulated across every entity this handler
     * instance processed in the run). Same package as the entity — the exact naming/placement
     * convention {@link #generateEntityAccessShell}'s {@code <Entity>KekropAccess} shell already
     * follows, deliberately not a second convention: {@code com.app.user.User} gets {@code
     * com.app.user.UserKekropRegistrar}.
     * <p>
     * <p>One registrar per entity: {@code DATABASE-HANDLER-REGISTRAR-4}.
     * <p>
     * The generated class implements {@code KekropEntityRegistrar} (SPI, {@code
     * kekrop-database-core}), carries a PUBLIC no-arg constructor (required — {@code ServiceLoader}
     * instantiates every discovered provider through it), and its {@code registerAll} is a PUBLIC
     * INSTANCE method (not {@code static}, unlike the earlier single-registrar shape) registering
     * EXACTLY ONE entity: the same three {@code EntityRegistry.register}/{@code registerAccess}/{@code
     * registerFieldNames} calls the old accumulated body used per entity, unchanged in
     * shape — only the surrounding class/method are now per-entity rather than accumulated.
     * <p>
     * <p>The {@code Class} argument: {@code DATABASE-HANDLER-REGISTRAR-3}.
     */
    private void generateEntityRegistrar(
            @NotNull Context ctx,
            @NotNull KekropComplexType entityType,
            @NotNull KekropComplexType shellType,
            @NotNull KekropExpression tableMetaExpression,
            @NotNull List<AttributeInfo> donorChainAttributeInfos,
            @NotNull List<AttributeInfo> attributeInfos) {
        String entityQName = entityType.getName();
        String registrarQName =
                packageOf(entityQName).isEmpty()
                        ? simpleNameOf(entityQName) + "KekropRegistrar"
                        : packageOf(entityQName)
                                + "."
                                + simpleNameOf(entityQName)
                                + "KekropRegistrar";

        KekropPlainClassBuilder registrarBuilder = ctx.createClass(registrarQName);
        registrarBuilder.withInterface(KEKROP_ENTITY_REGISTRAR_TYPE);
        KekropPlainClass registrarSnapshot = registrarBuilder.build();

        registrarBuilder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(registrarSnapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build());

        List<KekropStatement> statements = new ArrayList<>();

        statements.add(
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(null)
                        .withOwnerType(ENTITY_REGISTRY_TYPE)
                        .withMethodName("register")
                        .withReturnType(VOID_RETURN_TYPE)
                        .withParameterType(CLASS_TYPE)
                        .withParameterType(TABLE_META_TYPE)
                        .withArgument(
                                new ClassLiteralExpressionBuilder().withType(entityType).build())
                        .withArgument(tableMetaExpression)
                        .build());

        statements.add(
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(null)
                        .withOwnerType(ENTITY_REGISTRY_TYPE)
                        .withMethodName("registerAccess")
                        .withReturnType(VOID_RETURN_TYPE)
                        .withParameterType(CLASS_TYPE)
                        .withParameterType(ENTITY_ACCESS_TYPE)
                        .withArgument(
                                new ClassLiteralExpressionBuilder().withType(entityType).build())
                        .withArgument(new NewExpressionBuilder().withType(shellType).build())
                        .build());

        statements.add(
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(null)
                        .withOwnerType(ENTITY_REGISTRY_TYPE)
                        .withMethodName("registerFieldNames")
                        .withReturnType(VOID_RETURN_TYPE)
                        .withParameterType(CLASS_TYPE)
                        .withParameterType(MAP_TYPE)
                        .withArgument(
                                new ClassLiteralExpressionBuilder().withType(entityType).build())
                        .withArgument(
                                buildFieldNamesMapExpression(
                                        donorChainAttributeInfos, attributeInfos))
                        .build());

        KekropPlainMethodBuilder registerAllBuilder =
                new KekropPlainMethodBuilder("registerAll", VOID_RETURN_TYPE)
                        .withOwnClass(registrarSnapshot)
                        .withAccessLevel(AccessLevel.PUBLIC);
        for (KekropStatement statement : statements) {
            registerAllBuilder.withStatement(statement);
        }
        registrarBuilder.withMethod(registerAllBuilder.build());
    }
}
