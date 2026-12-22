package org.kekrop.model.arch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.KekropAnnotationBuilder;
import org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameter;
import org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameterBuilder;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.annotation.KekropAnnotationClass;
import org.kekrop.model.ast.class_.annotation.KekropAnnotationClassBuilder;
import org.kekrop.model.ast.class_.enum_.KekropEnum;
import org.kekrop.model.ast.class_.enum_.KekropEnumBuilder;
import org.kekrop.model.ast.class_.enum_.KekropEnumConstant;
import org.kekrop.model.ast.class_.enum_.KekropEnumConstantBuilder;
import org.kekrop.model.ast.class_.interface_.KekropInterface;
import org.kekrop.model.ast.class_.interface_.KekropInterfaceBuilder;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.class_.record.KekropRecord;
import org.kekrop.model.ast.class_.record.KekropRecordBuilder;
import org.kekrop.model.ast.expression.list.KekropExpressionList;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpression;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.methodinv.ExternalMethodInvocationExpression;
import org.kekrop.model.ast.expression.methodinv.ExternalMethodInvocationExpressionBuilder;
import org.kekrop.model.ast.expression.methodinv.MethodInvocationExpression;
import org.kekrop.model.ast.expression.methodinv.MethodInvocationExpressionBuilder;
import org.kekrop.model.ast.expression.new_.NewExpression;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
import org.kekrop.model.ast.expression.newarr.NewArrayExpression;
import org.kekrop.model.ast.expression.newarr.NewArrayExpressionBuilder;
import org.kekrop.model.ast.expression.switch_.SwitchExpression;
import org.kekrop.model.ast.expression.switch_.SwitchExpressionBuilder;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.field.localvar.KekropLocalVariable;
import org.kekrop.model.ast.field.localvar.KekropLocalVariableBuilder;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.field.recordcomponent.KekropRecordComponent;
import org.kekrop.model.ast.field.recordcomponent.KekropRecordComponentBuilder;
import org.kekrop.model.ast.method.KekropMethod;
import org.kekrop.model.ast.method.annotationmethod.KekropAnnotationMethod;
import org.kekrop.model.ast.method.annotationmethod.KekropAnnotationMethodBuilder;
import org.kekrop.model.ast.method.constructor.KekropConstructor;
import org.kekrop.model.ast.method.constructor.KekropConstructorBuilder;
import org.kekrop.model.ast.method.instanceinit.KekropInstanceInitializer;
import org.kekrop.model.ast.method.instanceinit.KekropInstanceInitializerBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.method.staticinit.KekropStaticInitializer;
import org.kekrop.model.ast.method.staticinit.KekropStaticInitializerBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.module.descriptor.KekropModuleDescriptor;
import org.kekrop.model.ast.module.descriptor.KekropModuleDescriptorBuilder;
import org.kekrop.model.ast.module.export.KekropExport;
import org.kekrop.model.ast.module.export.KekropExportBuilder;
import org.kekrop.model.ast.module.module.KekropModule;
import org.kekrop.model.ast.module.module.KekropModuleBuilder;
import org.kekrop.model.ast.module.opening.KekropOpening;
import org.kekrop.model.ast.module.opening.KekropOpeningBuilder;
import org.kekrop.model.ast.module.provision.KekropProvision;
import org.kekrop.model.ast.module.provision.KekropProvisionBuilder;
import org.kekrop.model.ast.module.requirement.KekropRequirementBuilder;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.block.BlockStatement;
import org.kekrop.model.ast.statement.block.BlockStatementBuilder;
import org.kekrop.model.ast.statement.empty.EmptyStatementBuilder;
import org.kekrop.model.ast.statement.list.KekropStatementList;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.superconstructorinvocation.SuperConstructorInvocation;
import org.kekrop.model.ast.statement.superconstructorinvocation.SuperConstructorInvocationBuilder;
import org.kekrop.model.ast.statement.switch_.SwitchStatement;
import org.kekrop.model.ast.statement.switch_.SwitchStatementBuilder;
import org.kekrop.model.ast.statement.thisconstructorinvocation.ThisConstructorInvocation;
import org.kekrop.model.ast.statement.thisconstructorinvocation.ThisConstructorInvocationBuilder;
import org.kekrop.model.ast.statement.try_.CatchClause;
import org.kekrop.model.ast.statement.try_.TryStatement;
import org.kekrop.model.ast.statement.try_.TryStatementBuilder;
import org.kekrop.model.ast.switch_.SwitchCase;
import org.kekrop.model.ast.switch_.SwitchCaseBuilder;
import org.kekrop.model.ast.throwable.KekropThrowable;
import org.kekrop.model.ast.throwable.KekropThrowableBuilder;
import org.kekrop.model.ast.type.array.KekropArrayType;
import org.kekrop.model.ast.type.array.KekropArrayTypeBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.list.KekropTypeList;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;
import org.kekrop.model.ast.type.variable.KekropTypeVariable;
import org.kekrop.model.ast.type.variable.KekropTypeVariableBuilder;
import org.kekrop.model.ast.type.wildcard.KekropWildcardType;
import org.kekrop.model.ast.type.wildcard.KekropWildcardTypeBuilder;
import org.kekrop.model.ast.typearg.KekropTypeArgument;
import org.kekrop.model.ast.typearg.KekropTypeArgumentBuilder;
import org.kekrop.model.ast.typearg.list.KekropTypeArgumentList;
import org.kekrop.model.ast.typeparam.KekropTypeParameter;
import org.kekrop.model.ast.typeparam.KekropTypeParameterBuilder;
import org.kekrop.model.collection.list.KekropList;
import org.kekrop.model.collection.list.ReadOnlyKekropList;
import org.kekrop.model.collection.map.KekropMap;
import org.kekrop.model.collection.map.ReadOnlyKekropMap;

