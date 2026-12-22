package org.kekrop.database.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.Attribute;
import org.kekrop.database.BeforeDelete;
import org.kekrop.database.BeforeInsert;
import org.kekrop.database.BeforeUpdate;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;
import org.kekrop.engine.Context;
import org.kekrop.engine.EngineException;
import org.kekrop.engine.MethodTrigger;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.KekropAnnotationBuilder;
import org.kekrop.model.ast.annotation.enumconstant.KekropEnumConstantRefBuilder;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.KekropClassBuilder;
import org.kekrop.model.ast.class_.annotation.KekropAnnotationClassBuilder;
import org.kekrop.model.ast.class_.enum_.KekropEnum;
import org.kekrop.model.ast.class_.enum_.KekropEnumBuilder;
import org.kekrop.model.ast.class_.enum_.KekropEnumConstantBuilder;
import org.kekrop.model.ast.class_.interface_.KekropInterface;
import org.kekrop.model.ast.class_.interface_.KekropInterfaceBuilder;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.class_.record.KekropRecordBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.cast.CastExpressionBuilder;
import org.kekrop.model.ast.expression.literal.class_.ClassLiteralExpression;
import org.kekrop.model.ast.expression.literal.null_.NullExpressionBuilder;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.method.constructor.KekropConstructorBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.superconstructorinvocation.SuperConstructorInvocationBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;
import org.kekrop.model.collection.list.KekropGenericList;

/**
 * Behavioral contract oracle for {@link TableHandler} (skeleton + mapping-glue codegen),
 * driven through a hand-built {@link Context} backed by <b>real</b> model instances (no mocking of AST /
 * builders, per the project testing contract) — mirrors {@code LoggableHandlerTest}'s style.
 * <p>
 * {@link FixtureContext#editClass} memoizes a real builder off {@link KekropClass#createBuilder}
 * (precedent: {@code LoggableHandlerTest}'s {@code SingleClassContext}) and {@link
 * FixtureContext#createClass(String)} registers a real, per-instance {@link KekropPlainClassBuilder} —
 * both needed since codegen requests them on every violation-free entity. {@link
 * FixtureContext#editNeighbor(String)} still throws {@link UnsupportedOperationException}
 * unconditionally: {@link TableHandler} never edits a neighbor, only reads one ({@link
 * Context#neighbor(String)}), so every test below still asserts that half of the change-tracking
 * invariant. Every fixture entity built through {@link #entity} carries a public no-arg constructor
 * (real compiled bytecode always has one unless another constructor is declared) — required so the
 * no-arg-constructor validation never spuriously fires on these hand-built models.
 */
class TableHandlerTest {