/**
 * Module-wide immutability ({@code seal()}) regression net. Every concrete model node that publishes
 * a {@code Kekrop*List}/{@code Kekrop*Map} must hand out a sealed collection: a caller who downcasts
 * the published {@code ReadOnly*} view back to its mutable type must not be able to mutate a finished
 * model.
 * <p>
 * The set of collection-owning nodes is discovered reflectively, and a meta-test fails if any such
 * node lacks a fixture — so a newly added collection-owning node cannot silently escape the seal net.
 * <p>
 * <b>Fixture population &amp; "teeth":</b> a fixture populates each collection it cheaply can (a
 * modifier, an annotation, a parameter, an argument, ...). This matters because most builders init a
 * collection field with the shared, already-sealed {@code empty()} singleton and only de-singletonize
 * on first mutation. A fixture that left a collection empty would therefore pass trivially (the
 * singleton is immutable) even if {@code build()} forgot to seal a populated copy. Collections that
 * are awkward to populate are left empty and verified only at the (weaker) "sealed singleton" level.
 */
@DisplayName("seal() across all collection-owning model nodes")
class SealAcrossAllNodesTest {

    /** A node factory allowed to throw the checked builder exceptions. */
    @FunctionalInterface
    private interface NodeFactory {
        Object create() throws Exception;
    }

    /**
     * Fixtures: a collection-owning model node -> a supplier of a minimal, valid instance whose
     * collection fields are populated where practical.
     */
    private static final Map<Class<?>, NodeFactory> FIXTURES = new LinkedHashMap<>();

    /**
     * Collection-owning nodes deliberately not covered, each with a reason. Currently empty: every
     * discovered collection-owning node has a fixture. The mechanism is retained so a future node that
     * genuinely cannot be exercised (e.g. no public construction path) can be documented here rather
     * than silently dropped.
     */
    private static final Set<Class<?>> EXCLUDED = Set.of();

    static {
        // --- Types -------------------------------------------------------------------------------
        FIXTURES.put(
                KekropComplexType.class,
                () ->
                        new KekropComplexTypeBuilder()
                                .withQName("com.example.T")
                                .withArgumentList(KekropTypeArgumentList.of(typeArgument()))
                                .build());
        FIXTURES.put(KekropSimpleType.class, SealAcrossAllNodesTest::intType);
        FIXTURES.put(
                KekropArrayType.class,
                () -> new KekropArrayTypeBuilder().withType(intType()).build());
        FIXTURES.put(
                KekropTypeVariable.class,
                () -> new KekropTypeVariableBuilder().withParameter(typeParameter()).build());
        FIXTURES.put(KekropWildcardType.class, () -> new KekropWildcardTypeBuilder().build());
        FIXTURES.put(KekropReturnType.class, () -> new KekropReturnTypeBuilder(intType()).build());
        FIXTURES.put(
                KekropThrowable.class,
                () -> new KekropThrowableBuilder(complexType("java.lang.Exception")).build());
        FIXTURES.put(
                KekropTypeParameter.class,
                () ->
                        new KekropTypeParameterBuilder()
                                .withName("T")
                                .withBound(typeArgument())
                                .build());
        FIXTURES.put(KekropTypeArgument.class, SealAcrossAllNodesTest::typeArgument);

        // --- Annotations -------------------------------------------------------------------------
        FIXTURES.put(KekropAnnotation.class, SealAcrossAllNodesTest::annotation);
        FIXTURES.put(
                KekropAnnotationParameter.class,
                () ->
                        new KekropAnnotationParameterBuilder()
                                .withValueType(intType())
                                .withValue(1)
                                .build());

        // --- Fields ------------------------------------------------------------------------------
        FIXTURES.put(
                KekropClassField.class,
                () ->
                        new KekropClassFieldBuilder("f", complexType("com.example.T"))
                                .withModifier(KekropModifier.FINAL)
                                .withAnnotation(annotation())
                                .build());
        FIXTURES.put(KekropMethodParameter.class, SealAcrossAllNodesTest::parameter);
        FIXTURES.put(
                KekropLocalVariable.class,
                () ->
                        new KekropLocalVariableBuilder("v", complexType("com.example.T"))
                                .withModifier(KekropModifier.FINAL)
                                .withAnnotation(annotation())
                                .build());
        FIXTURES.put(
                KekropRecordComponent.class,
                () ->
                        new KekropRecordComponentBuilder("c", complexType("com.example.T"))
                                .withAnnotation(annotation())
                                .build());

        // --- Methods -----------------------------------------------------------------------------
        FIXTURES.put(KekropPlainMethod.class, SealAcrossAllNodesTest::plainMethod);
        FIXTURES.put(
                KekropConstructor.class,
                () ->
                        new KekropConstructorBuilder()
                                .withOwnClass(owner())
                                .withAccessLevel(AccessLevel.PUBLIC)
                                .withParameter(parameter())
                                .build());
        FIXTURES.put(
                KekropStaticInitializer.class,
                () ->
                        new KekropStaticInitializerBuilder()
                                .withOwnClass(owner())
                                .withAccessLevel(AccessLevel.PUBLIC)
                                .build());
        FIXTURES.put(
                KekropInstanceInitializer.class,
                () -> new KekropInstanceInitializerBuilder().withOwnClass(owner()).build());
        FIXTURES.put(
                KekropAnnotationMethod.class,
                () ->
                        new KekropAnnotationMethodBuilder()
                                .withName("value")
                                .withReturnType(returnType())
                                .withOwnClass(owner())
                                .build());

        // --- Classes -----------------------------------------------------------------------------
        FIXTURES.put(
                KekropPlainClass.class,
                () ->
                        new KekropPlainClassBuilder()
                                .withQName("com.example.MyClass")
                                .withModifier(KekropModifier.ABSTRACT)
                                .build());
        FIXTURES.put(
                KekropInterface.class,
                () ->
                        new KekropInterfaceBuilder("com.example.Service")
                                .withAccessLevel(AccessLevel.PUBLIC)
                                .withInterface(complexType("com.example.Base"))
                                .build());
        FIXTURES.put(
                KekropEnum.class,
                () ->
                        new KekropEnumBuilder("com.example.Color")
                                .withAccessLevel(AccessLevel.PUBLIC)
                                .withInterface(complexType("com.example.Base"))
                                .build());
        FIXTURES.put(
                KekropEnumConstant.class,
                () ->
                        new KekropEnumConstantBuilder()
                                .withName("RED")
                                .withArgument(intLiteral(255))
                                .build());
        FIXTURES.put(
                KekropAnnotationClass.class,
                () ->
                        new KekropAnnotationClassBuilder("com.example.Marker")
                                .withAccessLevel(AccessLevel.PUBLIC)
                                .build());
        FIXTURES.put(
                KekropRecord.class,
                () ->
                        new KekropRecordBuilder("com.example.Point")
                                .withInterface(complexType("java.io.Serializable"))
                                .build());

        // --- Expressions -------------------------------------------------------------------------
        FIXTURES.put(
                MethodInvocationExpression.class,
                () ->
                        new MethodInvocationExpressionBuilder()
                                .withMethod(plainMethod())
                                .withArgument(intLiteral(1))
                                .build());
        FIXTURES.put(
                ExternalMethodInvocationExpression.class,
                () ->
                        new ExternalMethodInvocationExpressionBuilder()
                                .withOwnerType(complexType("java.lang.Math"))
                                .withMethodName("abs")
                                .withReturnType(returnType())
                                .withArgument(intLiteral(-1))
                                .build());
        FIXTURES.put(
                NewExpression.class,
                () ->
                        new NewExpressionBuilder()
                                .withType(complexType("java.util.ArrayList"))
                                .withArgument(intLiteral(16))
                                .build());
        FIXTURES.put(
                NewArrayExpression.class,
                () ->
                        new NewArrayExpressionBuilder()
                                .withType(intType())
                                .withDimension(intLiteral(5))
                                .withInitializer(intLiteral(1))
                                .build());
        FIXTURES.put(
                SwitchExpression.class,
                () ->
                        new SwitchExpressionBuilder()
                                .withSelector(intLiteral(1))
                                .withCase(
                                        KekropExpressionList.of(intLiteral(1)),
                                        KekropStatementList.of(emptyReturn()),
                                        false)
                                .build());

        // --- Statements --------------------------------------------------------------------------
        FIXTURES.put(
                BlockStatement.class,
                () ->
                        new BlockStatementBuilder()
                                .withStatement(new EmptyStatementBuilder().build())
                                .build());
        FIXTURES.put(
                SwitchStatement.class,
                () ->
                        new SwitchStatementBuilder()
                                .withSelector(intLiteral(1))
                                .withCase(
                                        KekropExpressionList.of(intLiteral(1)),
                                        KekropStatementList.of(new EmptyStatementBuilder().build()),
                                        false)
                                .build());
        FIXTURES.put(TryStatement.class, SealAcrossAllNodesTest::tryStatement);
        FIXTURES.put(CatchClause.class, () -> tryStatement().getCatchClauses().get(0));
        FIXTURES.put(
                SwitchCase.class,
                () ->
                        new SwitchCaseBuilder()
                                .withLabels(KekropExpressionList.of(intLiteral(1)))
                                .withStatements(KekropStatementList.of(emptyReturn()))
                                .withDefault(false)
                                .build());
        FIXTURES.put(
                SuperConstructorInvocation.class,
                () -> new SuperConstructorInvocationBuilder().withArgument(intLiteral(1)).build());
        FIXTURES.put(
                ThisConstructorInvocation.class,
                () -> new ThisConstructorInvocationBuilder().withArgument(intLiteral(1)).build());

        // --- Modules -----------------------------------------------------------------------------
        FIXTURES.put(
                KekropModule.class,
                () ->
                        new KekropModuleBuilder()
                                .withName("com.example")
                                .withDescriptor(moduleDescriptor())
                                .build());
        FIXTURES.put(KekropModuleDescriptor.class, SealAcrossAllNodesTest::moduleDescriptor);
        FIXTURES.put(
                KekropExport.class,
                () ->
                        new KekropExportBuilder()
                                .withPackageName("com.example.api")
                                .withToModule("com.client")
                                .build());
        FIXTURES.put(
                KekropOpening.class,
                () ->
                        new KekropOpeningBuilder()
                                .withPackageName("com.example.internal")
                                .withToModule("com.client")
                                .build());
        FIXTURES.put(
                KekropProvision.class,
                () ->
                        new KekropProvisionBuilder()
                                .withServiceName("com.example.Service")
                                .withImplementation("com.example.ServiceImpl")
                                .build());
    }