    private static final KekropComplexType TABLE_TYPE =
            new KekropComplexTypeBuilder().withQName(Table.class.getName()).build();
    private static final KekropComplexType ATTRIBUTE_TYPE =
            new KekropComplexTypeBuilder().withQName(Attribute.class.getName()).build();
    private static final KekropComplexType BEFORE_INSERT_TYPE =
            new KekropComplexTypeBuilder().withQName(BeforeInsert.class.getName()).build();
    private static final KekropComplexType BEFORE_UPDATE_TYPE =
            new KekropComplexTypeBuilder().withQName(BeforeUpdate.class.getName()).build();
    private static final KekropComplexType BEFORE_DELETE_TYPE =
            new KekropComplexTypeBuilder().withQName(BeforeDelete.class.getName()).build();
    private static final KekropComplexType INDEX_TYPE =
            new KekropComplexTypeBuilder().withQName(Index.class.getName()).build();
    private static final KekropComplexType DB_TYPE_ENUM_TYPE =
            new KekropComplexTypeBuilder().withQName(ColumnType.class.getName()).build();
    private static final KekropComplexType STRING_TYPE =
            new KekropComplexTypeBuilder().withQName("java.lang.String").build();
    private static final KekropComplexType CLASS_TYPE =
            new KekropComplexTypeBuilder().withQName("java.lang.Class").build();
    private static final KekropComplexType LONG_TYPE =
            new KekropComplexTypeBuilder().withQName("java.lang.Long").build();
    private static final KekropComplexType DECIMAL_TYPE =
            new KekropComplexTypeBuilder().withQName("java.math.BigDecimal").build();
    private static final KekropComplexType KEKROP_ENTITY_TYPE =
            new KekropComplexTypeBuilder().withQName(KekropEntity.class.getName()).build();
    private static final KekropSimpleType INT_PRIMITIVE_TYPE =
            new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
    private static final KekropSimpleType BOOLEAN_PRIMITIVE_TYPE =
            new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.BOOLEAN).build();
    private static final KekropSimpleType VOID_TYPE =
            new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.VOID).build();

    @Test
    @DisplayName("handle() does not throw for a fully valid entity")
    void validEntityPassesWithoutThrowing() {
        KekropAnnotation attribute = attributeAnnotationBuilder(ColumnType.STRING).build();
        KekropPlainClass entity =
                entityImplementingKekropEntity(
                        "com.example.ValidEntity",
                        tableAnnotation(),
                        attributeField("name", STRING_TYPE, attribute));

        assertThatCode(() -> new TableHandler().handle(new FixtureContext(entity)))
                .as(
                        "a fully valid entity must not raise a validation error, and (by construction of "
                                + "FixtureContext) must never call editClass()/editNeighbor()")
                .doesNotThrowAnyException();
    }

    // --- ColumnType.ENUM validation ----------------------------------

    // Pins DATABASE-HANDLER-ENUM-1.
    @Test
    @DisplayName(
            "handle() accepts a valid ColumnType.ENUM attribute whose field type resolves to a real "
                    + "enum neighbor with every constant fitting the declared length")
    void acceptsValidEnumAttribute() {
        KekropComplexType statusType =
                new KekropComplexTypeBuilder().withQName("com.example.Status").build();
        KekropEnum statusEnum =
                new KekropEnumBuilder("com.example.Status")
                        .withEnumConstant(
                                new KekropEnumConstantBuilder().withName("ACTIVE").build())
                        .withEnumConstant(
                                new KekropEnumConstantBuilder().withName("INACTIVE").build())
                        .build();
        KekropAnnotation attribute =
                attributeAnnotationBuilder(ColumnType.ENUM)
                        .withParameter("length", INT_PRIMITIVE_TYPE, 10)
                        .build();
        KekropPlainClass entity =
                entityImplementingKekropEntity(
                        "com.example.ValidEnumEntity",
                        tableAnnotation(),
                        attributeField("status", statusType, attribute));

        FixtureContext ctx = new FixtureContext(entity, Map.of("com.example.Status", statusEnum));

        assertThatCode(() -> new TableHandler().handle(ctx)).doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-ENUM-1.
    @Test
    @DisplayName(
            "handle() rejects a ColumnType.ENUM attribute whose field type resolves to a real class "
                    + "that is NOT an enum — verified against the resolved class's own ACC_ENUM flag, never "
                    + "trusted off the field's declared type")
    void rejectsEnumAttributeWhoseFieldTypeIsNotAnEnum() {
        KekropComplexType notAnEnumType =
                new KekropComplexTypeBuilder().withQName("com.example.NotAnEnum").build();
        KekropPlainClass notAnEnum =
                new KekropPlainClassBuilder().withQName("com.example.NotAnEnum").build();
        KekropAnnotation attribute = attributeAnnotationBuilder(ColumnType.ENUM).build();
        KekropPlainClass entity =
                entityImplementingKekropEntity(
                        "com.example.BadEnumTypeEntity",
                        tableAnnotation(),
                        attributeField("status", notAnEnumType, attribute));

        FixtureContext ctx = new FixtureContext(entity, Map.of("com.example.NotAnEnum", notAnEnum));

        assertThatThrownBy(() -> new TableHandler().handle(ctx))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.BadEnumTypeEntity")
                .hasMessageContaining("field 'status'")
                .hasMessageContaining("is not an enum");
    }

    // Pins DATABASE-HANDLER-ENUM-2.
    @Test
    @DisplayName(
            "handle() addresses a ColumnType.ENUM attribute whose field type is not a resolvable "
                    + "compiled class of this build, rather than letting a raw EngineException escape")
    void rejectsEnumAttributeWhoseFieldTypeIsUnresolvable() {
        KekropComplexType ghostType =
                new KekropComplexTypeBuilder().withQName("com.example.GhostEnum").build();
        KekropAnnotation attribute = attributeAnnotationBuilder(ColumnType.ENUM).build();
        KekropPlainClass entity =
                entityImplementingKekropEntity(
                        "com.example.GhostEnumEntity",
                        tableAnnotation(),
                        attributeField("status", ghostType, attribute));

        // FixtureContext's default (no-neighbors) constructor: "com.example.GhostEnum" is never
        // registered,
        // exactly like the analogous 'references' case below.
        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("field 'status'")
                .hasMessageContaining("not a resolvable compiled class");
    }

    // Pins DATABASE-HANDLER-ENUM-3.
    @Test
    @DisplayName(
            "handle() rejects a ColumnType.ENUM constant whose name() does not fit the declared "
                    + "length, naming the entity, attribute, offending constant and both lengths")
    void rejectsEnumConstantLongerThanDeclaredLength() {
        KekropComplexType statusType =
                new KekropComplexTypeBuilder().withQName("com.example.WideStatus").build();
        KekropEnum statusEnum =
                new KekropEnumBuilder("com.example.WideStatus")
                        .withEnumConstant(new KekropEnumConstantBuilder().withName("OK").build())
                        .withEnumConstant(
                                new KekropEnumConstantBuilder()
                                        .withName("REALLY_LONG_CONSTANT_NAME")
                                        .build())
                        .build();
        KekropAnnotation attribute =
                attributeAnnotationBuilder(ColumnType.ENUM)
                        .withParameter("length", INT_PRIMITIVE_TYPE, 10)
                        .build();
        KekropPlainClass entity =
                entityImplementingKekropEntity(
                        "com.example.TooLongConstantEntity",
                        tableAnnotation(),
                        attributeField("status", statusType, attribute));

        FixtureContext ctx =
                new FixtureContext(entity, Map.of("com.example.WideStatus", statusEnum));

        assertThatThrownBy(() -> new TableHandler().handle(ctx))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.TooLongConstantEntity")
                .hasMessageContaining("field 'status'")
                .hasMessageContaining("length=10")
                .hasMessageContaining("REALLY_LONG_CONSTANT_NAME")
                .hasMessageContaining("length 25");
    }

    // Pins DATABASE-HANDLER-VALIDATION-1.
    @Test
    @DisplayName("handle() rejects a primitive-typed entity attribute field")
    void rejectsPrimitiveAttributeField() {
        KekropAnnotation attribute = attributeAnnotationBuilder(ColumnType.INT).build();
        KekropPlainClass entity =
                entity(
                        "com.example.PrimitiveEntity",
                        tableAnnotation(),
                        attributeField("count", INT_PRIMITIVE_TYPE, attribute));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.PrimitiveEntity")
                .hasMessageContaining("field 'count'")
                .hasMessageContaining("primitive Java type 'int'");
    }

    // Pins DATABASE-HANDLER-VALIDATION-6.
    @Test
    @DisplayName(
            "handle() addresses an @Attribute.type() constant unknown to this build's ColumnType "
                    + "(an api/handler version skew) and continues the sweep across the rest of the entity")
    void rejectsUnrecognizedAttributeTypeConstant() {
        KekropAnnotation futureTypeAttribute =
                new KekropAnnotationBuilder(ATTRIBUTE_TYPE)
                        .withParameter(
                                "type",
                                DB_TYPE_ENUM_TYPE,
                                new KekropEnumConstantRefBuilder()
                                        .withEnumType(DB_TYPE_ENUM_TYPE)
                                        .withConstantName("SOME_FUTURE_TYPE")
                                        .build())
                        .build();
        // A second, independent violation on a different field of the SAME entity, proving the
        // sweep
        // continues past the caught IllegalArgumentException instead of aborting mid-entity.
        KekropAnnotation primitiveAttribute = attributeAnnotationBuilder(ColumnType.INT).build();
        KekropPlainClass entity =
                entityImplementingKekropEntity(
                        "com.example.FutureTypeEntity",
                        tableAnnotation(),
                        attributeField("weird", STRING_TYPE, futureTypeAttribute),
                        attributeField("count", INT_PRIMITIVE_TYPE, primitiveAttribute));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.FutureTypeEntity")
                .hasMessageContaining("2 violation(s)")
                .hasMessageContaining("field 'weird'")
                .hasMessageContaining("unrecognized @Attribute.type() constant 'SOME_FUTURE_TYPE'")
                .hasMessageContaining("field 'count'");
    }

    // Pins DATABASE-HANDLER-VALIDATION-5.
    @Test
    @DisplayName("handle() rejects a length parameter on a type whose ParameterKind is NONE")
    void rejectsInapplicableLengthParameter() {
        KekropAnnotation attribute =
                attributeAnnotationBuilder(ColumnType.INT)
                        .withParameter("length", INT_PRIMITIVE_TYPE, 10)
                        .build();
        KekropPlainClass entity =
                entity(
                        "com.example.BadLengthEntity",
                        tableAnnotation(),
                        attributeField("count", LONG_TYPE, attribute));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.BadLengthEntity")
                .hasMessageContaining("field 'count'")
                .hasMessageContaining("length=10")
                .hasMessageContaining("ParameterKind.NONE");
    }

    // Pins DATABASE-HANDLER-VALIDATION-5.
    @Test
    @DisplayName(
            "handle() rejects a precision/scale parameter on a type whose ParameterKind is NONE")
    void rejectsInapplicablePrecisionScaleParameter() {
        KekropAnnotation attribute =
                attributeAnnotationBuilder(ColumnType.INT)
                        .withParameter("precision", INT_PRIMITIVE_TYPE, 5)
                        .withParameter("scale", INT_PRIMITIVE_TYPE, 2)
                        .build();
        KekropPlainClass entity =
                entity(
                        "com.example.BadPrecisionScaleEntity",
                        tableAnnotation(),
                        attributeField("count", LONG_TYPE, attribute));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.BadPrecisionScaleEntity")
                .hasMessageContaining("field 'count'")
                .hasMessageContaining("declares precision/scale")
                .hasMessageContaining("ParameterKind.NONE");
    }

    // Pins DATABASE-HANDLER-VALIDATION-5.
    @Test
    @DisplayName(
            "handle() rejects a precision/scale parameter on a type whose ParameterKind is LENGTH")
    void rejectsPrecisionScaleOnLengthKindType() {
        KekropAnnotation attribute =
                attributeAnnotationBuilder(ColumnType.STRING)
                        .withParameter("precision", INT_PRIMITIVE_TYPE, 5)
                        .withParameter("scale", INT_PRIMITIVE_TYPE, 2)
                        .build();
        KekropPlainClass entity =
                entity(
                        "com.example.BadStringPrecisionEntity",
                        tableAnnotation(),
                        attributeField("name", STRING_TYPE, attribute));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.BadStringPrecisionEntity")
                .hasMessageContaining("field 'name'")
                .hasMessageContaining("declares precision/scale")
                .hasMessageContaining("only accepts 'length'")
                .hasMessageContaining("ParameterKind.LENGTH");
    }

    // Pins DATABASE-HANDLER-VALIDATION-5.
    @Test
    @DisplayName(
            "handle() rejects a length parameter on a type whose ParameterKind is PRECISION_SCALE")
    void rejectsLengthOnPrecisionScaleKindType() {
        KekropAnnotation attribute =
                attributeAnnotationBuilder(ColumnType.DECIMAL)
                        .withParameter("length", INT_PRIMITIVE_TYPE, 10)
                        .build();
        KekropPlainClass entity =
                entity(
                        "com.example.BadDecimalLengthEntity",
                        tableAnnotation(),
                        attributeField("amount", DECIMAL_TYPE, attribute));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.BadDecimalLengthEntity")
                .hasMessageContaining("field 'amount'")
                .hasMessageContaining("length=10")
                .hasMessageContaining("only accepts 'precision'/'scale'")
                .hasMessageContaining("ParameterKind.PRECISION_SCALE");
    }

    // --- ColumnType.JSONB validation ---------------------------------

    // Pins DATABASE-TYPE-15, DATABASE-HANDLER-VALIDATION-18.
    @Test
    @DisplayName("handle() accepts a ColumnType.JSONB attribute on a String field")
    void acceptsJsonbAttributeOnStringField() {
        KekropAnnotation attribute = attributeAnnotationBuilder(ColumnType.JSONB).build();
        KekropPlainClass entity =
                entityImplementingKekropEntity(
                        "com.example.ValidJsonbEntity",
                        tableAnnotation(),
                        attributeField("document", STRING_TYPE, attribute));

        assertThatCode(() -> new TableHandler().handle(new FixtureContext(entity)))
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-VALIDATION-18, DATABASE-HANDLER-VALIDATION-17, DATABASE-TYPE-13.
    @Test
    @DisplayName(
            "handle() rejects a ColumnType.JSONB attribute on a non-String field, addressed by class, "
                    + "field, logical type and the expected String")
    void rejectsJsonbAttributeOnNonStringField() {
        KekropAnnotation attribute = attributeAnnotationBuilder(ColumnType.JSONB).build();
        KekropPlainClass entity =
                entityImplementingKekropEntity(
                        "com.example.JsonbOnLongEntity",
                        tableAnnotation(),
                        attributeField("document", LONG_TYPE, attribute));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.JsonbOnLongEntity")
                .hasMessageContaining("field 'document'")
                .hasMessageContaining("JSONB")
                .hasMessageContaining("String");
    }

    // Pins DATABASE-HANDLER-VALIDATION-18, DATABASE-HANDLER-VALIDATION-5, DATABASE-TYPE-3.
    @Test
    @DisplayName(
            "handle() rejects a length parameter on a ColumnType.JSONB attribute (ParameterKind.NONE)")
    void rejectsLengthOnJsonbAttribute() {
        KekropAnnotation attribute =
                attributeAnnotationBuilder(ColumnType.JSONB)
                        .withParameter("length", INT_PRIMITIVE_TYPE, 10)
                        .build();
        KekropPlainClass entity =
                entityImplementingKekropEntity(
                        "com.example.JsonbLengthEntity",
                        tableAnnotation(),
                        attributeField("document", STRING_TYPE, attribute));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.JsonbLengthEntity")
                .hasMessageContaining("field 'document'")
                .hasMessageContaining("length=10")
                .hasMessageContaining("ParameterKind.NONE");
    }

    // Pins DATABASE-HANDLER-VALIDATION-18, DATABASE-HANDLER-REPORTING-2.
    @Test
    @DisplayName(
            "handle() reports the JSONB field-type violation in the same pass as another violation")
    void reportsJsonbFieldTypeViolationTogetherWithOthers() {
        KekropAnnotation jsonb = attributeAnnotationBuilder(ColumnType.JSONB).build();
        KekropAnnotation primitive = attributeAnnotationBuilder(ColumnType.INT).build();
        KekropPlainClass entity =
                entityImplementingKekropEntity(
                        "com.example.JsonbMixedEntity",
                        tableAnnotation(),
                        attributeField("document", LONG_TYPE, jsonb),
                        attributeField("count", INT_PRIMITIVE_TYPE, primitive));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("2 violation(s)")
                .hasMessageContaining("field 'document'")
                .hasMessageContaining("field 'count'");
    }

    // Pins DATABASE-HANDLER-VALIDATION-17.
    @Test
    @DisplayName(
            "handle() still performs no field-type check for a non-JSONB type: a STRING attribute on a "
                    + "Long field is not a build-time diagnostic")
    void nonJsonbTypesStillSkipFieldTypeCheck() {
        KekropAnnotation attribute = attributeAnnotationBuilder(ColumnType.STRING).build();
        KekropPlainClass entity =
                entityImplementingKekropEntity(
                        "com.example.StringOnLongEntity",
                        tableAnnotation(),
                        attributeField("name", LONG_TYPE, attribute));

        assertThatCode(() -> new TableHandler().handle(new FixtureContext(entity)))
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-VALIDATION-8.
    @Test
    @DisplayName(
            "handle() treats an explicit references = void.class as 'not a reference' — no neighbor "
                    + "lookup happens")
    void explicitVoidReferencesIsNotTreatedAsAReference() {
        KekropAnnotation attribute =
                attributeAnnotationBuilder(ColumnType.STRING)
                        .withParameter("references", CLASS_TYPE, VOID_TYPE)
                        .build();
        KekropPlainClass entity =
                entityImplementingKekropEntity(
                        "com.example.ExplicitVoidReferenceEntity",
                        tableAnnotation(),
                        attributeField("name", STRING_TYPE, attribute));

        // FixtureContext's default (no-neighbors) constructor: if 'references = void.class' were
        // (incorrectly) treated as a real reference, ctx.neighbor(...) would be called and throw.
        assertThatCode(() -> new TableHandler().handle(new FixtureContext(entity)))
                .as(
                        "an explicit references = void.class, redundant with the default, is not a reference")
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-VALIDATION-3, DATABASE-HANDLER-NAMING-1.
    @Test
    @DisplayName("handle() rejects an attribute whose logical name resolves to 'id'")
    void rejectsAttributeNamedId() {
        // A field literally called 'identifier', explicitly renamed to the reserved logical name
        // 'id'.
        KekropAnnotation attribute =
                attributeAnnotationBuilder(ColumnType.LONG)
                        .withParameter("name", STRING_TYPE, "id")
                        .build();
        KekropPlainClass entity =
                entity(
                        "com.example.IdEntity",
                        tableAnnotation(),
                        attributeField("identifier", LONG_TYPE, attribute));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.IdEntity")
                .hasMessageContaining("field 'identifier'")
                .hasMessageContaining("logical attribute name 'id'");
    }

    // Pins DATABASE-HANDLER-VALIDATION-4.
    @Test
    @DisplayName(
            "handle() rejects an attribute explicitly named 'version' (via @Attribute.name()), "
                    + "symmetric to the 'id' guard above")
    void rejectsAttributeExplicitlyNamedVersion() {
        // A field literally called 'revision', explicitly renamed to the reserved logical name
        // 'version'.
        KekropAnnotation attribute =
                attributeAnnotationBuilder(ColumnType.LONG)
                        .withParameter("name", STRING_TYPE, "version")
                        .build();
        KekropPlainClass entity =
                entity(
                        "com.example.ExplicitVersionEntity",
                        tableAnnotation(),
                        attributeField("revision", LONG_TYPE, attribute));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.ExplicitVersionEntity")
                .hasMessageContaining("field 'revision'")
                .hasMessageContaining("logical attribute name 'version'");
    }

    // Pins DATABASE-HANDLER-VALIDATION-4, DATABASE-HANDLER-NAMING-1.
    @Test
    @DisplayName(
            "handle() rejects an attribute whose logical name IMPLICITLY resolves to 'version' — a "
                    + "field simply named 'version' with no explicit @Attribute.name() (naming default)")
    void rejectsAttributeImplicitlyNamedVersion() {
        // 'version' is a single word, so the snake_case default leaves it unchanged — no explicit
        // @Attribute.name() needed to collide with the reserved logical name.
        KekropAnnotation attribute = attributeAnnotationBuilder(ColumnType.LONG).build();
        KekropPlainClass entity =
                entity(
                        "com.example.ImplicitVersionEntity",
                        tableAnnotation(),
                        attributeField("version", LONG_TYPE, attribute));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.ImplicitVersionEntity")
                .hasMessageContaining("field 'version'")
                .hasMessageContaining("logical attribute name 'version'");
    }

    // --- created_at/updated_at — reserved ONLY while the matching flag is on ------

    // Pins DATABASE-HANDLER-TIMESTAMP-7.
    @Test
    @DisplayName(
            "handle() rejects an attribute whose logical name resolves to 'created_at' WHILE "
                    + "@Table(createdAt = true) — conditional on the flag, unlike the unconditional 'version' guard")
    void rejectsAttributeNamedCreatedAtWhenCreatedAtFlagIsOn() {
        KekropAnnotation attribute = attributeAnnotationBuilder(ColumnType.TIMESTAMP).build();
        KekropPlainClass entity =
                entity(
                        "com.example.CreatedAtFlagOnEntity",
                        tableAnnotationWithTimestamps(true, false),
                        attributeField("createdAt", STRING_TYPE, attribute));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.CreatedAtFlagOnEntity")
                .hasMessageContaining("field 'createdAt'")
                .hasMessageContaining("logical attribute name 'created_at'")
                .hasMessageContaining("@Table(createdAt = true)");
    }

    // Pins DATABASE-HANDLER-TIMESTAMP-7.
    @Test
    @DisplayName(
            "handle() rejects an attribute whose logical name resolves to 'updated_at' WHILE "
                    + "@Table(updatedAt = true) — conditional on the flag, unlike the unconditional 'version' guard")
    void rejectsAttributeNamedUpdatedAtWhenUpdatedAtFlagIsOn() {
        KekropAnnotation attribute = attributeAnnotationBuilder(ColumnType.TIMESTAMP).build();
        KekropPlainClass entity =
                entity(
                        "com.example.UpdatedAtFlagOnEntity",
                        tableAnnotationWithTimestamps(false, true),
                        attributeField("updatedAt", STRING_TYPE, attribute));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.UpdatedAtFlagOnEntity")
                .hasMessageContaining("field 'updatedAt'")
                .hasMessageContaining("logical attribute name 'updated_at'")
                .hasMessageContaining("@Table(updatedAt = true)");
    }

    // Pins DATABASE-HANDLER-TIMESTAMP-7.
    @Test
    @DisplayName(
            "handle() rejects an attribute EXPLICITLY named 'created_at' (via @Attribute.name()) "
                    + "while @Table(createdAt = true), symmetric to the field-name-default case above")
    void rejectsAttributeExplicitlyNamedCreatedAtWhenFlagIsOn() {
        KekropAnnotation attribute =
                attributeAnnotationBuilder(ColumnType.TIMESTAMP)
                        .withParameter("name", STRING_TYPE, "created_at")
                        .build();
        KekropPlainClass entity =
                entity(
                        "com.example.ExplicitCreatedAtEntity",
                        tableAnnotationWithTimestamps(true, false),
                        attributeField("stampedAt", STRING_TYPE, attribute));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.ExplicitCreatedAtEntity")
                .hasMessageContaining("field 'stampedAt'")
                .hasMessageContaining("logical attribute name 'created_at'");
    }

    // Pins DATABASE-HANDLER-TIMESTAMP-7.
    @Test
    @DisplayName(
            "handle() rejects an attribute EXPLICITLY named 'updated_at' (via "
                    + "@Attribute.name()) while @Table(updatedAt = true) — symmetric to the explicit created_at "
                    + "case above; the prior tests only ever exercised the explicit-name shape for created_at, "
                    + "never for updated_at")
    void rejectsAttributeExplicitlyNamedUpdatedAtWhenFlagIsOn() {
        KekropAnnotation attribute =
                attributeAnnotationBuilder(ColumnType.TIMESTAMP)
                        .withParameter("name", STRING_TYPE, "updated_at")
                        .build();
        KekropPlainClass entity =
                entity(
                        "com.example.ExplicitUpdatedAtEntity",
                        tableAnnotationWithTimestamps(false, true),
                        attributeField("stampedAt", STRING_TYPE, attribute));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.ExplicitUpdatedAtEntity")
                .hasMessageContaining("field 'stampedAt'")
                .hasMessageContaining("logical attribute name 'updated_at'");
    }

    // Pins DATABASE-HANDLER-TIMESTAMP-7.
    @Test
    @DisplayName(
            "handle() ALLOWS an attribute named 'created_at' while @Table(createdAt = false) (the "
                    + "default) — the kekrop-database-e2e AuditedItem sample entity's own hand-stamped column is "
                    + "exactly this shape, and it must stay legal")
    void allowsAttributeNamedCreatedAtWhenCreatedAtFlagIsOff() {
        KekropAnnotation attribute = attributeAnnotationBuilder(ColumnType.TIMESTAMP).build();
        KekropPlainClass entity =
                entityImplementingKekropEntity(
                        "com.example.LegalCreatedAtEntity",
                        tableAnnotation(),
                        attributeField("createdAt", STRING_TYPE, attribute));

        assertThatCode(() -> new TableHandler().handle(new FixtureContext(entity)))
                .as("createdAt = false (the default) leaves the 'created_at' name unreserved")
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-TIMESTAMP-7.
    @Test
    @DisplayName(
            "handle() ALLOWS an attribute named 'updated_at' while @Table(updatedAt = false) (the "
                    + "default) — symmetric to the createdAt case above")
    void allowsAttributeNamedUpdatedAtWhenUpdatedAtFlagIsOff() {
        KekropAnnotation attribute = attributeAnnotationBuilder(ColumnType.TIMESTAMP).build();
        KekropPlainClass entity =
                entityImplementingKekropEntity(
                        "com.example.LegalUpdatedAtEntity",
                        tableAnnotation(),
                        attributeField("updatedAt", STRING_TYPE, attribute));

        assertThatCode(() -> new TableHandler().handle(new FixtureContext(entity)))
                .as("updatedAt = false (the default) leaves the 'updated_at' name unreserved")
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-VALIDATION-13.
    @Test
    @DisplayName(
            "handle() rejects a user-declared field named 'kekropCreatedAt' — the reserved implicit "
                    + "created_at backing field, reserved for EVERY @Table entity unconditionally "
                    + "(regardless of the createdAt flag — this is the member-name collision check, not the "
                    + "logical-attribute-name check above)")
    void rejectsReservedCreatedAtFieldNameCollision() {
        KekropClassField collidingField =
                new KekropClassFieldBuilder()
                        .withName("kekropCreatedAt")
                        .withAccessLevel(AccessLevel.PRIVATE)
                        .withType(STRING_TYPE)
                        .build();
        KekropPlainClass entity =
                entityImplementingKekropEntity(
                        "com.example.CreatedAtFieldCollisionEntity",
                        tableAnnotation(),
                        collidingField);

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("field 'kekropCreatedAt'")
                .hasMessageContaining(
                        "collides with a reserved kekrop-prefixed generated member name");
    }

    // Pins DATABASE-HANDLER-VALIDATION-13.
    @Test
    @DisplayName(
            "handle() rejects a user-declared field named 'kekropUpdatedAt' — the reserved implicit "
                    + "updated_at backing field")
    void rejectsReservedUpdatedAtFieldNameCollision() {
        KekropClassField collidingField =
                new KekropClassFieldBuilder()
                        .withName("kekropUpdatedAt")
                        .withAccessLevel(AccessLevel.PRIVATE)
                        .withType(STRING_TYPE)
                        .build();
        KekropPlainClass entity =
                entityImplementingKekropEntity(
                        "com.example.UpdatedAtFieldCollisionEntity",
                        tableAnnotation(),
                        collidingField);

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("field 'kekropUpdatedAt'")
                .hasMessageContaining(
                        "collides with a reserved kekrop-prefixed generated member name");
    }

    // Pins DATABASE-HANDLER-VALIDATION-13.
    @Test
    @DisplayName(
            "handle() rejects a user-declared plain method named 'kekropWriteCreatedAt' — the "
                    + "reserved implicit created_at write accessor")
    void rejectsReservedWriteCreatedAtMethodNameCollision() {
        KekropPlainClass entity =
                entityWithHooks(
                        "com.example.WriteCreatedAtMethodCollisionEntity",
                        ownerSnapshot ->
                                new KekropPlainMethodBuilder(
                                                "kekropWriteCreatedAt",
                                                new KekropReturnTypeBuilder(VOID_TYPE).build())
                                        .withOwnClass(ownerSnapshot)
                                        .withAccessLevel(AccessLevel.PACKAGE_PRIVATE)
                                        .build());

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("method 'kekropWriteCreatedAt'")
                .hasMessageContaining(
                        "collides with a reserved kekrop-prefixed generated member name");
    }

    // Pins DATABASE-HANDLER-VALIDATION-13.
    @Test
    @DisplayName(
            "handle() rejects a user-declared plain method named 'kekropWriteUpdatedAt' — the "
                    + "reserved implicit updated_at write accessor")
    void rejectsReservedWriteUpdatedAtMethodNameCollision() {
        KekropPlainClass entity =
                entityWithHooks(
                        "com.example.WriteUpdatedAtMethodCollisionEntity",
                        ownerSnapshot ->
                                new KekropPlainMethodBuilder(
                                                "kekropWriteUpdatedAt",
                                                new KekropReturnTypeBuilder(VOID_TYPE).build())
                                        .withOwnClass(ownerSnapshot)
                                        .withAccessLevel(AccessLevel.PACKAGE_PRIVATE)
                                        .build());

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("method 'kekropWriteUpdatedAt'")
                .hasMessageContaining(
                        "collides with a reserved kekrop-prefixed generated member name");
    }

    // --- external_id — reserved ONLY while the matching flag is on -----------------

    // Pins DATABASE-HANDLER-EXTERNALID-6.
    @Test
    @DisplayName(
            "handle() rejects an attribute whose logical name resolves to 'external_id' WHILE "
                    + "@Table(externalId = true) — conditional on the flag, same shape as the created_at/updated_at "
                    + "ban above")
    void rejectsAttributeNamedExternalIdWhenExternalIdFlagIsOn() {
        KekropAnnotation attribute = attributeAnnotationBuilder(ColumnType.STRING).build();
        KekropPlainClass entity =
                entity(
                        "com.example.ExternalIdFlagOnEntity",
                        tableAnnotationWithExternalId(true),
                        attributeField("externalId", STRING_TYPE, attribute));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.ExternalIdFlagOnEntity")
                .hasMessageContaining("field 'externalId'")
                .hasMessageContaining("logical attribute name 'external_id'")
                .hasMessageContaining("@Table(externalId = true)");
    }

    // Pins DATABASE-HANDLER-EXTERNALID-6.
    @Test
    @DisplayName(
            "handle() rejects an attribute EXPLICITLY named 'external_id' (via @Attribute.name()) "
                    + "while @Table(externalId = true), symmetric to the explicit created_at/updated_at cases above")
    void rejectsAttributeExplicitlyNamedExternalIdWhenFlagIsOn() {
        KekropAnnotation attribute =
                attributeAnnotationBuilder(ColumnType.STRING)
                        .withParameter("name", STRING_TYPE, "external_id")
                        .build();
        KekropPlainClass entity =
                entity(
                        "com.example.ExplicitExternalIdEntity",
                        tableAnnotationWithExternalId(true),
                        attributeField("publicId", STRING_TYPE, attribute));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.ExplicitExternalIdEntity")
                .hasMessageContaining("field 'publicId'")
                .hasMessageContaining("logical attribute name 'external_id'");
    }

    // Pins DATABASE-HANDLER-EXTERNALID-6.
    @Test
    @DisplayName(
            "handle() ALLOWS an attribute named 'external_id' while @Table(externalId = false) (the "
                    + "default) — mirroring the createdAt/updatedAt-off legality above")
    void allowsAttributeNamedExternalIdWhenExternalIdFlagIsOff() {
        KekropAnnotation attribute = attributeAnnotationBuilder(ColumnType.STRING).build();
        KekropPlainClass entity =
                entityImplementingKekropEntity(
                        "com.example.LegalExternalIdEntity",
                        tableAnnotation(),
                        attributeField("externalId", STRING_TYPE, attribute));

        assertThatCode(() -> new TableHandler().handle(new FixtureContext(entity)))
                .as("externalId = false (the default) leaves the 'external_id' name unreserved")
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-VALIDATION-13.
    @Test
    @DisplayName(
            "handle() rejects a user-declared field named 'kekropExternalId' — the reserved implicit "
                    + "external_id backing field, reserved for EVERY @Table entity unconditionally "
                    + "(regardless of the externalId flag — this is the member-name collision check, not the "
                    + "logical-attribute-name check above)")
    void rejectsReservedExternalIdFieldNameCollision() {
        KekropClassField collidingField =
                new KekropClassFieldBuilder()
                        .withName("kekropExternalId")
                        .withAccessLevel(AccessLevel.PRIVATE)
                        .withType(STRING_TYPE)
                        .build();
        KekropPlainClass entity =
                entityImplementingKekropEntity(
                        "com.example.ExternalIdFieldCollisionEntity",
                        tableAnnotation(),
                        collidingField);

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("field 'kekropExternalId'")
                .hasMessageContaining(
                        "collides with a reserved kekrop-prefixed generated member name");
    }

    // Pins DATABASE-HANDLER-VALIDATION-13.
    @Test
    @DisplayName(
            "handle() rejects a user-declared plain method named 'kekropWriteExternalId' — the "
                    + "reserved implicit external_id write accessor")
    void rejectsReservedWriteExternalIdMethodNameCollision() {
        KekropPlainClass entity =
                entityWithHooks(
                        "com.example.WriteExternalIdMethodCollisionEntity",
                        ownerSnapshot ->
                                new KekropPlainMethodBuilder(
                                                "kekropWriteExternalId",
                                                new KekropReturnTypeBuilder(VOID_TYPE).build())
                                        .withOwnClass(ownerSnapshot)
                                        .withAccessLevel(AccessLevel.PACKAGE_PRIVATE)
                                        .build());

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("method 'kekropWriteExternalId'")
                .hasMessageContaining(
                        "collides with a reserved kekrop-prefixed generated member name");
    }

    // Pins DATABASE-HANDLER-VALIDATION-7.
    @Test
    @DisplayName("handle() rejects 'references' on a non-LONG attribute")
    void rejectsReferencesOnNonLongAttribute() {
        KekropAnnotation attribute =
                attributeAnnotationBuilder(ColumnType.STRING)
                        .withParameter(
                                "references",
                                CLASS_TYPE,
                                new KekropComplexTypeBuilder()
                                        .withQName("com.example.Owner")
                                        .build())
                        .build();
        KekropPlainClass owner = entity("com.example.Owner", tableAnnotation());
        KekropPlainClass entity =
                entity(
                        "com.example.BadReferenceEntity",
                        tableAnnotation(),
                        attributeField("ownerRef", STRING_TYPE, attribute));

        FixtureContext ctx = new FixtureContext(entity, Map.of("com.example.Owner", owner));

        assertThatThrownBy(() -> new TableHandler().handle(ctx))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.BadReferenceEntity")
                .hasMessageContaining("field 'ownerRef'")
                .hasMessageContaining("not LONG");
    }

    // Pins DATABASE-HANDLER-VALIDATION-7.
    @Test
    @DisplayName("handle() rejects 'references' targeting a class that carries no @Table")
    void rejectsReferencesTargetingNonTableClass() {
        KekropAnnotation attribute =
                attributeAnnotationBuilder(ColumnType.LONG)
                        .withParameter(
                                "references",
                                CLASS_TYPE,
                                new KekropComplexTypeBuilder()
                                        .withQName("com.example.PlainOwner")
                                        .build())
                        .build();
        // A neighbor that exists but is NOT annotated @Table.
        KekropPlainClass plainOwner =
                new KekropPlainClassBuilder().withQName("com.example.PlainOwner").build();
        KekropPlainClass entity =
                entity(
                        "com.example.BadTargetEntity",
                        tableAnnotation(),
                        attributeField("ownerRef", LONG_TYPE, attribute));

        FixtureContext ctx =
                new FixtureContext(entity, Map.of("com.example.PlainOwner", plainOwner));

        assertThatThrownBy(() -> new TableHandler().handle(ctx))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.BadTargetEntity")
                .hasMessageContaining("field 'ownerRef'")
                .hasMessageContaining("carries no @Table annotation");
    }

    // Pins DATABASE-HANDLER-VALIDATION-7.
    @Test
    @DisplayName(
            "handle() addresses a 'references' target absent from the compiled-output folder "
                    + "(e.g. a JDK/dependency class) and continues the sweep, rather than letting a raw "
                    + "EngineException escape")
    void rejectsReferencesTargetingAClassAbsentFromCompiledOutput() {
        KekropAnnotation referenceAttribute =
                attributeAnnotationBuilder(ColumnType.LONG)
                        .withParameter(
                                "references",
                                CLASS_TYPE,
                                new KekropComplexTypeBuilder()
                                        .withQName("java.lang.String")
                                        .build())
                        .build();
        // A second, independent violation on a different field of the SAME entity, proving the
        // sweep
        // continues past the caught EngineException instead of aborting mid-entity.
        KekropAnnotation primitiveAttribute = attributeAnnotationBuilder(ColumnType.INT).build();
        KekropPlainClass entity =
                entityImplementingKekropEntity(
                        "com.example.GhostReferenceEntity",
                        tableAnnotation(),
                        attributeField("ownerRef", LONG_TYPE, referenceAttribute),
                        attributeField("count", INT_PRIMITIVE_TYPE, primitiveAttribute));

        // FixtureContext's default (no-neighbors) constructor: "java.lang.String" is never
        // registered,
        // exactly like a JDK class is never a compiled entity of this build, so ctx.neighbor(...)
        // throws
        // EngineException — which TableHandler must catch and turn into an addressed violation.
        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.GhostReferenceEntity")
                .hasMessageContaining("2 violation(s)")
                .hasMessageContaining("field 'ownerRef'")
                .hasMessageContaining("not a compiled @Table entity of this build")
                .hasMessageContaining("field 'count'");
    }

    // Pins DATABASE-HANDLER-VALIDATION-7.
    @Test
    @DisplayName(
            "handle() accepts a valid 'references' attribute targeting a real @Table neighbor "
                    + "(read-only: the neighbor is never edited)")
    void acceptsValidReferenceToATableNeighbor() {
        KekropAnnotation attribute =
                attributeAnnotationBuilder(ColumnType.LONG)
                        .withParameter(
                                "references",
                                CLASS_TYPE,
                                new KekropComplexTypeBuilder()
                                        .withQName("com.example.Owner")
                                        .build())
                        .build();
        KekropPlainClass owner = entity("com.example.Owner", tableAnnotation());
        KekropPlainClass entity =
                entityImplementingKekropEntity(
                        "com.example.GoodReferenceEntity",
                        tableAnnotation(),
                        attributeField("ownerRef", LONG_TYPE, attribute));

        FixtureContext ctx = new FixtureContext(entity, Map.of("com.example.Owner", owner));

        assertThatCode(() -> new TableHandler().handle(ctx)).doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-VALIDATION-9.
    @Test
    @DisplayName("handle() rejects an @Index.columns entry that names no declared @Attribute")
    void rejectsIndexColumnNamingNoAttribute() {
        KekropAnnotation attribute = attributeAnnotationBuilder(ColumnType.STRING).build();
        KekropAnnotation index =
                new KekropAnnotationBuilder(INDEX_TYPE)
                        .withParameter(
                                "columns", STRING_TYPE, KekropGenericList.of("name", "ghost"))
                        .build();
        KekropPlainClass entity =
                entity(
                        "com.example.BadIndexEntity",
                        tableAnnotationWithIndexes(index),
                        attributeField("name", STRING_TYPE, attribute));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.BadIndexEntity")
                .hasMessageContaining("@Index column 'ghost'")
                .hasMessageContaining(
                        "matches no @Attribute visible in this entity's @TableSuperclass chain")
                // the valid column 'name' must NOT be reported.
                .satisfies(exception ->
                        assertThat(exception.getMessage())
                                .as("only the truly missing column is reported")
                                .doesNotContain("@Index column 'name'"));
    }

    // Pins DATABASE-HANDLER-VALIDATION-9.
    @Test
    @DisplayName(
            "handle() accepts an @Index.columns entry naming a multi-word attribute's derived "
                    + "snake_case default (naming default, no explicit @Attribute.name())")
    void acceptsIndexColumnNamingTheDerivedSnakeCaseDefault() {
        KekropAnnotation attribute = attributeAnnotationBuilder(ColumnType.TIMESTAMP).build();
        KekropAnnotation index =
                new KekropAnnotationBuilder(INDEX_TYPE)
                        .withParameter("columns", STRING_TYPE, KekropGenericList.of("order_date"))
                        .build();
        KekropPlainClass entity =
                entityImplementingKekropEntity(
                        "com.example.OrderEntity",
                        tableAnnotationWithIndexes(index),
                        attributeField("orderDate", LONG_TYPE, attribute));

        assertThatCode(() -> new TableHandler().handle(new FixtureContext(entity)))
                .as("'orderDate' derives to 'order_date', matching the index column")
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-NAMING-2.
    @Test
    @DisplayName("toSnakeCase derives the naming default at its documented boundaries")
    void toSnakeCaseDerivesTheNamingDefaultAtItsBoundaries() {
        // Single word: unchanged.
        assertThat(TableHandler.toSnakeCase("id")).isEqualTo("id");
        assertThat(TableHandler.toSnakeCase("name")).isEqualTo("name");
        // Two words (the ordinary camelCase case).
        assertThat(TableHandler.toSnakeCase("orderDate")).isEqualTo("order_date");
        // Consecutive capitals (an acronym), splitting only at the acronym's end.
        assertThat(TableHandler.toSnakeCase("userID")).isEqualTo("user_id");
        assertThat(TableHandler.toSnakeCase("URLPath")).isEqualTo("url_path");
        // A digit does not itself trigger a split, but a capital right after one still does.
        assertThat(TableHandler.toSnakeCase("order2Date")).isEqualTo("order2_date");
    }

    // Pins DATABASE-HANDLER-REPORTING-1, DATABASE-HANDLER-REPORTING-2.
    @Test
    @DisplayName(
            "handle() reports EVERY violation on the entity in ONE exception (complete per entity)")
    void reportsAllViolationsInOneException() {
        // Two independent violations on two different fields of the SAME entity.
        KekropAnnotation primitiveAttribute = attributeAnnotationBuilder(ColumnType.INT).build();
        KekropAnnotation idAttribute =
                attributeAnnotationBuilder(ColumnType.LONG)
                        .withParameter("name", STRING_TYPE, "id")
                        .build();
        KekropPlainClass entity =
                entityImplementingKekropEntity(
                        "com.example.MultiViolationEntity",
                        tableAnnotation(),
                        attributeField("count", INT_PRIMITIVE_TYPE, primitiveAttribute),
                        attributeField("identifier", LONG_TYPE, idAttribute));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("2 violation(s)")
                .hasMessageContaining("field 'count'")
                .hasMessageContaining("field 'identifier'");
    }

    @Test
    @DisplayName("handle() accepts an entity that declares zero @Attribute fields")
    void handleAcceptsEntityWithNoAttributeFields() {
        KekropPlainClass entity =
                entityImplementingKekropEntity("com.example.NoAttributesEntity", tableAnnotation());

        assertThatCode(() -> new TableHandler().handle(new FixtureContext(entity)))
                .as("a @Table entity with no @Attribute-annotated fields carries no violation")
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-REPORTING-2.
    @Test
    @DisplayName(
            "handle() reports violations spanning BOTH an attribute AND an index in ONE exception")
    void handleReportsViolationsSpanningAttributesAndIndexesInOneReport() {
        KekropAnnotation primitiveAttribute = attributeAnnotationBuilder(ColumnType.INT).build();
        KekropAnnotation index =
                new KekropAnnotationBuilder(INDEX_TYPE)
                        .withParameter("columns", STRING_TYPE, KekropGenericList.of("ghost"))
                        .build();
        KekropPlainClass entity =
                entityImplementingKekropEntity(
                        "com.example.MixedViolationEntity",
                        tableAnnotationWithIndexes(index),
                        attributeField("count", INT_PRIMITIVE_TYPE, primitiveAttribute));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("2 violation(s)")
                .hasMessageContaining("field 'count'")
                .hasMessageContaining("primitive Java type 'int'")
                .hasMessageContaining("@Index column 'ghost'")
                .hasMessageContaining(
                        "matches no @Attribute visible in this entity's @TableSuperclass chain");
    }

    // Pins DATABASE-HANDLER-VALIDATION-9.
    @Test
    @DisplayName(
            "handle() accepts an @Index.columns entry naming an explicit @Attribute.name() override "
                    + "(not the field's own derived snake_case default)")
    void handleAcceptsIndexColumnNamingAnExplicitAttributeNameOverride() {
        KekropAnnotation attribute =
                attributeAnnotationBuilder(ColumnType.STRING)
                        .withParameter("name", STRING_TYPE, "login")
                        .build();
        KekropAnnotation index =
                new KekropAnnotationBuilder(INDEX_TYPE)
                        .withParameter("columns", STRING_TYPE, KekropGenericList.of("login"))
                        .build();
        // The Java field's own name derives to a DIFFERENT snake_case default ("user_name"); only
        // the
        // explicit override ("login") is the logical name the index must match.
        KekropPlainClass entity =
                entityImplementingKekropEntity(
                        "com.example.ExplicitNameIndexEntity",
                        tableAnnotationWithIndexes(index),
                        attributeField("userName", STRING_TYPE, attribute));

        assertThatCode(() -> new TableHandler().handle(new FixtureContext(entity)))
                .as(
                        "the index column matches the explicit @Attribute.name() override, not the derived default")
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-NAMING-2.
    @Test
    @DisplayName(
            "toSnakeCase at additional boundaries: single-char field, already-snake_cased name, "
                    + "a trailing digit")
    void toSnakeCaseHandlesAdditionalBoundaries() {
        // Single-character field names (both cases are legal Java identifiers).
        assertThat(TableHandler.toSnakeCase("a")).isEqualTo("a");
        assertThat(TableHandler.toSnakeCase("A")).isEqualTo("a");
        // Already snake_cased: no uppercase letters, so it passes through completely unchanged.
        assertThat(TableHandler.toSnakeCase("already_snake_case")).isEqualTo("already_snake_case");
        // A trailing digit, with no capital following it, never triggers a split.
        assertThat(TableHandler.toSnakeCase("value2")).isEqualTo("value2");
        // A three-letter leading acronym with no trailing lowercase word: one split, at the
        // acronym's
        // start only.
        assertThat(TableHandler.toSnakeCase("IOError")).isEqualTo("io_error");
    }

    // Pins DATABASE-HANDLER-VALIDATION-16.
    @Test
    @DisplayName("handle() ignores an unrelated annotation also carried by the @Table class")
    void handleDoesNotConfuseATableClassCarryingAnUnrelatedAnnotation() {
        KekropComplexType otherAnnotationType =
                new KekropComplexTypeBuilder().withQName("com.example.SomeOtherAnnotation").build();
        KekropAnnotation otherAnnotation = new KekropAnnotationBuilder(otherAnnotationType).build();
        KekropAnnotation attribute = attributeAnnotationBuilder(ColumnType.STRING).build();
        KekropPlainClassBuilder multiAnnotatedBuilder =
                new KekropPlainClassBuilder()
                        .withQName("com.example.MultiAnnotatedEntity")
                        .withAnnotation(tableAnnotation())
                        .withAnnotation(otherAnnotation)
                        .withInterface(KEKROP_ENTITY_TYPE)
                        .withField(attributeField("name", STRING_TYPE, attribute));
        KekropPlainClass entity = withNoArgConstructor(multiAnnotatedBuilder);

        assertThatCode(() -> new TableHandler().handle(new FixtureContext(entity)))
                .as("an unrelated co-located annotation must not confuse @Table lookup/validation")
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-VALIDATION-15.
    @Test
    @DisplayName(
            "handle() addresses a malformed @Attribute.length() stored as a non-Integer value, rather "
                    + "than letting a raw ClassCastException escape")
    void handleAddressesAMalformedLengthParameterStoredAsNonInteger() {
        KekropAnnotation attribute =
                attributeAnnotationBuilder(ColumnType.STRING)
                        .withParameter("length", STRING_TYPE, "oops")
                        .build();
        KekropPlainClass entity =
                entity(
                        "com.example.MalformedLengthEntity",
                        tableAnnotation(),
                        attributeField("name", STRING_TYPE, attribute));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.MalformedLengthEntity")
                .hasMessageContaining("field 'name'")
                .hasMessageContaining("@Attribute.length() carries a stored value of type")
                .hasMessageContaining("not Integer");
    }

    // Pins DATABASE-HANDLER-VALIDATION-15, DATABASE-HANDLER-NAMING-1.
    @Test
    @DisplayName(
            "handle() addresses a malformed @Attribute.name() stored as a non-String value, rather "
                    + "than letting a raw ClassCastException escape (the one "
                    + "stored-String read in this class left as a bare cast)")
    void handleAddressesAMalformedNameParameterStoredAsNonString() {
        KekropAnnotation attribute =
                attributeAnnotationBuilder(ColumnType.STRING)
                        .withParameter("name", INT_PRIMITIVE_TYPE, 42)
                        .build();
        KekropPlainClass entity =
                entity(
                        "com.example.MalformedNameEntity",
                        tableAnnotation(),
                        attributeField("name", STRING_TYPE, attribute));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("@Attribute.name() on field 'name'")
                .hasMessageContaining("carries a stored value of type")
                .hasMessageContaining("not String");
    }

    // Pins DATABASE-HANDLER-VALIDATION-15, DATABASE-HANDLER-VALIDATION-9.
    @Test
    @DisplayName(
            "handle() addresses a malformed @Index.columns entry stored as a non-String value, rather "
                    + "than letting a raw ClassCastException escape")
    void handleAddressesAMalformedIndexColumnsEntryStoredAsNonInteger() {
        KekropAnnotation attribute = attributeAnnotationBuilder(ColumnType.STRING).build();
        KekropAnnotation index =
                new KekropAnnotationBuilder(INDEX_TYPE)
                        .withParameter("columns", INT_PRIMITIVE_TYPE, KekropGenericList.of(42))
                        .build();
        KekropPlainClass entity =
                entity(
                        "com.example.MalformedIndexColumnEntity",
                        tableAnnotationWithIndexes(index),
                        attributeField("name", STRING_TYPE, attribute));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.MalformedIndexColumnEntity")
                .hasMessageContaining("@Index columns entry")
                .hasMessageContaining("carries a stored value of type")
                .hasMessageContaining("not String");
    }

    // Pins DATABASE-HANDLER-TRACKING-1.
    @Test
    @DisplayName(
            "handle() on a violation-carrying entity never requests a builder — editClass()/"
                    + "createClass(String) are called zero times (restores the Bucket-A "
                    + "no-builder-on-the-failure-path invariant explicitly now that both methods do real work)")
    void handleOnAViolationNeverRequestsABuilder() {
        KekropAnnotation attribute = attributeAnnotationBuilder(ColumnType.INT).build();
        KekropPlainClass entity =
                entity(
                        "com.example.NoBuilderOnViolationEntity",
                        tableAnnotation(),
                        attributeField("count", INT_PRIMITIVE_TYPE, attribute));

        FixtureContext ctx = new FixtureContext(entity);
        assertThatThrownBy(() -> new TableHandler().handle(ctx))
                .isInstanceOf(KekropDatabaseException.class);

        assertThat(ctx.editClassCalls)
                .as("a violation-carrying entity must never be marked 'changed' via editClass()")
                .isZero();
        assertThat(ctx.createClassCalls)
                .as(
                        "a violation-carrying entity must never trigger createClass(String) (shell/registrar)")
                .isZero();
    }

    // Pins DATABASE-HANDLER-VALIDATION-10.
    @Test
    @DisplayName("handle() rejects two @Attribute fields resolving to the same logical/column name")
    void rejectsDuplicateLogicalAttributeName() {
        // 'userName' derives the snake_case default "user_name"; 'legacy' explicitly overrides to
        // the SAME name — both must resolve to one logical attribute, which TableHandler must
        // reject.
        KekropAnnotation userNameAttribute = attributeAnnotationBuilder(ColumnType.STRING).build();
        KekropAnnotation legacyAttribute =
                attributeAnnotationBuilder(ColumnType.STRING)
                        .withParameter("name", STRING_TYPE, "user_name")
                        .build();
        KekropPlainClass entity =
                entity(
                        "com.example.DuplicateNameEntity",
                        tableAnnotation(),
                        attributeField("userName", STRING_TYPE, userNameAttribute),
                        attributeField("legacy", STRING_TYPE, legacyAttribute));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.DuplicateNameEntity")
                .hasMessageContaining("field 'legacy'")
                .hasMessageContaining("logical attribute name 'user_name'")
                .hasMessageContaining("field 'userName'");
    }

    // Pins DATABASE-HANDLER-VALIDATION-12.
    @Test
    @DisplayName("handle() rejects a nested @Table entity class (its binary name contains '$')")
    void rejectsNestedEntityClass() {
        KekropPlainClass entity = entity("com.example.Outer$Inner", tableAnnotation());

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.Outer$Inner")
                .hasMessageContaining("is a nested class");
    }

    // Pins DATABASE-HANDLER-HIERARCHY-1, DATABASE-HANDLER-HIERARCHY-5.
    @Test
    @DisplayName(
            "handle() rejects a @Table entity that does not implement KekropEntity, directly or "
                    + "transitively")
    void rejectsEntityNotImplementingKekropEntity() {
        // Otherwise fully valid: one clean @Attribute field, a public no-arg constructor (via
        // entity(...)),
        // a top-level (non-nested) qName — the ONLY thing missing is "implements KekropEntity",
        // which
        // entity(...)'s underlying KekropPlainClassBuilder never declares for any fixture in this
        // suite.
        KekropAnnotation attribute = attributeAnnotationBuilder(ColumnType.STRING).build();
        KekropPlainClass entity =
                entity(
                        "com.example.NotAnEntity",
                        tableAnnotation(),
                        attributeField("name", STRING_TYPE, attribute));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.NotAnEntity")
                .hasMessageContaining("1 violation(s)")
                .hasMessageContaining("must implement")
                .hasMessageContaining("org.kekrop.database.KekropEntity");
    }

    // Pins DATABASE-HANDLER-REPORTING-2.
    @Test
    @DisplayName(
            "handle() reports the missing-KekropEntity violation ALONGSIDE another violation in ONE "
                    + "exception (one-report-per-entity property)")
    void reportsMissingKekropEntityViolationAlongsideAnotherViolationInOneException() {
        // A SECOND, independent violation (a final @Attribute field, 7b) on the SAME entity that
        // also does
        // not implement KekropEntity — both must arrive in the ONE thrown exception.
        KekropAnnotation attribute = attributeAnnotationBuilder(ColumnType.STRING).build();
        KekropClassField finalField =
                new KekropClassFieldBuilder()
                        .withName("name")
                        .withAccessLevel(AccessLevel.PRIVATE)
                        .withType(STRING_TYPE)
                        .withAnnotation(attribute)
                        .withModifier(KekropModifier.FINAL)
                        .build();
        KekropPlainClass entity =
                entity("com.example.NotAnEntityWithFinalField", tableAnnotation(), finalField);

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.NotAnEntityWithFinalField")
                .hasMessageContaining("2 violation(s)")
                .hasMessageContaining("field 'name'")
                .hasMessageContaining("is declared final")
                .hasMessageContaining("must implement")
                .hasMessageContaining("org.kekrop.database.KekropEntity");
    }

    // Pins DATABASE-HANDLER-HIERARCHY-2.
    @Test
    @DisplayName(
            "handle() accepts a @Table entity that implements KekropEntity transitively via its "
                    + "in-build superclass — a hop the flat-case tests never exercise")
    void acceptsEntityImplementingKekropEntityViaSuperclass() {
        KekropPlainClass base =
                new KekropPlainClassBuilder()
                        .withQName("com.example.BaseEntity")
                        .withInterface(KEKROP_ENTITY_TYPE)
                        .build();
        KekropPlainClassBuilder subBuilder =
                new KekropPlainClassBuilder()
                        .withQName("com.example.SubEntity")
                        .withAnnotation(tableAnnotation())
                        .withSuperClass(
                                new KekropComplexTypeBuilder()
                                        .withQName("com.example.BaseEntity")
                                        .build());
        KekropPlainClass entity = withNoArgConstructor(subBuilder);

        FixtureContext ctx = new FixtureContext(entity, Map.of("com.example.BaseEntity", base));

        assertThatCode(() -> new TableHandler().handle(ctx))
                .as(
                        "SubEntity satisfies KekropEntity transitively via its in-build superclass BaseEntity")
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-BAN-1.
    @Test
    @DisplayName(
            "handle() rejects a @Table entity whose IMMEDIATE superclass is itself @Table-annotated "
                    + "— inheritance mapping, deliberately out of scope")
    void rejectsATableEntityExtendingAnotherTableEntity() {
        KekropPlainClass base =
                new KekropPlainClassBuilder()
                        .withQName("com.example.TableBaseEntity")
                        .withAnnotation(tableAnnotation())
                        .withInterface(KEKROP_ENTITY_TYPE)
                        .build();
        KekropPlainClassBuilder subBuilder =
                new KekropPlainClassBuilder()
                        .withQName("com.example.TableSubEntity")
                        .withAnnotation(tableAnnotation())
                        .withSuperClass(
                                new KekropComplexTypeBuilder()
                                        .withQName("com.example.TableBaseEntity")
                                        .build());
        KekropPlainClass entity = withNoArgConstructor(subBuilder);

        FixtureContext ctx =
                new FixtureContext(entity, Map.of("com.example.TableBaseEntity", base));

        assertThatThrownBy(() -> new TableHandler().handle(ctx))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.TableSubEntity")
                .hasMessageContaining("com.example.TableBaseEntity")
                .hasMessageContaining("1 violation(s)")
                .as("addressed: names the wrong shape and what to do instead")
                .hasMessageContaining("itself a @Table entity")
                .hasMessageContaining("plain (non-@Table) superclass");
    }

    // Pins DATABASE-HANDLER-BAN-1.
    @Test
    @DisplayName(
            "handle() must reject a @Table entity whose @Table ancestor is reached "
                    + "TRANSITIVELY through a plain (non-@Table) superclass — @Table Base <- plain "
                    + "Middle <- @Table Leaf is rejected, because the ban walks the whole superclass chain and "
                    + "so also forbids the inheritance-mapping shape one hop away from the directly-extending "
                    + "case covered above")
    void rejectsATableEntityExtendingATableAncestorThroughAnIntermediatePlainSuperclass() {
        KekropPlainClass base =
                new KekropPlainClassBuilder()
                        .withQName("com.example.TransitiveTableBase")
                        .withAnnotation(tableAnnotation())
                        .withInterface(KEKROP_ENTITY_TYPE)
                        .build();
        KekropPlainClass middle =
                new KekropPlainClassBuilder()
                        .withQName("com.example.TransitivePlainMiddle")
                        .withSuperClass(
                                new KekropComplexTypeBuilder()
                                        .withQName("com.example.TransitiveTableBase")
                                        .build())
                        .build();
        KekropPlainClassBuilder leafBuilder =
                new KekropPlainClassBuilder()
                        .withQName("com.example.TransitiveTableLeaf")
                        .withAnnotation(tableAnnotation())
                        .withSuperClass(
                                new KekropComplexTypeBuilder()
                                        .withQName("com.example.TransitivePlainMiddle")
                                        .build());
        KekropPlainClass entity = withNoArgConstructor(leafBuilder);

        FixtureContext ctx =
                new FixtureContext(
                        entity,
                        Map.of(
                                "com.example.TransitiveTableBase", base,
                                "com.example.TransitivePlainMiddle", middle));

        assertThatThrownBy(() -> new TableHandler().handle(ctx))
                .as(
                        "Leaf's superclass chain (Leaf -> Middle -> Base) reaches a @Table ancestor exactly "
                                + "like the already-banned immediate case — the ban must not stop at one hop")
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.TransitiveTableLeaf")
                .hasMessageContaining("com.example.TransitiveTableBase")
                .hasMessageContaining("itself a @Table entity")
                .hasMessageContaining("plain (non-@Table) superclass");
    }

    // Pins DATABASE-HANDLER-BAN-2, DATABASE-HANDLER-FLAGS-2.
    @Test
    @DisplayName(
            "handle() accepts a @Table entity whose superclass is a PLAIN, non-@Table class (Issue "
                    + "the legal shape this ban must not reject)")
    void acceptsATableEntityExtendingAPlainNonTableSuperclass() {
        KekropPlainClass base =
                new KekropPlainClassBuilder()
                        .withQName("com.example.PlainBaseEntity")
                        .withInterface(KEKROP_ENTITY_TYPE)
                        .build();
        KekropPlainClassBuilder subBuilder =
                new KekropPlainClassBuilder()
                        .withQName("com.example.TableSubEntityWithPlainBase")
                        .withAnnotation(tableAnnotation())
                        .withSuperClass(
                                new KekropComplexTypeBuilder()
                                        .withQName("com.example.PlainBaseEntity")
                                        .build());
        KekropPlainClass entity = withNoArgConstructor(subBuilder);

        FixtureContext ctx =
                new FixtureContext(entity, Map.of("com.example.PlainBaseEntity", base));

        assertThatCode(() -> new TableHandler().handle(ctx))
                .as(
                        "a plain (non-@Table) superclass is exactly the legal shape this ban must not reject")
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-BAN-3.
    @Test
    @DisplayName(
            "handle() does not report the @Table-extends-@Table ban when the superclass is "
                    + "UNRESOLVABLE (out of this build) — 'could not prove' must never fail legal code (mirroring the tri-state posture)")
    void doesNotReportTheTableInheritanceBanWhenTheSuperclassIsUnresolvable() {
        KekropPlainClassBuilder subBuilder =
                new KekropPlainClassBuilder()
                        .withQName("com.example.TableSubEntityWithUnresolvedBase")
                        .withAnnotation(tableAnnotation())
                        .withInterface(KEKROP_ENTITY_TYPE)
                        .withSuperClass(
                                new KekropComplexTypeBuilder()
                                        .withQName("com.example.UnresolvedBase")
                                        .build());
        KekropPlainClass entity = withNoArgConstructor(subBuilder);

        // No neighbor registered for "com.example.UnresolvedBase": FixtureContext.neighbor(...)
        // throws,
        // exactly like an out-of-build ancestor in a real engine run.
        FixtureContext ctx = new FixtureContext(entity);

        assertThatCode(() -> new TableHandler().handle(ctx))
                .as(
                        "an unresolvable superclass cannot be proven @Table, so the ban must not fire on it")
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-HIERARCHY-2.
    @Test
    @DisplayName(
            "handle() accepts a @Table entity that implements KekropEntity transitively via a "
                    + "superinterface that itself extends KekropEntity (recursion through KekropInterface)")
    void acceptsEntityImplementingKekropEntityViaSuperinterfaceRecursion() {
        KekropInterface entityContract =
                new KekropInterfaceBuilder()
                        .withQName("com.example.EntityContract")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withInterface(KEKROP_ENTITY_TYPE)
                        .build();
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder()
                        .withQName("com.example.ContractImplementingEntity")
                        .withAnnotation(tableAnnotation())
                        .withInterface(
                                new KekropComplexTypeBuilder()
                                        .withQName("com.example.EntityContract")
                                        .build());
        KekropPlainClass entity = withNoArgConstructor(builder);

        FixtureContext ctx =
                new FixtureContext(entity, Map.of("com.example.EntityContract", entityContract));

        assertThatCode(() -> new TableHandler().handle(ctx))
                .as(
                        "ContractImplementingEntity satisfies KekropEntity via EntityContract, an in-build "
                                + "KekropInterface that itself extends KekropEntity")
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-HIERARCHY-2.
    @Test
    @DisplayName(
            "handle() terminates (no StackOverflowError) on a cyclic in-build interface hierarchy "
                    + "that never reaches KekropEntity, and reports exactly one 'must implement' violation — the "
                    + "'visited' guard")
    void terminatesOnACyclicInterfaceHierarchyNotReachingKekropEntity() {
        KekropComplexType cycleXType =
                new KekropComplexTypeBuilder().withQName("com.example.CycleX").build();
        KekropComplexType cycleYType =
                new KekropComplexTypeBuilder().withQName("com.example.CycleY").build();
        KekropInterface cycleX =
                new KekropInterfaceBuilder()
                        .withQName("com.example.CycleX")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withInterface(cycleYType)
                        .build();
        KekropInterface cycleY =
                new KekropInterfaceBuilder()
                        .withQName("com.example.CycleY")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withInterface(cycleXType)
                        .build();
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder()
                        .withQName("com.example.CyclicEntity")
                        .withAnnotation(tableAnnotation())
                        .withInterface(cycleXType);
        KekropPlainClass entity = withNoArgConstructor(builder);

        FixtureContext ctx =
                new FixtureContext(
                        entity, Map.of("com.example.CycleX", cycleX, "com.example.CycleY", cycleY));

        assertThatThrownBy(() -> new TableHandler().handle(ctx))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.CyclicEntity")
                .hasMessageContaining("1 violation(s)")
                .hasMessageContaining("must implement");
    }

    // Pins DATABASE-HANDLER-HIERARCHY-3, DATABASE-HANDLER-FLAGS-2.
    @Test
    @DisplayName(
            "handle() passes SILENTLY when the only path to KekropEntity would run through an "
                    + "ancestor outside this build's compiled-output folder — 'could not prove' must never fail "
                    + "legal code (tri-state posture)")
    void acceptsEntityWithAnUnresolvableSuperclass() {
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder()
                        .withQName("com.example.CrossModuleEntity")
                        .withAnnotation(tableAnnotation())
                        .withSuperClass(
                                new KekropComplexTypeBuilder()
                                        .withQName("com.example.common.BaseEntity")
                                        .build());
        KekropPlainClass entity = withNoArgConstructor(builder);

        // FixtureContext's default (no-neighbors) constructor: "com.example.common.BaseEntity" is
        // never
        // registered — exactly the multi-module scenario where the base class is compiled by a
        // DIFFERENT,
        // already-compiled module's build and is unreachable from THIS build's compiled-output
        // folder.
        // The old boolean walk reported this as "does not implement" (a false positive on legal
        // code);
        // the tri-state walk resolves it UNRESOLVED and reports nothing.
        assertThatCode(() -> new TableHandler().handle(new FixtureContext(entity)))
                .as("an unresolvable ancestor makes the walk UNRESOLVED, never a violation")
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-HIERARCHY-2.
    @Test
    @DisplayName(
            "handle() accepts a @Table entity that implements KekropEntity via a TWO-HOP "
                    + "superinterface chain (interface extends interface extends KekropEntity) — deeper than the "
                    + "one-hop recursion test above")
    void acceptsEntityImplementingKekropEntityViaTwoHopSuperinterfaceRecursion() {
        KekropInterface rootContract =
                new KekropInterfaceBuilder()
                        .withQName("com.example.RootContract")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withInterface(KEKROP_ENTITY_TYPE)
                        .build();
        KekropInterface midContract =
                new KekropInterfaceBuilder()
                        .withQName("com.example.MidContract")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withInterface(
                                new KekropComplexTypeBuilder()
                                        .withQName("com.example.RootContract")
                                        .build())
                        .build();
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder()
                        .withQName("com.example.TwoHopEntity")
                        .withAnnotation(tableAnnotation())
                        .withInterface(
                                new KekropComplexTypeBuilder()
                                        .withQName("com.example.MidContract")
                                        .build());
        KekropPlainClass entity = withNoArgConstructor(builder);

        FixtureContext ctx =
                new FixtureContext(
                        entity,
                        Map.of(
                                "com.example.RootContract",
                                rootContract,
                                "com.example.MidContract",
                                midContract));

        assertThatCode(() -> new TableHandler().handle(ctx))
                .as(
                        "TwoHopEntity satisfies KekropEntity via MidContract -> RootContract -> KekropEntity, "
                                + "two interface-recursion hops deep")
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-HIERARCHY-3.
    @Test
    @DisplayName(
            "handle() passes SILENTLY when an in-build intermediate superclass itself has an "
                    + "unresolvable ancestor — UNRESOLVED must propagate THROUGH a resolved hop, not stop at it "
                    + "(tri-state posture)")
    void unresolvedAncestorPropagatesThroughAResolvedIntermediateHop() {
        KekropPlainClass mid =
                new KekropPlainClassBuilder()
                        .withQName("com.example.MidEntity")
                        .withSuperClass(
                                new KekropComplexTypeBuilder()
                                        .withQName("com.example.common.RootBase")
                                        .build())
                        .build();
        KekropPlainClassBuilder subBuilder =
                new KekropPlainClassBuilder()
                        .withQName("com.example.SubSubEntity")
                        .withAnnotation(tableAnnotation())
                        .withSuperClass(
                                new KekropComplexTypeBuilder()
                                        .withQName("com.example.MidEntity")
                                        .build());
        KekropPlainClass entity = withNoArgConstructor(subBuilder);

        // "com.example.MidEntity" IS registered (in-build, fully resolved itself); its own
        // superclass
        // "com.example.common.RootBase" is NOT — one hop further removed than
        // acceptsEntityWithAnUnresolvableSuperclass above, proving UNRESOLVED propagates through a
        // resolved intermediate hop rather than stopping there.
        FixtureContext ctx = new FixtureContext(entity, Map.of("com.example.MidEntity", mid));

        assertThatCode(() -> new TableHandler().handle(ctx))
                .as(
                        "MidEntity resolves fine, but ITS OWN ancestor doesn't — the whole walk stays UNRESOLVED")
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-HIERARCHY-3.
    @Test
    @DisplayName(
            "handle() passes SILENTLY when one interface arm resolves cleanly to 'does not implement' "
                    + "and a SIBLING arm is unresolved — the whole walk is UNRESOLVED, not a violation (mirror of "
                    + "the IMPLEMENTS-short-circuit case)")
    void unresolvedArmAlongsideADisprovenArmKeepsTheWholeWalkUnresolved() {
        KekropInterface unrelatedContract =
                new KekropInterfaceBuilder()
                        .withQName("com.example.UnrelatedContract")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .build(); // does not extend KekropEntity — resolves cleanly to
        // DOES_NOT_IMPLEMENT
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder()
                        .withQName("com.example.DiamondMirrorEntity")
                        .withAnnotation(tableAnnotation())
                        .withInterface(
                                new KekropComplexTypeBuilder()
                                        .withQName("com.example.UnrelatedContract")
                                        .build())
                        .withInterface(
                                new KekropComplexTypeBuilder()
                                        .withQName("com.example.common.GhostContract")
                                        .build());
        KekropPlainClass entity = withNoArgConstructor(builder);

        // "com.example.UnrelatedContract" is registered and resolves DOES_NOT_IMPLEMENT;
        // "com.example.common.GhostContract" is NOT registered (out-of-build, unresolved). A buggy
        // walk
        // that treats the FIRST fully-resolved 'does not implement' arm as decisive would wrongly
        // report a
        // violation here instead of staying UNRESOLVED.
        FixtureContext ctx =
                new FixtureContext(
                        entity, Map.of("com.example.UnrelatedContract", unrelatedContract));

        assertThatCode(() -> new TableHandler().handle(ctx))
                .as(
                        "one disproven arm plus one unresolved arm must still resolve UNRESOLVED overall")
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-HIERARCHY-4, DATABASE-HANDLER-TRACKING-2.
    @Test
    @DisplayName(
            "handle() accepts and generates mapping glue for an entity proven via ONE interface arm "
                    + "even while a SIBLING arm is unresolved (out-of-build), declared FIRST — IMPLEMENTS "
                    + "short-circuits regardless of arm order")
    void implementsArmShortCircuitsAheadOfAnUnresolvedSiblingArm() {
        KekropInterface provingContract =
                new KekropInterfaceBuilder()
                        .withQName("com.example.ProvingContract")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withInterface(KEKROP_ENTITY_TYPE)
                        .build();
        KekropAnnotation attribute = attributeAnnotationBuilder(ColumnType.STRING).build();
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder()
                        .withQName("com.example.ShortCircuitEntity")
                        .withAnnotation(tableAnnotation())
                        // The unresolved arm is declared FIRST, so a buggy walk that stops at the
                        // first unresolved
                        // arm (rather than continuing the loop) would never even reach the proving
                        // interface.
                        .withInterface(
                                new KekropComplexTypeBuilder()
                                        .withQName("com.example.common.GhostContract")
                                        .build())
                        .withInterface(
                                new KekropComplexTypeBuilder()
                                        .withQName("com.example.ProvingContract")
                                        .build())
                        .withField(attributeField("name", STRING_TYPE, attribute));
        KekropPlainClass entity = withNoArgConstructor(builder);

        FixtureContext ctx =
                new FixtureContext(entity, Map.of("com.example.ProvingContract", provingContract));

        assertThatCode(() -> new TableHandler().handle(ctx))
                .as(
                        "ProvingContract proves KekropEntity; the unresolved GhostContract sibling must not "
                                + "block it")
                .doesNotThrowAnyException();
        assertThat(ctx.editClassCalls)
                .as("a zero-violation entity must reach the codegen phase and request its builder")
                .isPositive();
        assertThat(ctx.createClassCalls)
                .as(
                        "a zero-violation entity must reach codegen and create the registrar/EntityAccess shell")
                .isPositive();
    }

    // Pins DATABASE-HANDLER-HIERARCHY-2.
    @Test
    @DisplayName(
            "handle() accepts an entity proven via its SUPERCLASS chain even when a diamond-shared "
                    + "interface (implemented both directly and by the superclass) re-triggers the 'visited' guard "
                    + "along the way — mixed class+interface path")
    void acceptsEntityProvenTransitivelyThroughAMixedSuperclassAndDiamondInterfacePath() {
        KekropComplexType markerType =
                new KekropComplexTypeBuilder().withQName("com.example.Marker").build();
        KekropInterface marker =
                new KekropInterfaceBuilder()
                        .withQName("com.example.Marker")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .build(); // does not itself extend KekropEntity
        KekropPlainClass baseEntity =
                new KekropPlainClassBuilder()
                        .withQName("com.example.MixedPathBase")
                        .withInterface(KEKROP_ENTITY_TYPE)
                        .build();
        KekropPlainClass midClass =
                new KekropPlainClassBuilder()
                        .withQName("com.example.MixedPathMid")
                        .withInterface(markerType)
                        .withSuperClass(
                                new KekropComplexTypeBuilder()
                                        .withQName("com.example.MixedPathBase")
                                        .build())
                        .build();
        KekropPlainClassBuilder entityBuilder =
                new KekropPlainClassBuilder()
                        .withQName("com.example.MixedPathEntity")
                        .withAnnotation(tableAnnotation())
                        .withInterface(markerType)
                        .withSuperClass(
                                new KekropComplexTypeBuilder()
                                        .withQName("com.example.MixedPathMid")
                                        .build());
        KekropPlainClass entity = withNoArgConstructor(entityBuilder);

        FixtureContext ctx =
                new FixtureContext(
                        entity,
                        Map.of(
                                "com.example.Marker", marker,
                                "com.example.MixedPathMid", midClass,
                                "com.example.MixedPathBase", baseEntity));

        assertThatCode(() -> new TableHandler().handle(ctx))
                .as(
                        "MixedPathEntity's own Marker arm resolves DOES_NOT_IMPLEMENT, re-hits the 'visited' "
                                + "guard when MixedPathMid re-declares the SAME Marker, and the walk still succeeds "
                                + "via MixedPathMid's superclass MixedPathBase")
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-HIERARCHY-2.
    @Test
    @DisplayName(
            "handle() terminates (no StackOverflowError) on a cyclic in-build SUPERCLASS hierarchy "
                    + "that never reaches KekropEntity, and reports exactly one 'must implement' violation — the "
                    + "'visited' guard on the superclass edge (mirror of the interface-cycle test above)")
    void terminatesOnACyclicSuperclassHierarchyNotReachingKekropEntity() {
        KekropComplexType loopAType =
                new KekropComplexTypeBuilder().withQName("com.example.LoopA").build();
        KekropComplexType loopBType =
                new KekropComplexTypeBuilder().withQName("com.example.LoopB").build();
        KekropPlainClass loopA =
                new KekropPlainClassBuilder()
                        .withQName("com.example.LoopA")
                        .withSuperClass(loopBType)
                        .build();
        KekropPlainClass loopB =
                new KekropPlainClassBuilder()
                        .withQName("com.example.LoopB")
                        .withSuperClass(loopAType)
                        .build();
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder()
                        .withQName("com.example.CyclicSuperclassEntity")
                        .withAnnotation(tableAnnotation())
                        .withSuperClass(loopAType);
        KekropPlainClass entity = withNoArgConstructor(builder);

        FixtureContext ctx =
                new FixtureContext(
                        entity, Map.of("com.example.LoopA", loopA, "com.example.LoopB", loopB));

        assertThatThrownBy(() -> new TableHandler().handle(ctx))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.CyclicSuperclassEntity")
                .hasMessageContaining("1 violation(s)")
                .hasMessageContaining("must implement");
    }

    // Pins DATABASE-HANDLER-REPORTING-2.
    @Test
    @DisplayName(
            "handle() reports the missing-KekropEntity violation alongside TWO other independent "
                    + "violations, all in ONE exception (one-report-per-entity property extended to 3)")
    void reportsMissingKekropEntityViolationAlongsideTwoOtherViolationsInOneException() {
        KekropAnnotation primitiveAttribute = attributeAnnotationBuilder(ColumnType.INT).build();
        KekropClassField finalField =
                new KekropClassFieldBuilder()
                        .withName("legacyName")
                        .withAccessLevel(AccessLevel.PRIVATE)
                        .withType(STRING_TYPE)
                        .withAnnotation(attributeAnnotationBuilder(ColumnType.STRING).build())
                        .withModifier(KekropModifier.FINAL)
                        .build();
        KekropPlainClass entity =
                entity(
                        "com.example.TripleViolationEntity",
                        tableAnnotation(),
                        attributeField("count", INT_PRIMITIVE_TYPE, primitiveAttribute),
                        finalField);

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.TripleViolationEntity")
                .hasMessageContaining("3 violation(s)")
                .hasMessageContaining("field 'count'")
                .hasMessageContaining("primitive Java type 'int'")
                .hasMessageContaining("field 'legacyName'")
                .hasMessageContaining("is declared final")
                .hasMessageContaining("must implement")
                .hasMessageContaining("org.kekrop.database.KekropEntity");
    }

    // --- Entity-lifecycle hooks — discovery + every validation message --------

    @Test
    @DisplayName(
            "handle() does not throw for an entity declaring none of the three hooks — the "
                    + "zero-hook baseline (the actual 'no hidden field/method generated' claim is pinned at the "
                    + "engine-integration level, TableHandlerHookEngineIntegrationTest)")
    void entityWithNoHooksGeneratesNoHookGlue() {
        KekropAnnotation attribute = attributeAnnotationBuilder(ColumnType.STRING).build();
        KekropPlainClass entity =
                entityImplementingKekropEntity(
                        "com.example.NoHooksEntity",
                        tableAnnotation(),
                        attributeField("name", STRING_TYPE, attribute));

        assertThatCode(() -> new TableHandler().handle(new FixtureContext(entity)))
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-HOOK-1.
    @Test
    @DisplayName("handle() accepts an entity declaring all three hooks with a correct signature")
    void entityWithAllThreeValidHooksPassesWithoutThrowing() {
        KekropPlainClass entity =
                entityWithHooks(
                        "com.example.AllHooksEntity",
                        ownerSnapshot ->
                                hookMethod("onInsert", BEFORE_INSERT_TYPE, false, ownerSnapshot),
                        ownerSnapshot ->
                                hookMethod("onDelete", BEFORE_DELETE_TYPE, false, ownerSnapshot),
                        ownerSnapshot ->
                                hookMethod(
                                        "onUpdate",
                                        BEFORE_UPDATE_TYPE,
                                        false,
                                        ownerSnapshot,
                                        new KekropMethodParameterBuilder(
                                                        "old",
                                                        new KekropComplexTypeBuilder()
                                                                .withQName(
                                                                        "com.example.AllHooksEntity")
                                                                .build())
                                                .build()));

        assertThatCode(() -> new TableHandler().handle(new FixtureContext(entity)))
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-HOOK-2.
    @Test
    @DisplayName("handle() rejects @BeforeInsert declared with a parameter")
    void rejectsBeforeInsertHookWithAParameter() {
        KekropPlainClass entity =
                entityWithHooks(
                        "com.example.InsertHookWithParamEntity",
                        ownerSnapshot ->
                                hookMethod(
                                        "onInsert",
                                        BEFORE_INSERT_TYPE,
                                        false,
                                        ownerSnapshot,
                                        new KekropMethodParameterBuilder("x", STRING_TYPE)
                                                .build()));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.InsertHookWithParamEntity")
                .hasMessageContaining("method 'onInsert'")
                .hasMessageContaining("@BeforeInsert with 1 parameter(s)")
                .hasMessageContaining("must be declared with no parameters");
    }

    // Pins DATABASE-HANDLER-HOOK-2.
    @Test
    @DisplayName("handle() rejects @BeforeDelete declared with a parameter")
    void rejectsBeforeDeleteHookWithAParameter() {
        KekropPlainClass entity =
                entityWithHooks(
                        "com.example.DeleteHookWithParamEntity",
                        ownerSnapshot ->
                                hookMethod(
                                        "onDelete",
                                        BEFORE_DELETE_TYPE,
                                        false,
                                        ownerSnapshot,
                                        new KekropMethodParameterBuilder("x", STRING_TYPE)
                                                .build()));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("method 'onDelete'")
                .hasMessageContaining("@BeforeDelete with 1 parameter(s)")
                .hasMessageContaining("must be declared with no parameters");
    }

    // Pins DATABASE-HANDLER-HOOK-3.
    @Test
    @DisplayName("handle() rejects @BeforeUpdate declared with zero parameters")
    void rejectsBeforeUpdateHookWithNoParameters() {
        KekropPlainClass entity =
                entityWithHooks(
                        "com.example.UpdateHookNoParamEntity",
                        ownerSnapshot ->
                                hookMethod("onUpdate", BEFORE_UPDATE_TYPE, false, ownerSnapshot));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("method 'onUpdate'")
                .hasMessageContaining("@BeforeUpdate with 0 parameter(s)")
                .hasMessageContaining(
                        "exactly one parameter, of the declaring entity's own type "
                                + "('com.example.UpdateHookNoParamEntity')");
    }

    // Pins DATABASE-HANDLER-HOOK-3.
    @Test
    @DisplayName("handle() rejects @BeforeUpdate declared with two parameters")
    void rejectsBeforeUpdateHookWithTwoParameters() {
        KekropComplexType entityType =
                new KekropComplexTypeBuilder()
                        .withQName("com.example.UpdateHookTwoParamEntity")
                        .build();
        KekropPlainClass entity =
                entityWithHooks(
                        "com.example.UpdateHookTwoParamEntity",
                        ownerSnapshot ->
                                hookMethod(
                                        "onUpdate",
                                        BEFORE_UPDATE_TYPE,
                                        false,
                                        ownerSnapshot,
                                        new KekropMethodParameterBuilder("old", entityType).build(),
                                        new KekropMethodParameterBuilder("extra", STRING_TYPE)
                                                .build()));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("method 'onUpdate'")
                .hasMessageContaining("@BeforeUpdate with 2 parameter(s)");
    }

    // Pins DATABASE-HANDLER-HOOK-3.
    @Test
    @DisplayName(
            "handle() rejects @BeforeUpdate whose one parameter is NOT the declaring entity's own type")
    void rejectsBeforeUpdateHookWithWrongParameterType() {
        KekropPlainClass entity =
                entityWithHooks(
                        "com.example.UpdateHookWrongTypeEntity",
                        ownerSnapshot ->
                                hookMethod(
                                        "onUpdate",
                                        BEFORE_UPDATE_TYPE,
                                        false,
                                        ownerSnapshot,
                                        new KekropMethodParameterBuilder("old", STRING_TYPE)
                                                .build()));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("method 'onUpdate'")
                .hasMessageContaining("declares its parameter with type 'java.lang.String'")
                .hasMessageContaining(
                        "the declaring entity's own type ('com.example.UpdateHookWrongTypeEntity')");
    }

    // Pins DATABASE-HANDLER-HOOK-4.
    @Test
    @DisplayName("handle() rejects more than one @BeforeInsert method on the same entity")
    void rejectsDuplicateBeforeInsertHooks() {
        KekropPlainClass entity =
                entityWithHooks(
                        "com.example.DuplicateInsertHookEntity",
                        ownerSnapshot ->
                                hookMethod("onInsertA", BEFORE_INSERT_TYPE, false, ownerSnapshot),
                        ownerSnapshot ->
                                hookMethod("onInsertB", BEFORE_INSERT_TYPE, false, ownerSnapshot));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.DuplicateInsertHookEntity")
                .hasMessageContaining("more than one @BeforeInsert method")
                .hasMessageContaining("'onInsertA'")
                .hasMessageContaining("'onInsertB'");
    }

    // Pins DATABASE-HANDLER-HOOK-4.
    @Test
    @DisplayName("handle() rejects more than one @BeforeUpdate method on the same entity")
    void rejectsDuplicateBeforeUpdateHooks() {
        KekropComplexType entityType =
                new KekropComplexTypeBuilder()
                        .withQName("com.example.DuplicateUpdateHookEntity")
                        .build();
        KekropPlainClass entity =
                entityWithHooks(
                        "com.example.DuplicateUpdateHookEntity",
                        ownerSnapshot ->
                                hookMethod(
                                        "onUpdateA",
                                        BEFORE_UPDATE_TYPE,
                                        false,
                                        ownerSnapshot,
                                        new KekropMethodParameterBuilder("old", entityType)
                                                .build()),
                        ownerSnapshot ->
                                hookMethod(
                                        "onUpdateB",
                                        BEFORE_UPDATE_TYPE,
                                        false,
                                        ownerSnapshot,
                                        new KekropMethodParameterBuilder("old", entityType)
                                                .build()));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("more than one @BeforeUpdate method")
                .hasMessageContaining("'onUpdateA'")
                .hasMessageContaining("'onUpdateB'");
    }

    // Pins DATABASE-HANDLER-HOOK-4.
    @Test
    @DisplayName("handle() rejects more than one @BeforeDelete method on the same entity")
    void rejectsDuplicateBeforeDeleteHooks() {
        KekropPlainClass entity =
                entityWithHooks(
                        "com.example.DuplicateDeleteHookEntity",
                        ownerSnapshot ->
                                hookMethod("onDeleteA", BEFORE_DELETE_TYPE, false, ownerSnapshot),
                        ownerSnapshot ->
                                hookMethod("onDeleteB", BEFORE_DELETE_TYPE, false, ownerSnapshot));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("more than one @BeforeDelete method")
                .hasMessageContaining("'onDeleteA'")
                .hasMessageContaining("'onDeleteB'");
    }

    // Pins DATABASE-HANDLER-HOOK-5.
    @Test
    @DisplayName(
            "handle() rejects a static @BeforeInsert method — a hook needs 'this', a member kind the "
                    + "engine's dispatch does not cover for a static method")
    void rejectsStaticBeforeInsertHook() {
        KekropPlainClass entity =
                entityWithHooks(
                        "com.example.StaticInsertHookEntity",
                        ownerSnapshot ->
                                hookMethod("onInsert", BEFORE_INSERT_TYPE, true, ownerSnapshot));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("method 'onInsert'")
                .hasMessageContaining("static method")
                .hasMessageContaining("plain instance methods only");
    }

    // Pins DATABASE-HANDLER-HOOK-5.
    @Test
    @DisplayName("handle() rejects a static @BeforeUpdate method")
    void rejectsStaticBeforeUpdateHook() {
        KekropComplexType entityType =
                new KekropComplexTypeBuilder()
                        .withQName("com.example.StaticUpdateHookEntity")
                        .build();
        KekropPlainClass entity =
                entityWithHooks(
                        "com.example.StaticUpdateHookEntity",
                        ownerSnapshot ->
                                hookMethod(
                                        "onUpdate",
                                        BEFORE_UPDATE_TYPE,
                                        true,
                                        ownerSnapshot,
                                        new KekropMethodParameterBuilder("old", entityType)
                                                .build()));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("method 'onUpdate'")
                .hasMessageContaining("static method")
                .hasMessageContaining("plain instance methods only");
    }

    // Pins DATABASE-HANDLER-HOOK-5.
    @Test
    @DisplayName("handle() rejects a static @BeforeDelete method")
    void rejectsStaticBeforeDeleteHook() {
        KekropPlainClass entity =
                entityWithHooks(
                        "com.example.StaticDeleteHookEntity",
                        ownerSnapshot ->
                                hookMethod("onDelete", BEFORE_DELETE_TYPE, true, ownerSnapshot));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("method 'onDelete'")
                .hasMessageContaining("static method")
                .hasMessageContaining("plain instance methods only");
    }

    // Pins DATABASE-HANDLER-VALIDATION-13.
    @Test
    @DisplayName(
            "handle() rejects a user-declared field named 'kekropSnapshot' — the reserved hook "
                    + "snapshot backing field")
    void rejectsReservedSnapshotFieldNameCollision() {
        KekropClassField collidingField =
                new KekropClassFieldBuilder()
                        .withName("kekropSnapshot")
                        .withAccessLevel(AccessLevel.PRIVATE)
                        .withType(STRING_TYPE)
                        .build();
        KekropPlainClass entity =
                entityImplementingKekropEntity(
                        "com.example.SnapshotFieldCollisionEntity",
                        tableAnnotation(),
                        collidingField);

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("field 'kekropSnapshot'")
                .hasMessageContaining(
                        "collides with a reserved kekrop-prefixed generated member name");
    }

    // Pins DATABASE-HANDLER-VALIDATION-13.
    @Test
    @DisplayName(
            "handle() rejects a user-declared field named 'kekropVersion' — the reserved implicit "
                    + "version backing field, reserved for EVERY @Table entity unconditionally")
    void rejectsReservedVersionFieldNameCollision() {
        KekropClassField collidingField =
                new KekropClassFieldBuilder()
                        .withName("kekropVersion")
                        .withAccessLevel(AccessLevel.PRIVATE)
                        .withType(STRING_TYPE)
                        .build();
        KekropPlainClass entity =
                entityImplementingKekropEntity(
                        "com.example.VersionFieldCollisionEntity",
                        tableAnnotation(),
                        collidingField);

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("field 'kekropVersion'")
                .hasMessageContaining(
                        "collides with a reserved kekrop-prefixed generated member name");
    }

    // Pins DATABASE-HANDLER-VALIDATION-13.
    @Test
    @DisplayName(
            "handle() rejects a user-declared plain method named 'kekropWriteVersion' — the reserved "
                    + "implicit version write accessor")
    void rejectsReservedWriteVersionMethodNameCollision() {
        KekropPlainClass entity =
                entityWithHooks(
                        "com.example.WriteVersionMethodCollisionEntity",
                        ownerSnapshot ->
                                new KekropPlainMethodBuilder(
                                                "kekropWriteVersion",
                                                new KekropReturnTypeBuilder(VOID_TYPE).build())
                                        .withOwnClass(ownerSnapshot)
                                        .withAccessLevel(AccessLevel.PACKAGE_PRIVATE)
                                        .build());

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("method 'kekropWriteVersion'")
                .hasMessageContaining(
                        "collides with a reserved kekrop-prefixed generated member name");
    }

    // Pins DATABASE-HANDLER-VALIDATION-13.
    @Test
    @DisplayName(
            "handle() rejects a user-declared plain method named 'kekropVersionValue' — the reserved "
                    + "implicit version read accessor")
    void rejectsReservedVersionValueMethodNameCollision() {
        KekropPlainClass entity =
                entityWithHooks(
                        "com.example.VersionValueMethodCollisionEntity",
                        ownerSnapshot ->
                                new KekropPlainMethodBuilder(
                                                "kekropVersionValue",
                                                new KekropReturnTypeBuilder(VOID_TYPE).build())
                                        .withOwnClass(ownerSnapshot)
                                        .withAccessLevel(AccessLevel.PACKAGE_PRIVATE)
                                        .build());

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("method 'kekropVersionValue'")
                .hasMessageContaining(
                        "collides with a reserved kekrop-prefixed generated member name");
    }

    // --- buildEnumClassExpression (item 12) --------------------------------

    // Pins DATABASE-HANDLER-ENUM-9.
    @Test
    @DisplayName(
            "buildEnumClassExpression bakes a class literal off the field's own declared type for "
                    + "ColumnType.ENUM — no separate annotation member")
    void buildEnumClassExpressionBakesClassLiteralForEnumType() {
        KekropComplexType statusType =
                new KekropComplexTypeBuilder().withQName("com.example.Status").build();
        KekropClassField field =
                attributeField(
                        "status", statusType, attributeAnnotationBuilder(ColumnType.ENUM).build());

        KekropExpression expression = TableHandler.buildEnumClassExpression(ColumnType.ENUM, field);

        assertThat(expression).isInstanceOf(ClassLiteralExpression.class);
        assertThat(((ClassLiteralExpression) expression).getType()).isEqualTo(statusType);
    }

    // Pins DATABASE-HANDLER-ENUM-9.
    @Test
    @DisplayName("buildEnumClassExpression yields (Class) null for every non-ENUM logical type")
    void buildEnumClassExpressionYieldsNullCastForNonEnumType() {
        KekropClassField field =
                attributeField(
                        "name", STRING_TYPE, attributeAnnotationBuilder(ColumnType.STRING).build());

        KekropExpression expression =
                TableHandler.buildEnumClassExpression(ColumnType.STRING, field);

        assertThat(expression)
                .isEqualTo(
                        new CastExpressionBuilder()
                                .withType(CLASS_TYPE)
                                .withExpression(new NullExpressionBuilder().build())
                                .build());
    }

    // --- Fact pins ------------------------------------------------

    // Pins DATABASE-HANDLER-VALIDATION-3.
    @Test
    @DisplayName(
            "handle() ALLOWS a field literally called 'id' once @Attribute(name = ...) renames its "
                    + "column away — the check is on the resolved logical name, not the Java field name")
    void allowsAFieldNamedIdWhenItsLogicalNameIsRenamedAway() {
        KekropAnnotation attribute =
                attributeAnnotationBuilder(ColumnType.LONG)
                        .withParameter("name", STRING_TYPE, "legacy_id")
                        .build();
        KekropPlainClass entity =
                entityImplementingKekropEntity(
                        "com.example.RenamedIdFieldEntity",
                        tableAnnotation(),
                        attributeField("id", LONG_TYPE, attribute));

        assertThatCode(() -> new TableHandler().handle(new FixtureContext(entity)))
                .as("the field is called 'id' but its resolved logical name is 'legacy_id'")
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-VALIDATION-11.
    @Test
    @DisplayName(
            "handle() accepts a PRIVATE no-arg constructor (kekropFromRow instantiates from inside the "
                    + "same class) and rejects an entity whose only constructor takes parameters")
    void noArgConstructorOfAnyAccessLevelIsAcceptedAndParametersOnlyIsRejected() {
        KekropPlainClass privateNoArg =
                entityWithConstructor("com.example.PrivateNoArgEntity", AccessLevel.PRIVATE, false);
        KekropPlainClass parametersOnly =
                entityWithConstructor("com.example.ParametersOnlyEntity", AccessLevel.PUBLIC, true);

        assertThatCode(() -> new TableHandler().handle(new FixtureContext(privateNoArg)))
                .as("a private no-arg constructor is accessible from the generated kekropFromRow")
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(parametersOnly)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.ParametersOnlyEntity")
                .hasMessageContaining("has no accessible no-arg constructor");
    }

    // Pins DATABASE-HANDLER-VALIDATION-13, DATABASE-HANDLER-VALIDATION-14.
    @Test
    @DisplayName(
            "the reserved set holds exactly the 21 generated member names, and each one is rejected "
                    + "as a declared field (annotated or not) and as a declared plain method, for any entity")
    void everyOneOfTheTwentyOneReservedMemberNamesIsRejectedAsAFieldAndAsAMethod() {
        List<String> reserved =
                List.of(
                        "kekropId",
                        "kekropFromRow",
                        "kekropAttributeValue",
                        "kekropWriteId",
                        "kekropBeforeInsert",
                        "kekropBeforeUpdate",
                        "kekropBeforeDelete",
                        "kekropSnapshot",
                        "kekropSnapshotValue",
                        "kekropRefreshSnapshot",
                        "kekropVersion",
                        "kekropVersionValue",
                        "kekropWriteVersion",
                        "kekropHydrateAttributes",
                        "kekropCopySnapshotFields",
                        "kekropCreatedAt",
                        "kekropUpdatedAt",
                        "kekropWriteCreatedAt",
                        "kekropWriteUpdatedAt",
                        "kekropExternalId",
                        "kekropWriteExternalId");

        assertThat(TableHandler.RESERVED_MEMBER_NAMES)
                .hasSize(21)
                .containsExactlyInAnyOrderElementsOf(reserved);

        for (int i = 0; i < reserved.size(); i++) {
            String name = reserved.get(i);
            KekropClassField collidingField =
                    new KekropClassFieldBuilder()
                            .withName(name)
                            .withAccessLevel(AccessLevel.PRIVATE)
                            .withType(STRING_TYPE)
                            .build();
            KekropPlainClass withField =
                    entityImplementingKekropEntity(
                            "com.example.ReservedField" + i, tableAnnotation(), collidingField);
            KekropPlainClass withMethod =
                    entityWithHooks(
                            "com.example.ReservedMethod" + i,
                            ownerSnapshot ->
                                    new KekropPlainMethodBuilder(
                                                    name,
                                                    new KekropReturnTypeBuilder(VOID_TYPE).build())
                                            .withOwnClass(ownerSnapshot)
                                            .withAccessLevel(AccessLevel.PACKAGE_PRIVATE)
                                            .build());

            assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(withField)))
                    .as("field '%s'", name)
                    .isInstanceOf(KekropDatabaseException.class)
                    .hasMessageContaining("field '" + name + "'")
                    .hasMessageContaining(
                            "collides with a reserved kekrop-prefixed generated member name");
            assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(withMethod)))
                    .as("method '%s'", name)
                    .isInstanceOf(KekropDatabaseException.class)
                    .hasMessageContaining("method '" + name + "'")
                    .hasMessageContaining(
                            "collides with a reserved kekrop-prefixed generated member name");
        }
    }

    // Pins DATABASE-HANDLER-VALIDATION-13.
    @Test
    @DisplayName(
            "handle() rejects an @Attribute-annotated field named 'kekropId' too, whatever its logical name")
    void rejectsAnAnnotatedAttributeFieldNamedLikeTheReservedIdBackingField() {
        KekropAnnotation attribute = attributeAnnotationBuilder(ColumnType.LONG).build();
        KekropPlainClass entity =
                entityImplementingKekropEntity(
                        "com.example.AnnotatedKekropIdEntity",
                        tableAnnotation(),
                        attributeField("kekropId", LONG_TYPE, attribute));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.AnnotatedKekropIdEntity")
                .hasMessageContaining("field 'kekropId'")
                .hasMessageContaining(
                        "collides with a reserved kekrop-prefixed generated member name");
    }

    // Pins DATABASE-HANDLER-VALIDATION-15.
    @Test
    @DisplayName(
            "handle() throws an addressed KekropDatabaseException for an @Index.where() stored as a "
                    + "non-String value, never a raw ClassCastException")
    void handleAddressesAMalformedIndexWhereStoredAsNonString() {
        KekropAnnotation attribute = attributeAnnotationBuilder(ColumnType.STRING).build();
        KekropAnnotation index =
                new KekropAnnotationBuilder(INDEX_TYPE)
                        .withParameter("columns", STRING_TYPE, KekropGenericList.of("name"))
                        .withParameter("where", INT_PRIMITIVE_TYPE, 7)
                        .build();
        KekropPlainClass entity =
                entityImplementingKekropEntity(
                        "com.example.MalformedIndexWhereEntity",
                        tableAnnotationWithIndexes(index),
                        attributeField("name", STRING_TYPE, attribute));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("'where'")
                .hasMessageContaining("carries a stored value of type")
                .hasMessageContaining("not String");
    }

    // Pins DATABASE-HANDLER-ENUM-3.
    @Test
    @DisplayName(
            "handle() measures ENUM constant names against ColumnType.defaultLength() (255) when no "
                    + "length is declared, and accepts a constant of exactly that length")
    void enumConstantsAreMeasuredAgainstTheDefaultLengthWhenNoneIsDeclared() {
        KekropComplexType statusType =
                new KekropComplexTypeBuilder().withQName("com.example.DefaultLengthStatus").build();
        KekropEnum exact =
                new KekropEnumBuilder("com.example.DefaultLengthStatus")
                        .withEnumConstant(
                                new KekropEnumConstantBuilder().withName("A".repeat(255)).build())
                        .build();
        KekropEnum tooLong =
                new KekropEnumBuilder("com.example.DefaultLengthStatus")
                        .withEnumConstant(
                                new KekropEnumConstantBuilder().withName("A".repeat(256)).build())
                        .build();
        KekropAnnotation attribute = attributeAnnotationBuilder(ColumnType.ENUM).build();
        KekropPlainClass entity =
                entityImplementingKekropEntity(
                        "com.example.DefaultLengthEnumEntity",
                        tableAnnotation(),
                        attributeField("status", statusType, attribute));

        assertThatCode(() ->
                        new TableHandler()
                                .handle(
                                        new FixtureContext(
                                                entity,
                                                Map.of("com.example.DefaultLengthStatus", exact))))
                .doesNotThrowAnyException();
        assertThatThrownBy(() ->
                        new TableHandler()
                                .handle(
                                        new FixtureContext(
                                                entity,
                                                Map.of(
                                                        "com.example.DefaultLengthStatus",
                                                        tooLong))))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("field 'status'")
                .hasMessageContaining("length=255")
                .hasMessageContaining("length 256");
    }

    // Pins DATABASE-HANDLER-BAN-3.
    @Test
    @DisplayName(
            "the @Table-ancestor walk stops without a violation at a superclass that is not a plain "
                    + "class, and terminates on a cyclic superclass hierarchy")
    void tableAncestorWalkStopsAtANonPlainAncestorAndOnACycle() {
        KekropEnum enumAncestor = new KekropEnumBuilder("com.example.EnumAncestor").build();
        KekropPlainClassBuilder underEnum =
                new KekropPlainClassBuilder()
                        .withQName("com.example.UnderEnumAncestorEntity")
                        .withAnnotation(tableAnnotation())
                        .withInterface(KEKROP_ENTITY_TYPE)
                        .withSuperClass(
                                new KekropComplexTypeBuilder()
                                        .withQName("com.example.EnumAncestor")
                                        .build());
        KekropPlainClass underEnumEntity = withNoArgConstructor(underEnum);

        KekropComplexType loopAType =
                new KekropComplexTypeBuilder().withQName("com.example.BanLoopA").build();
        KekropComplexType loopBType =
                new KekropComplexTypeBuilder().withQName("com.example.BanLoopB").build();
        KekropPlainClass loopA =
                new KekropPlainClassBuilder()
                        .withQName("com.example.BanLoopA")
                        .withSuperClass(loopBType)
                        .build();
        KekropPlainClass loopB =
                new KekropPlainClassBuilder()
                        .withQName("com.example.BanLoopB")
                        .withSuperClass(loopAType)
                        .build();
        KekropPlainClassBuilder cyclic =
                new KekropPlainClassBuilder()
                        .withQName("com.example.BanCyclicEntity")
                        .withAnnotation(tableAnnotation())
                        .withInterface(KEKROP_ENTITY_TYPE)
                        .withSuperClass(loopAType);
        KekropPlainClass cyclicEntity = withNoArgConstructor(cyclic);

        assertThatCode(() ->
                        new TableHandler()
                                .handle(
                                        new FixtureContext(
                                                underEnumEntity,
                                                Map.of("com.example.EnumAncestor", enumAncestor))))
                .as("an enum ancestor has no further superclass to walk and is not a @Table entity")
                .doesNotThrowAnyException();
        assertThatCode(() ->
                        new TableHandler()
                                .handle(
                                        new FixtureContext(
                                                cyclicEntity,
                                                Map.of(
                                                        "com.example.BanLoopA",
                                                        loopA,
                                                        "com.example.BanLoopB",
                                                        loopB))))
                .as("the visited set ends the walk of a cyclic hierarchy with no violation")
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-HIERARCHY-2.
    @Test
    @DisplayName(
            "the KekropEntity walk never goes further into an enum, record or annotation-type ancestor: "
                    + "each reads as 'does not implement', exactly one violation")
    void kekropEntityWalkDoesNotDescendIntoEnumRecordOrAnnotationAncestors() {
        KekropComplexType enumType =
                new KekropComplexTypeBuilder().withQName("com.example.WalkEnum").build();
        KekropComplexType recordType =
                new KekropComplexTypeBuilder().withQName("com.example.WalkRecord").build();
        KekropComplexType annotationType =
                new KekropComplexTypeBuilder().withQName("com.example.WalkAnnotation").build();
        Map<String, KekropClass<?>> neighbors =
                Map.of(
                        "com.example.WalkEnum",
                                new KekropEnumBuilder("com.example.WalkEnum").build(),
                        "com.example.WalkRecord",
                                new KekropRecordBuilder("com.example.WalkRecord").build(),
                        "com.example.WalkAnnotation",
                                new KekropAnnotationClassBuilder("com.example.WalkAnnotation")
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .build());

        KekropPlainClass superclassEnum =
                withNoArgConstructor(
                        new KekropPlainClassBuilder()
                                .withQName("com.example.WalkSuperclassEnumEntity")
                                .withAnnotation(tableAnnotation())
                                .withSuperClass(enumType));
        KekropPlainClass superclassRecord =
                withNoArgConstructor(
                        new KekropPlainClassBuilder()
                                .withQName("com.example.WalkSuperclassRecordEntity")
                                .withAnnotation(tableAnnotation())
                                .withSuperClass(recordType));
        KekropPlainClass interfaceAnnotation =
                withNoArgConstructor(
                        new KekropPlainClassBuilder()
                                .withQName("com.example.WalkInterfaceAnnotationEntity")
                                .withAnnotation(tableAnnotation())
                                .withInterface(annotationType));

        for (KekropPlainClass entity :
                List.of(superclassEnum, superclassRecord, interfaceAnnotation)) {
            assertThatThrownBy(
                            () -> new TableHandler().handle(new FixtureContext(entity, neighbors)))
                    .as(entity.getQName())
                    .isInstanceOf(KekropDatabaseException.class)
                    .hasMessageContaining("1 violation(s)")
                    .hasMessageContaining("does not implement org.kekrop.database.KekropEntity");
        }
    }

    // Pins DATABASE-HANDLER-HOOK-1.
    @Test
    @DisplayName(
            "one method may carry two hook annotations and each kind is validated independently; a hook "
                    + "annotation on an inherited method is not discovered")
    void hooksAreDiscoveredFromOwnDeclaredMethodsOnlyAndValidatedIndependentlyPerKind() {
        KekropPlainClass entity =
                entityWithHooks(
                        "com.example.TwoAnnotationsOneMethodEntity",
                        ownerSnapshot ->
                                new KekropPlainMethodBuilder(
                                                "both",
                                                new KekropReturnTypeBuilder(VOID_TYPE).build())
                                        .withOwnClass(ownerSnapshot)
                                        .withAccessLevel(AccessLevel.PRIVATE)
                                        .withAnnotation(
                                                new KekropAnnotationBuilder(BEFORE_INSERT_TYPE)
                                                        .build())
                                        .withAnnotation(
                                                new KekropAnnotationBuilder(BEFORE_DELETE_TYPE)
                                                        .build())
                                        .withParameter(
                                                new KekropMethodParameterBuilder("x", STRING_TYPE)
                                                        .build())
                                        .build());

        KekropPlainClass base =
                new KekropPlainClassBuilder()
                        .withQName("com.example.HookInheritedBase")
                        .withInterface(KEKROP_ENTITY_TYPE)
                        .withMethod(
                                hookMethod(
                                        "onInsert",
                                        BEFORE_INSERT_TYPE,
                                        false,
                                        new KekropPlainClassBuilder()
                                                .withQName("com.example.HookInheritedBase")
                                                .build(),
                                        new KekropMethodParameterBuilder("x", STRING_TYPE).build()))
                        .build();
        KekropPlainClass inheritor =
                withNoArgConstructor(
                        new KekropPlainClassBuilder()
                                .withQName("com.example.HookInheritingEntity")
                                .withAnnotation(tableAnnotation())
                                .withSuperClass(
                                        new KekropComplexTypeBuilder()
                                                .withQName("com.example.HookInheritedBase")
                                                .build()));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("2 violation(s)")
                .hasMessageContaining("@BeforeInsert with 1 parameter(s)")
                .hasMessageContaining("@BeforeDelete with 1 parameter(s)");
        assertThatCode(() ->
                        new TableHandler()
                                .handle(
                                        new FixtureContext(
                                                inheritor,
                                                Map.of("com.example.HookInheritedBase", base))))
                .as(
                        "the base class's invalid hook is not one of the subclass's own declared methods")
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-REPORTING-1.
    @Test
    @DisplayName(
            "the single exception reads 'database validation failed for entity <qName> (<n> "
                    + "violation(s)):' then one '  - <location>: <reason>; expected: <expectation>' line per violation")
    void theReportHasTheDocumentedHeaderAndOneAddressedLinePerViolation() {
        KekropAnnotation primitiveAttribute = attributeAnnotationBuilder(ColumnType.INT).build();
        KekropAnnotation index =
                new KekropAnnotationBuilder(INDEX_TYPE)
                        .withParameter("columns", STRING_TYPE, KekropGenericList.of("ghost"))
                        .build();
        KekropPlainClass entity =
                entityImplementingKekropEntity(
                        "com.example.ReportFormatEntity",
                        tableAnnotationWithIndexes(index),
                        attributeField("count", INT_PRIMITIVE_TYPE, primitiveAttribute));

        assertThatThrownBy(() -> new TableHandler().handle(new FixtureContext(entity)))
                .isInstanceOf(KekropDatabaseException.class)
                .message()
                .matches(
                        "(?s)database validation failed for entity com\\.example\\.ReportFormatEntity "
                                + "\\(2 violation\\(s\\)\\):(\\n {2}- [^\\n]+: [^\\n]+; expected: [^\\n]+){2}")
                .contains("\n  - field 'count': ")
                .contains("\n  - @Index column 'ghost': ");
    }

    // Pins DATABASE-HANDLER-REPORTING-2.
    @Test
    @DisplayName(
            "every check runs even when earlier ones fail: attributes, duplicate names, references, "
                    + "ENUM, indexes, hooks, reserved names, KekropEntity, constructor, nesting and the table-"
                    + "inheritance ban all land in ONE exception")
    void everyCheckContributesToTheSameSingleException() {
        KekropComplexType ghostEnumType =
                new KekropComplexTypeBuilder().withQName("com.example.GhostSinkEnum").build();
        KekropPlainClass tableBase =
                new KekropPlainClassBuilder()
                        .withQName("com.example.SinkTableBase")
                        .withAnnotation(tableAnnotation())
                        .build();
        KekropAnnotation index =
                new KekropAnnotationBuilder(INDEX_TYPE)
                        .withParameter("columns", STRING_TYPE, KekropGenericList.of("ghost_column"))
                        .build();
        KekropAnnotation referencesGhost =
                attributeAnnotationBuilder(ColumnType.LONG)
                        .withParameter(
                                "references",
                                CLASS_TYPE,
                                new KekropComplexTypeBuilder()
                                        .withQName("com.example.GhostSinkTarget")
                                        .build())
                        .build();
        KekropAnnotation duplicateName =
                attributeAnnotationBuilder(ColumnType.STRING)
                        .withParameter("name", STRING_TYPE, "first_name")
                        .build();

        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder()
                        .withQName("com.example.Outer$KitchenSink")
                        .withAnnotation(tableAnnotationWithIndexes(index))
                        .withSuperClass(
                                new KekropComplexTypeBuilder()
                                        .withQName("com.example.SinkTableBase")
                                        .build())
                        .withField(
                                attributeField(
                                        "count",
                                        INT_PRIMITIVE_TYPE,
                                        attributeAnnotationBuilder(ColumnType.INT).build()))
                        .withField(attributeField("ownerRef", LONG_TYPE, referencesGhost))
                        .withField(
                                attributeField(
                                        "status",
                                        ghostEnumType,
                                        attributeAnnotationBuilder(ColumnType.ENUM).build()))
                        .withField(
                                attributeField(
                                        "firstName",
                                        STRING_TYPE,
                                        attributeAnnotationBuilder(ColumnType.STRING).build()))
                        .withField(attributeField("legacy", STRING_TYPE, duplicateName));
        KekropPlainClass ownerSnapshot = builder.build();
        builder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(ownerSnapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withParameter(
                                new KekropMethodParameterBuilder("seed", STRING_TYPE).build())
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build());
        builder.withMethod(
                hookMethod(
                        "onInsert",
                        BEFORE_INSERT_TYPE,
                        false,
                        ownerSnapshot,
                        new KekropMethodParameterBuilder("x", STRING_TYPE).build()));
        builder.withMethod(
                new KekropPlainMethodBuilder(
                                "kekropFromRow", new KekropReturnTypeBuilder(VOID_TYPE).build())
                        .withOwnClass(ownerSnapshot)
                        .withAccessLevel(AccessLevel.PACKAGE_PRIVATE)
                        .build());
        KekropPlainClass entity = builder.build();

        FixtureContext ctx =
                new FixtureContext(entity, Map.of("com.example.SinkTableBase", tableBase));

        assertThatThrownBy(() -> new TableHandler().handle(ctx))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(
                        "database validation failed for entity com.example.Outer$KitchenSink")
                .hasMessageContaining("11 violation(s)")
                .hasMessageContaining("field 'count'")
                .hasMessageContaining("field 'ownerRef'")
                .hasMessageContaining("not a compiled @Table entity of this build")
                .hasMessageContaining("field 'status'")
                .hasMessageContaining("not a resolvable compiled class")
                .hasMessageContaining("field 'legacy'")
                .hasMessageContaining("logical attribute name 'first_name'")
                .hasMessageContaining("@Index column 'ghost_column'")
                .hasMessageContaining("method 'onInsert'")
                .hasMessageContaining("method 'kekropFromRow'")
                .hasMessageContaining("does not implement org.kekrop.database.KekropEntity")
                .hasMessageContaining("has no accessible no-arg constructor")
                .hasMessageContaining("is a nested class")
                .hasMessageContaining("extends com.example.SinkTableBase");
    }

    // Pins DATABASE-HANDLER-REPORTING-3, DATABASE-HANDLER-DONOR-8.
    @Test
    @DisplayName(
            "@Table and @TableSuperclass on an interface, enum or record throw at once with the "
                    + "documented 'is only supported on a plain class' message, never collected as a violation")
    void tableAndTableSuperclassOnANonPlainClassThrowAtOnce() {
        KekropAnnotation tableSuperclass =
                new KekropAnnotationBuilder(TableHandler.TABLE_SUPERCLASS_TYPE).build();
        List<KekropClass<?>> tableCarriers =
                List.of(
                        new KekropInterfaceBuilder()
                                .withQName("com.example.TableOnInterface")
                                .withAccessLevel(AccessLevel.PUBLIC)
                                .withAnnotation(tableAnnotation())
                                .build(),
                        new KekropEnumBuilder("com.example.TableOnEnum")
                                .withAnnotation(tableAnnotation())
                                .build(),
                        new KekropRecordBuilder("com.example.TableOnRecord")
                                .withAnnotation(tableAnnotation())
                                .build());
        List<KekropClass<?>> donorCarriers =
                List.of(
                        new KekropInterfaceBuilder()
                                .withQName("com.example.DonorOnInterface")
                                .withAccessLevel(AccessLevel.PUBLIC)
                                .withAnnotation(tableSuperclass)
                                .build(),
                        new KekropEnumBuilder("com.example.DonorOnEnum")
                                .withAnnotation(tableSuperclass)
                                .build(),
                        new KekropRecordBuilder("com.example.DonorOnRecord")
                                .withAnnotation(tableSuperclass)
                                .build());

        for (KekropClass<?> carrier : tableCarriers) {
            FixtureContext ctx = new FixtureContext(carrier);
            assertThatThrownBy(() -> new TableHandler().handle(ctx))
                    .as(carrier.getQName())
                    .isInstanceOf(KekropDatabaseException.class)
                    .hasMessage(
                            "@Table is only supported on a plain class; "
                                    + carrier.getQName()
                                    + " is not a plain class (interface/enum/record @Table entities are unsupported).");
            assertThat(ctx.editClassCalls).isZero();
            assertThat(ctx.createClassCalls).isZero();
        }
        for (KekropClass<?> carrier : donorCarriers) {
            FixtureContext ctx = new FixtureContext(carrier);
            assertThatThrownBy(() -> new TableSuperclassHandler().handle(ctx))
                    .as(carrier.getQName())
                    .isInstanceOf(KekropDatabaseException.class)
                    .hasMessage(
                            "@TableSuperclass is only supported on a plain class; "
                                    + carrier.getQName()
                                    + " is not a plain class (interface/enum/record donors are unsupported).");
            assertThat(ctx.editClassCalls).isZero();
        }
    }

    // Pins DATABASE-HANDLER-DONOR-6, DATABASE-HANDLER-DONOR-1.
    @Test
    @DisplayName(
            "a donor's own fields get the entity per-field rules at the donor's own build (primitive, "
                    + "final, reserved id, inapplicable parameters), the donor is left untouched, and an entity "
                    + "reading that donor never re-reports its violations")
    void donorFieldRulesAreAppliedAtTheDonorOnlyAndTheDonorIsLeftUntouched() {
        KekropAnnotation tableSuperclass =
                new KekropAnnotationBuilder(TableHandler.TABLE_SUPERCLASS_TYPE).build();
        KekropClassField finalField =
                new KekropClassFieldBuilder()
                        .withName("frozen")
                        .withAccessLevel(AccessLevel.PRIVATE)
                        .withType(STRING_TYPE)
                        .withAnnotation(attributeAnnotationBuilder(ColumnType.STRING).build())
                        .withModifier(KekropModifier.FINAL)
                        .build();
        KekropPlainClass donor =
                new KekropPlainClassBuilder()
                        .withQName("com.example.BrokenDonor")
                        .withAnnotation(tableSuperclass)
                        .withField(
                                attributeField(
                                        "count",
                                        INT_PRIMITIVE_TYPE,
                                        attributeAnnotationBuilder(ColumnType.INT).build()))
                        .withField(finalField)
                        .withField(
                                attributeField(
                                        "identifier",
                                        LONG_TYPE,
                                        attributeAnnotationBuilder(ColumnType.LONG)
                                                .withParameter("name", STRING_TYPE, "id")
                                                .build()))
                        .withField(
                                attributeField(
                                        "size",
                                        LONG_TYPE,
                                        attributeAnnotationBuilder(ColumnType.INT)
                                                .withParameter("length", INT_PRIMITIVE_TYPE, 10)
                                                .build()))
                        .withField(
                                attributeField(
                                        "amount",
                                        DECIMAL_TYPE,
                                        attributeAnnotationBuilder(ColumnType.DECIMAL)
                                                .withParameter("length", INT_PRIMITIVE_TYPE, 10)
                                                .build()))
                        .build();
        KekropPlainClass entity =
                withNoArgConstructor(
                        new KekropPlainClassBuilder()
                                .withQName("com.example.UnderBrokenDonorEntity")
                                .withAnnotation(tableAnnotation())
                                .withInterface(KEKROP_ENTITY_TYPE)
                                .withSuperClass(
                                        new KekropComplexTypeBuilder()
                                                .withQName("com.example.BrokenDonor")
                                                .build()));

        FixtureContext donorContext = new FixtureContext(donor);
        assertThatThrownBy(() -> new TableSuperclassHandler().handle(donorContext))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.BrokenDonor")
                .hasMessageContaining("5 violation(s)")
                .hasMessageContaining("field 'count'")
                .hasMessageContaining("primitive Java type 'int'")
                .hasMessageContaining("field 'frozen'")
                .hasMessageContaining("is declared final")
                .hasMessageContaining("field 'identifier'")
                .hasMessageContaining("logical attribute name 'id'")
                .hasMessageContaining("field 'size'")
                .hasMessageContaining("ParameterKind.NONE")
                .hasMessageContaining("field 'amount'")
                .hasMessageContaining("ParameterKind.PRECISION_SCALE");
        assertThat(donorContext.editClassCalls)
                .as("a violating donor is left byte-for-byte untouched")
                .isZero();
        assertThatCode(() ->
                        new TableHandler()
                                .handle(
                                        new FixtureContext(
                                                entity, Map.of("com.example.BrokenDonor", donor))))
                .as(
                        "the entity reads the donor's resolved facts and never re-reports the donor's violations")
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-FLAGS-4.
    @Test
    @DisplayName(
            "a donor's own build never reports a created_at attribute against its own flag; the collision "
                    + "is reported only at the build of the entity that extends it, naming the field and the donor")
    void aReservedColumnNameOnADonorIsReportedOnlyAtTheExtendingEntity() {
        KekropAnnotation tableSuperclass =
                new KekropAnnotationBuilder(TableHandler.TABLE_SUPERCLASS_TYPE)
                        .withParameter("createdAt", BOOLEAN_PRIMITIVE_TYPE, true)
                        .build();
        KekropPlainClass donor =
                new KekropPlainClassBuilder()
                        .withQName("com.example.StampedDonor")
                        .withAnnotation(tableSuperclass)
                        .withField(
                                attributeField(
                                        "createdAt",
                                        STRING_TYPE,
                                        attributeAnnotationBuilder(ColumnType.TIMESTAMP).build()))
                        .build();
        KekropPlainClass entity =
                withNoArgConstructor(
                        new KekropPlainClassBuilder()
                                .withQName("com.example.UnderStampedDonorEntity")
                                .withAnnotation(tableAnnotation())
                                .withInterface(KEKROP_ENTITY_TYPE)
                                .withSuperClass(
                                        new KekropComplexTypeBuilder()
                                                .withQName("com.example.StampedDonor")
                                                .build()));

        assertThatCode(() -> new TableSuperclassHandler().handle(new FixtureContext(donor)))
                .as(
                        "a donor validated at its own dispatch is not a subject entity with an effective flag")
                .doesNotThrowAnyException();
        assertThatThrownBy(() ->
                        new TableHandler()
                                .handle(
                                        new FixtureContext(
                                                entity, Map.of("com.example.StampedDonor", donor))))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.UnderStampedDonorEntity")
                .hasMessageContaining("field 'createdAt'")
                .hasMessageContaining("com.example.StampedDonor")
                .hasMessageContaining("logical attribute name 'created_at'");
    }

    // Pins DATABASE-HANDLER-HOOKCHAIN-1.
    @Test
    @DisplayName(
            "a donor's own hooks go through the entity validators (no-arg insert/delete, one @BeforeUpdate "
                    + "parameter of the DONOR's own type, no static), and a donor and its entity may each declare one "
                    + "hook of a kind")
    void donorHooksAreValidatedLikeAnEntitysAndEachClassMayContributeOneHookOfAKind() {
        KekropAnnotation tableSuperclass =
                new KekropAnnotationBuilder(TableHandler.TABLE_SUPERCLASS_TYPE).build();
        KekropComplexType donorType =
                new KekropComplexTypeBuilder().withQName("com.example.HookRulesDonor").build();

        KekropPlainClassBuilder invalidBuilder =
                new KekropPlainClassBuilder()
                        .withQName("com.example.HookRulesDonor")
                        .withAnnotation(tableSuperclass);
        KekropPlainClass invalidOwner = invalidBuilder.build();
        invalidBuilder.withMethod(
                hookMethod(
                        "onInsert",
                        BEFORE_INSERT_TYPE,
                        false,
                        invalidOwner,
                        new KekropMethodParameterBuilder("x", STRING_TYPE).build()));
        invalidBuilder.withMethod(
                hookMethod(
                        "onUpdate",
                        BEFORE_UPDATE_TYPE,
                        false,
                        invalidOwner,
                        new KekropMethodParameterBuilder(
                                        "old",
                                        new KekropComplexTypeBuilder()
                                                .withQName("com.example.SomeEntity")
                                                .build())
                                .build()));
        invalidBuilder.withMethod(hookMethod("onDelete", BEFORE_DELETE_TYPE, true, invalidOwner));
        KekropPlainClass invalidDonor = invalidBuilder.build();

        KekropPlainClassBuilder validBuilder =
                new KekropPlainClassBuilder()
                        .withQName("com.example.HookRulesDonor")
                        .withAnnotation(tableSuperclass);
        KekropPlainClass validOwner = validBuilder.build();
        validBuilder.withMethod(hookMethod("onInsert", BEFORE_INSERT_TYPE, false, validOwner));
        validBuilder.withMethod(
                hookMethod(
                        "onUpdate",
                        BEFORE_UPDATE_TYPE,
                        false,
                        validOwner,
                        new KekropMethodParameterBuilder("old", donorType).build()));
        KekropPlainClass validDonor = validBuilder.build();
        KekropPlainClass entityWithOwnHooks =
                entityWithHooksUnder(
                        "com.example.HookRulesEntity",
                        donorType,
                        ownerSnapshot ->
                                hookMethod(
                                        "onInsertToo", BEFORE_INSERT_TYPE, false, ownerSnapshot));

        assertThatThrownBy(
                        () -> new TableSuperclassHandler().handle(new FixtureContext(invalidDonor)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("com.example.HookRulesDonor")
                .hasMessageContaining("method 'onInsert'")
                .hasMessageContaining("@BeforeInsert with 1 parameter(s)")
                .hasMessageContaining("method 'onUpdate'")
                .hasMessageContaining("declares its parameter with type 'com.example.SomeEntity'")
                .hasMessageContaining(
                        "the declaring entity's own type ('com.example.HookRulesDonor')")
                .hasMessageContaining("method 'onDelete'")
                .hasMessageContaining("static method");
        assertThatCode(() -> new TableSuperclassHandler().handle(new FixtureContext(validDonor)))
                .as("the donor's own @BeforeUpdate takes the donor's own type")
                .doesNotThrowAnyException();
        assertThatCode(() ->
                        new TableHandler()
                                .handle(
                                        new FixtureContext(
                                                entityWithOwnHooks,
                                                Map.of("com.example.HookRulesDonor", validDonor))))
                .as(
                        "the limit is one hook of a kind per class, so donor and entity may each contribute one")
                .doesNotThrowAnyException();
    }

    // --- Fixture helpers
    // -----------------------------------------------------------------------------

    /** An entity extending {@code superType}, implementing {@code KekropEntity}, with the given own hooks. */
    @NotNull
    @SafeVarargs
    private static KekropPlainClass entityWithHooksUnder(
            @NotNull String qName,
            @NotNull KekropComplexType superType,
            @NotNull Function<KekropPlainClass, KekropPlainMethod> @NotNull ... methodFactories) {
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder()
                        .withQName(qName)
                        .withAnnotation(tableAnnotation())
                        .withInterface(KEKROP_ENTITY_TYPE)
                        .withSuperClass(superType);
        KekropPlainClass ownerSnapshot = builder.build();
        builder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(ownerSnapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build());
        for (Function<KekropPlainClass, KekropPlainMethod> factory : methodFactories) {
            builder.withMethod(factory.apply(ownerSnapshot));
        }
        return builder.build();
    }

    /**
     * An otherwise-valid {@code KekropEntity} {@code @Table} class whose only constructor has the given
     * access level and, when {@code withParameter}, one {@code String} parameter.
     */
    @NotNull
    private static KekropPlainClass entityWithConstructor(
            @NotNull String qName, @NotNull AccessLevel accessLevel, boolean withParameter) {
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder()
                        .withQName(qName)
                        .withAnnotation(tableAnnotation())
                        .withInterface(KEKROP_ENTITY_TYPE);
        KekropPlainClass ownerSnapshot = builder.build();
        KekropConstructorBuilder constructor =
                new KekropConstructorBuilder()
                        .withOwnClass(ownerSnapshot)
                        .withAccessLevel(accessLevel)
                        .withStatement(new SuperConstructorInvocationBuilder().build());
        if (withParameter) {
            constructor.withParameter(
                    new KekropMethodParameterBuilder("seed", STRING_TYPE).build());
        }
        builder.withConstructor(constructor.build());
        return builder.build();
    }

    @NotNull
    private static KekropPlainClass entity(
            @NotNull String qName,
            @NotNull KekropAnnotation tableAnnotation,
            @NotNull KekropClassField @NotNull ... fields) {
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder().withQName(qName).withAnnotation(tableAnnotation);
        for (KekropClassField field : fields) {
            builder.withField(field);
        }
        return withNoArgConstructor(builder);
    }

    /**
     * Same as {@link #entity(String, KekropAnnotation, KekropClassField...)}, but additionally declares
     * {@code implements org.kekrop.database.KekropEntity} — the contract every fixture in this
     * suite representing an OTHERWISE-valid entity must now satisfy, now that {@link TableHandler} enforces
     * it. {@link #entity(String, KekropAnnotation, KekropClassField...)} itself is deliberately left NOT
     * declaring the interface: {@code rejectsEntityNotImplementingKekropEntity}/{@code
     * reportsMissingKekropEntityViolationAlongsideAnotherViolationInOneException} exploit exactly that gap
     * to pin the check, so it must not gain the interface too.
     */
    @NotNull
    private static KekropPlainClass entityImplementingKekropEntity(
            @NotNull String qName,
            @NotNull KekropAnnotation tableAnnotation,
            @NotNull KekropClassField @NotNull ... fields) {
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder()
                        .withQName(qName)
                        .withAnnotation(tableAnnotation)
                        .withInterface(KEKROP_ENTITY_TYPE);
        for (KekropClassField field : fields) {
            builder.withField(field);
        }
        return withNoArgConstructor(builder);
    }

    /**
     * Adds a public no-arg constructor (a bare {@code super} call) to {@code builder} and returns the
     * built class — mirrors what real compiled bytecode always carries for a class declaring no other
     * constructor, so the no-arg-constructor validation never spuriously fires on a hand-built
     * fixture. Builds the class once first (constructor-less) purely as the {@code ownClass} identity
     * anchor the constructor needs (NewClassHandler precedent — {@code ownClass} only supplies the
     * owner's name to the body back-end), then again with the constructor included.
     */
    @NotNull
    private static KekropPlainClass withNoArgConstructor(@NotNull KekropPlainClassBuilder builder) {
        KekropPlainClass ownerSnapshot = builder.build();
        builder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(ownerSnapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build());
        return builder.build();
    }

    /**
     * Builds an entity implementing {@code KekropEntity}, with a no-arg constructor and the given
     * hook methods, carrying no {@code @Attribute} fields — this suite's hook
     * tests need none. Each factory is handed the SAME {@code ownerSnapshot} identity anchor {@link
     * #withNoArgConstructor} already uses for the constructor, so a {@link KekropPlainMethod}'s {@code
     * ownClass} can be built before the entity that will actually carry it exists.
     */
    @NotNull
    @SafeVarargs
    private static KekropPlainClass entityWithHooks(
            @NotNull String qName,
            @NotNull Function<KekropPlainClass, KekropPlainMethod> @NotNull ... methodFactories) {
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder()
                        .withQName(qName)
                        .withAnnotation(tableAnnotation())
                        .withInterface(KEKROP_ENTITY_TYPE);
        KekropPlainClass ownerSnapshot = builder.build();
        builder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(ownerSnapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build());
        for (Function<KekropPlainClass, KekropPlainMethod> factory : methodFactories) {
            builder.withMethod(factory.apply(ownerSnapshot));
        }
        return builder.build();
    }

    /**
     * Builds one hook method: {@code private [static] void <name>(<parameters>)}, carrying exactly the
     * one hook annotation named by {@code hookAnnotationType} — a real compiled hook method never carries
     * a body {@link TableHandler} would read (method-body opacity), so none is built here.
     */
    @NotNull
    private static KekropPlainMethod hookMethod(
            @NotNull String name,
            @NotNull KekropComplexType hookAnnotationType,
            boolean static_,
            @NotNull KekropPlainClass ownClass,
            @NotNull KekropMethodParameter @NotNull ... parameters) {
        KekropPlainMethodBuilder methodBuilder =
                new KekropPlainMethodBuilder(name, new KekropReturnTypeBuilder(VOID_TYPE).build())
                        .withOwnClass(ownClass)
                        .withAccessLevel(AccessLevel.PRIVATE)
                        .withAnnotation(new KekropAnnotationBuilder(hookAnnotationType).build());
        if (static_) {
            methodBuilder.withModifier(KekropModifier.STATIC);
        }
        for (KekropMethodParameter parameter : parameters) {
            methodBuilder.withParameter(parameter);
        }
        return methodBuilder.build();
    }

    @NotNull
    private static KekropClassField attributeField(
            @NotNull String fieldName,
            @NotNull org.kekrop.model.ast.type.KekropType javaType,
            @NotNull KekropAnnotation attribute) {
        return new KekropClassFieldBuilder()
                .withName(fieldName)
                .withAccessLevel(AccessLevel.PRIVATE)
                .withType(javaType)
                .withAnnotation(attribute)
                .build();
    }

    @NotNull
    private static KekropAnnotationBuilder attributeAnnotationBuilder(@NotNull ColumnType type) {
        return new KekropAnnotationBuilder(ATTRIBUTE_TYPE)
                .withParameter(
                        "type",
                        DB_TYPE_ENUM_TYPE,
                        new KekropEnumConstantRefBuilder()
                                .withEnumType(DB_TYPE_ENUM_TYPE)
                                .withConstantName(type.name())
                                .build());
    }

    @NotNull
    private static KekropAnnotation tableAnnotation() {
        return new KekropAnnotationBuilder(TABLE_TYPE).build();
    }

    /**
     * Builds a {@code @Table} annotation carrying explicit {@code createdAt}/{@code updatedAt} boolean
     * values — used to exercise the reserved-name validation's conditional-on-flag
     * behavior at the hand-built-model level.
     */
    @NotNull
    private static KekropAnnotation tableAnnotationWithTimestamps(
            boolean createdAt, boolean updatedAt) {
        return new KekropAnnotationBuilder(TABLE_TYPE)
                .withParameter("createdAt", BOOLEAN_PRIMITIVE_TYPE, createdAt)
                .withParameter("updatedAt", BOOLEAN_PRIMITIVE_TYPE, updatedAt)
                .build();
    }

    /**
     * Builds a {@code @Table} annotation carrying an explicit {@code externalId} boolean value
     * — used to exercise the reserved-name validation's conditional-on-flag behavior at
     * the hand-built-model level, mirroring {@link #tableAnnotationWithTimestamps(boolean, boolean)}.
     */
    @NotNull
    private static KekropAnnotation tableAnnotationWithExternalId(boolean externalId) {
        return new KekropAnnotationBuilder(TABLE_TYPE)
                .withParameter("externalId", BOOLEAN_PRIMITIVE_TYPE, externalId)
                .build();
    }

    @NotNull
    private static KekropAnnotation tableAnnotationWithIndexes(
            @NotNull Object @NotNull ... indexes) {
        // The helper's own varargs parameter is Object, not KekropAnnotation: passing it straight
        // through to KekropGenericList.of(T...) infers T = Object, so the call is an exact varargs
        // match — no cast, no local variable, no explicit type argument needed at either site.
        return new KekropAnnotationBuilder(TABLE_TYPE)
                .withParameter("indexes", INDEX_TYPE, KekropGenericList.of(indexes))
                .build();
    }

    /**
     * A {@link Context} over a single class and a fixed set of neighbors, all backed by real model
     * instances. {@link #editClass} memoizes a real builder off {@link KekropClass#createBuilder}
     * (precedent: {@code LoggableHandlerTest}'s {@code SingleClassContext}) and {@link
     * #createClass(String)} registers a real, per-instance {@link KekropPlainClassBuilder} —
     * codegen requests both on every violation-free entity. {@link #editNeighbor(String)} still throws
     * unconditionally: {@link TableHandler} never edits a neighbor, only reads one.
     * <p>
     * {@link #editClassCalls}/{@link #createClassCalls} count invocations of the two builder-requesting
     * methods: before {@code editClass}/{@code createClass(String)}
     * threw unconditionally, which pinned the "no builder is ever requested on the violation path"
     * change-tracking invariant (see fact DATABASE-HANDLER-TRACKING-1, "Change-tracking
     * discipline") implicitly, for free, in every test in this sweep. Since both methods do real
     * work on the zero-violations path, so that free coverage is gone; {@link
     * #handleOnAViolationNeverRequestsABuilder} restores it explicitly by asserting both counters stay
     * zero on a deliberately invalid entity.
     */
    private static final class FixtureContext implements Context {
        @NotNull private final KekropClass<?> currentClass;
        @NotNull private final Map<String, KekropClass<?>> neighbors;

        @NotNull
        private final Map<String, KekropPlainClassBuilder> createdClasses = new HashMap<>();

        @Nullable private KekropClassBuilder<?, ?, ?> builder;
        private int editClassCalls;
        private int createClassCalls;

        private FixtureContext(@NotNull KekropClass<?> currentClass) {
            this(currentClass, Map.of());
        }

        private FixtureContext(
                @NotNull KekropClass<?> currentClass,
                @NotNull Map<String, KekropClass<?>> neighbors) {
            this.currentClass = currentClass;
            this.neighbors = neighbors;
        }

        @NotNull
        @Override
        public KekropClass<?> currentClass() {
            return currentClass;
        }

        @NotNull
        @Override
        public KekropClassBuilder<?, ?, ?> editClass() {
            editClassCalls++;
            if (builder == null) {
                builder = currentClass.createBuilder();
            }
            return builder;
        }

        @NotNull
        @Override
        public KekropClass<?> neighbor(@NotNull String qName) {
            KekropClass<?> neighbor = neighbors.get(qName);
            if (neighbor == null) {
                throw new EngineException("FixtureContext has no neighbor registered for " + qName);
            }
            return neighbor;
        }

        @NotNull
        @Override
        public KekropClassBuilder<?, ?, ?> editNeighbor(@NotNull String qName) {
            throw new UnsupportedOperationException(
                    "TableHandler never edits a neighbor — only reads one via neighbor(String)");
        }

        @NotNull
        @Override
        public KekropPlainClassBuilder createClass(@NotNull String qName) {
            createClassCalls++;
            if (createdClasses.containsKey(qName)) {
                throw new EngineException(
                        "FixtureContext: a class named " + qName + " was already created this run");
            }
            KekropPlainClassBuilder created = new KekropPlainClassBuilder(qName);
            createdClasses.put(qName, created);
            return created;
        }

        @NotNull
        @Override
        public List<MethodTrigger> triggeringMethods() {
            return List.of();
        }

        @Override
        public void relocateBodyToHelper(
                @NotNull KekropPlainMethod method, @NotNull String helperName) {
            throw new UnsupportedOperationException("FixtureContext relocates no bodies");
        }

        /**
         * The schema-changes scan (now dispatched from {@code
         * TableHandler#runComplete}, never {@code handle}) would answer "no such directory"
         * (an empty list) here, exactly {@link Context#listResourceNames}'s own documented "absent = empty,
         * never an exception" contract for a real {@code ClassWorld} — kept for any fixture-driven test that
         * exercises {@code runComplete} directly, though none in THIS file's own per-entity {@code handle}
         * suite ever reaches it.
         */
        @NotNull
        @Override
        public List<String> listResourceNames(@NotNull String directoryPath) {
            return List.of();
        }

        /**
         * {@code TableHandler.handle}'s own
         * zero-violations path now reads {@code kekrop.properties} (via {@code
         * ForgottenEntryOracle#assumedPhysicalTableName}) to resolve the table-name prefix for its
         * current-model accumulation. This fixture answers "no such file" (absence is data, never an
         * exception, {@link Context#readResource}'s own documented contract), so the prefix resolves to the
         * framework's own default and every existing fixture-driven test here is unaffected.
         */
        @Override
        public byte @Nullable [] readResource(@NotNull String path) {
            return null;
        }
    }
}