    private static final JavaClasses AST =
            new ClassFileImporter()
                    .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                    .importPackages("org.kekrop.model.ast");

    // Pins MODEL-SEALING-1, MODEL-SEALING-2, MODEL-SEALING-7
    @Test
    @DisplayName(
            "Every collection-owning model node must have a seal fixture (or a documented exclusion)")
    void registryCoversEveryCollectionOwningNode() {
        Set<Class<?>> owning = discoverCollectionOwningNodes();

        // A documented exclusion must still be a real, discovered node — otherwise it is stale.
        assertThat(owning)
                .as("documented exclusions must still be discovered collection-owning nodes")
                .containsAll(EXCLUDED);

        Set<String> missing =
                owning.stream()
                        .filter(c -> !FIXTURES.containsKey(c))
                        .filter(c -> !EXCLUDED.contains(c))
                        .map(Class::getName)
                        .collect(Collectors.toCollection(TreeSet::new));
        assertThat(missing).as("collection-owning model nodes without a seal fixture").isEmpty();

        Set<String> stale =
                FIXTURES.keySet().stream()
                        .filter(c -> !owning.contains(c))
                        .map(Class::getName)
                        .collect(Collectors.toCollection(TreeSet::new));
        assertThat(stale)
                .as("fixtures for classes that are no longer collection-owning nodes")
                .isEmpty();
    }

    // Pins MODEL-SEALING-1, MODEL-SEALING-2, MODEL-SEALING-7
    @TestFactory
    @DisplayName("Published collections of every fixture node must be sealed")
    List<DynamicTest> publishedCollectionsAreSealed() {
        List<DynamicTest> tests = new ArrayList<>();
        for (Map.Entry<Class<?>, NodeFactory> entry : FIXTURES.entrySet()) {
            tests.add(
                    DynamicTest.dynamicTest(
                            entry.getKey().getSimpleName(),
                            () -> {
                                Object node = entry.getValue().create();
                                List<Method> getters = collectionGetters(node.getClass());
                                assertThat(getters)
                                        .as(
                                                node.getClass().getSimpleName()
                                                        + " should expose at least one collection getter")
                                        .isNotEmpty();

                                for (Method getter : getters) {
                                    Object collection = getter.invoke(node);
                                    String where =
                                            node.getClass().getSimpleName()
                                                    + "."
                                                    + getter.getName()
                                                    + "()";

                                    assertThat(collection)
                                            .as(where + " returns a Kekrop collection")
                                            .isInstanceOfAny(KekropList.class, KekropMap.class);

                                    if (collection instanceof KekropList<?> list) {
                                        assertThat(list.isReadOnly())
                                                .as(where + " must be sealed")
                                                .isTrue();
                                        assertThatThrownBy(list::clear)
                                                .as(where + " must reject mutation after build")
                                                .isInstanceOf(UnsupportedOperationException.class);
                                    } else {
                                        KekropMap<?, ?> map = (KekropMap<?, ?>) collection;
                                        assertThat(map.isReadOnly())
                                                .as(where + " must be sealed")
                                                .isTrue();
                                        assertThatThrownBy(map::clear)
                                                .as(where + " must reject mutation after build")
                                                .isInstanceOf(UnsupportedOperationException.class);
                                    }
                                }
                            }));
        }
        return tests;
    }

    private static Set<Class<?>> discoverCollectionOwningNodes() {
        return AST.stream()
                .filter(jc -> !jc.getModifiers().contains(JavaModifier.ABSTRACT))
                .filter(jc -> !jc.isInterface())
                .filter(jc -> !jc.isEnum())
                .filter(jc -> !jc.getSimpleName().endsWith("Builder"))
                .filter(jc -> !jc.getSimpleName().endsWith("Exception"))
                .filter(jc -> !jc.isAssignableTo(ReadOnlyKekropList.class))
                .filter(jc -> !jc.isAssignableTo(ReadOnlyKekropMap.class))
                .map(JavaClass::reflect)
                .filter(SealAcrossAllNodesTest::ownsCollection)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private static boolean ownsCollection(Class<?> type) {
        return !collectionGetters(type).isEmpty();
    }

    private static List<Method> collectionGetters(Class<?> type) {
        List<Method> getters = new ArrayList<>();
        for (Method method : type.getMethods()) {
            if (method.getParameterCount() != 0) {
                continue;
            }
            Class<?> returnType = method.getReturnType();
            if (ReadOnlyKekropList.class.isAssignableFrom(returnType)
                    || ReadOnlyKekropMap.class.isAssignableFrom(returnType)) {
                getters.add(method);
            }
        }
        return getters;
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    private static KekropComplexType complexType(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static KekropSimpleType intType() {
        return new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
    }

    private static KekropTypeArgument typeArgument() {
        return new KekropTypeArgumentBuilder(complexType("java.lang.Number")).build();
    }

    private static KekropTypeParameter typeParameter() {
        return new KekropTypeParameterBuilder().withName("T").build();
    }

    private static KekropAnnotation annotation() {
        return new KekropAnnotationBuilder(complexType("com.example.Ann"))
                .withParameter("v", intType(), 1)
                .build();
    }

    private static IntLiteralExpression intLiteral(int value) {
        return new IntLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropStatement emptyReturn() {
        return new ReturnStatementBuilder().withExpression(null).build();
    }

    private static KekropClass<?> owner() {
        return new KekropPlainClassBuilder().withQName("com.example.Owner").build();
    }

    private static KekropMethodParameter parameter() {
        return new KekropMethodParameterBuilder("p", complexType("com.example.T"))
                .withModifier(KekropModifier.FINAL)
                .withAnnotation(annotation())
                .build();
    }

    private static KekropReturnType returnType() {
        return new KekropReturnTypeBuilder(intType()).build();
    }

    private static KekropMethod plainMethod() {
        return new KekropPlainMethodBuilder()
                .withName("m")
                .withReturnType(returnType())
                .withOwnClass(owner())
                .withModifier(KekropModifier.FINAL)
                .withParameter(parameter())
                .withStatement(intLiteral(1))
                .build();
    }

    private static TryStatement tryStatement() {
        return new TryStatementBuilder()
                .withTryBlock(emptyReturn())
                .withCatchClause(
                        KekropTypeList.of(complexType("java.lang.Exception")), "ex", emptyReturn())
                .build();
    }

    private static KekropModuleDescriptor moduleDescriptor() {
        return new KekropModuleDescriptorBuilder()
                .withOpen(true)
                .withRequire(new KekropRequirementBuilder().withModuleName("java.base").build())
                .withExport(new KekropExportBuilder().withPackageName("com.example.api").build())
                .withUse("com.example.Service")
                .build();
    }
}
