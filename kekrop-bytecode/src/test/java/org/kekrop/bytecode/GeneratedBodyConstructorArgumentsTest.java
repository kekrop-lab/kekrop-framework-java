package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.MethodModel;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.InvokeInstruction;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.binaryoperation.BinaryOperationExpressionBuilder;
import org.kekrop.model.ast.expression.conditional.ConditionalExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.long_.LongLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.null_.NullExpressionBuilder;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.methodparam.MethodParameterReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
import org.kekrop.model.ast.expression.operator.BinaryOperator;
import org.kekrop.model.ast.field.localvar.KekropLocalVariableBuilder;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.method.constructor.KekropConstructor;
import org.kekrop.model.ast.method.constructor.KekropConstructorBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.superconstructorinvocation.SuperConstructorInvocationBuilder;
import org.kekrop.model.ast.statement.thisconstructorinvocation.ThisConstructorInvocationBuilder;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Happy-path specification for an <strong>explicit constructor invocation with arguments</strong>
 * (BYTECODE-CONSTRUCTORS-1): {@code super(args)} / {@code this(args)} lower to
 * {@code aload_0}, the arguments left-to-right, then {@code invokespecial <target>.<init>(argDescriptors)V},
 * the descriptor being synthesised from the argument expression types exactly as {@code new T(args)} does.
 * <p>
 * The oracle is <strong>execution</strong> (BYTECODE-OPACITY-8): each test builds the model AST,
 * writes it, verifies the bytes with {@code BytecodeAssertions}, loads the class and instantiates it, then
 * reads back what the (real, compiled) base class actually received. Exercised: {@code super(args)} into a
 * base whose only constructor takes arguments, {@code this(args)} delegating to a sibling constructor, a
 * {@code long} argument pinning the category-2 slot accounting in {@code max_stack}, and the no-argument form
 * still lowering to {@code ()V} (regression guard on the default constructor).
 * <p>
 * Also pins the slice's named residual: an argument that would need a stack-map frame (a ternary, a
 * comparison, {@code &&}/{@code ||}) is rejected fail-fast, because a frame before {@code <init>} completes
 * would have to type {@code this} as {@code uninitializedThis} (BYTECODE-CONSTRUCTORS-7). That guard needs its
 * own test —
 * {@code BytecodeAssertions} does not check frames, so the defect it prevents only surfaces as a
 * {@code VerifyError} at class load.
 */
@DisplayName("super(...)/this(...) with arguments lower and execute as built")
class GeneratedBodyConstructorArgumentsTest {

    /**
     * A real (compiled) superclass whose <em>only</em> constructor takes arguments — the case a generated
     * class could not extend before constructor-argument lowering existed. The {@code long} parameter also makes every {@code super(...)}
     * against it a category-2 slot-accounting case.
     */
    public static class ArgsBase {
        private final int number;
        private final String text;
        private final long wide;

        public ArgsBase(int number, String text, long wide) {
            this.number = number;
            this.text = text;
            this.wide = wide;
        }

        // Invoked reflectively by name via read(instance, "getX"); the analyzer cannot see the
        // string-based call, so it reads as unused.
        @SuppressWarnings("unused")
        public int getNumber() {
            return number;
        }

        // Invoked reflectively by name via read(instance, "getX"); the analyzer cannot see the
        // string-based call, so it reads as unused.
        @SuppressWarnings("unused")
        public String getText() {
            return text;
        }

        // Invoked reflectively by name via read(instance, "getX"); the analyzer cannot see the
        // string-based call, so it reads as unused.
        @SuppressWarnings("unused")
        public long getWide() {
            return wide;
        }
    }

    /**
     * A real (compiled) superclass with a single {@code Object} formal — the only formal an argument whose
     * precise static type is not tracked ({@code null}/{@code this}/{@code super}, reported as
     * {@code Ljava/lang/Object;}) can resolve against under the named BYTECODE-CONSTRUCTORS-1 residual.
     */
    public static class ObjectBase {
        private final Object value;

        public ObjectBase(Object value) {
            this.value = value;
        }

        // Invoked reflectively by name via read(instance, "getValue"); the analyzer cannot see the
        // string-based call, so it reads as unused.
        @SuppressWarnings("unused")
        public Object getValue() {
            return value;
        }
    }

    private static final String BASE_NAME = ArgsBase.class.getName();
    private static final String BASE_INIT_DESCRIPTOR = "(ILjava/lang/String;J)V";
    private static final String OBJECT_BASE_NAME = ObjectBase.class.getName();
    private static final String OBJECT_BASE_INIT_DESCRIPTOR = "(Ljava/lang/Object;)V";

    // BYTECODE-CONSTRUCTORS-1, BYTECODE-CONSTRUCTORS-3
    @Test
    @DisplayName(
            "super(7, \"seven\", 11L) — the compiled base actually receives the argument values")
    void superPassesArgumentsToTheCompiledBase() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.CtorArgs_super";
        KekropPlainClass model =
                subclassOfBase(
                        binaryName,
                        new KekropConstructorBuilder()
                                .withOwnClass(owner(binaryName))
                                .withAccessLevel(AccessLevel.PUBLIC)
                                .withStatement(
                                        new SuperConstructorInvocationBuilder()
                                                .withArgument(intLiteral(7))
                                                .withArgument(stringLiteral("seven"))
                                                .withArgument(longLiteral(11L))
                                                .build())
                                .build());

        Object instance = writeAndInstantiate(binaryName, model);
        assertThat(read(instance, "getNumber")).isEqualTo(7);
        assertThat(read(instance, "getText")).isEqualTo("seven");
        assertThat(read(instance, "getWide")).isEqualTo(11L);
    }

    // BYTECODE-CONSTRUCTORS-1, BYTECODE-CONSTRUCTORS-3
    @Test
    @DisplayName(
            "this(9) — the no-arg constructor delegates to its sibling, which then calls super(...)")
    void thisDelegatesToTheSiblingConstructor() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.CtorArgs_this";
        KekropMethodParameter number = param("number", intType());
        // Sibling: Ctor(int number) { super(number, "delegated", 3L); }
        KekropConstructor sibling =
                new KekropConstructorBuilder()
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withParameter(number)
                        .withStatement(
                                new SuperConstructorInvocationBuilder()
                                        .withArgument(
                                                new MethodParameterReferenceExpressionBuilder()
                                                        .withMethodParameter(number)
                                                        .build())
                                        .withArgument(stringLiteral("delegated"))
                                        .withArgument(longLiteral(3L))
                                        .build())
                        .build();
        // Delegating: Ctor() { this(9); }
        KekropConstructor delegating =
                new KekropConstructorBuilder()
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(
                                new ThisConstructorInvocationBuilder()
                                        .withArgument(intLiteral(9))
                                        .build())
                        .build();
        KekropPlainClass model = subclassOfBase(binaryName, sibling, delegating);

        byte[] bytes = write(model);
        // this(9) targets the generated class itself, with the descriptor read off the argument
        // expression.
        assertSingleCall(bytes, "()V", internalName(binaryName), "(I)V");

        Object instance =
                new BytesClassLoader()
                        .define(binaryName, bytes)
                        .getDeclaredConstructor()
                        .newInstance();
        assertThat(read(instance, "getNumber")).isEqualTo(9);
        assertThat(read(instance, "getText")).isEqualTo("delegated");
        assertThat(read(instance, "getWide")).isEqualTo(3L);
    }

    // BYTECODE-CONSTRUCTORS-1
    @Test
    @DisplayName("a long argument counts two slots: max_stack is 5 for super(int, String, long)")
    void categoryTwoArgumentWidensMaxStack() {
        String binaryName = "org.kekrop.bytecode.generated.CtorArgs_wide";
        KekropPlainClass model =
                subclassOfBase(
                        binaryName,
                        new KekropConstructorBuilder()
                                .withOwnClass(owner(binaryName))
                                .withAccessLevel(AccessLevel.PUBLIC)
                                .withStatement(
                                        new SuperConstructorInvocationBuilder()
                                                .withArgument(intLiteral(1))
                                                .withArgument(stringLiteral("x"))
                                                .withArgument(longLiteral(2L))
                                                .build())
                                .build());

        byte[] bytes = write(model);
        assertSingleCall(bytes, "()V", internalName(BASE_NAME), BASE_INIT_DESCRIPTOR);
        // this (1) + int (1) + String (1) + long (2) — a category-2 value occupying one slot would
        // give 4.
        assertThat(maxStackOf(bytes, "()V")).isEqualTo(5);
    }

    // BYTECODE-CONSTRUCTORS-2
    @Test
    @DisplayName("super() with no arguments still lowers to Object.<init>()V with max_stack 1")
    void noArgumentFormIsUnchanged() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.CtorArgs_noArgs";
        KekropPlainClass model =
                new KekropPlainClassBuilder()
                        .withQName(binaryName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withOwnClass(owner(binaryName))
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withStatement(
                                                new SuperConstructorInvocationBuilder().build())
                                        .build())
                        .build();

        byte[] bytes = write(model);
        assertSingleCall(bytes, "()V", "java/lang/Object", "()V");
        assertThat(maxStackOf(bytes, "()V")).isEqualTo(1);
        assertThat(
                        new BytesClassLoader()
                                .define(binaryName, bytes)
                                .getDeclaredConstructor()
                                .newInstance())
                .isNotNull();
    }

    // BYTECODE-CONSTRUCTORS-5
    @Test
    @DisplayName(
            "a branching argument (a ternary) fails fast — a frame before <init> needs uninitializedThis")
    void branchingArgumentFailsFast() {
        String binaryName = "org.kekrop.bytecode.generated.CtorArgs_branching";
        // super(1 < 2 ? 1 : 2, "x", 0L): lowering the ternary would emit a value-merge frame while
        // `this` is
        // still uninitialized on slot 0 and the operand stack is non-empty — invalid, so it is
        // rejected up
        // front instead of surfacing as a VerifyError at class load.
        KekropPlainClass model =
                subclassOfBase(
                        binaryName,
                        new KekropConstructorBuilder()
                                .withOwnClass(owner(binaryName))
                                .withAccessLevel(AccessLevel.PUBLIC)
                                .withStatement(
                                        new SuperConstructorInvocationBuilder()
                                                .withArgument(
                                                        new ConditionalExpressionBuilder()
                                                                .withCondition(
                                                                        new BinaryOperationExpressionBuilder()
                                                                                .withLeft(
                                                                                        intLiteral(
                                                                                                1))
                                                                                .withOperator(
                                                                                        BinaryOperator
                                                                                                .LESS)
                                                                                .withRight(
                                                                                        intLiteral(
                                                                                                2))
                                                                                .build())
                                                                .withTrueExpression(intLiteral(1))
                                                                .withFalseExpression(intLiteral(2))
                                                                .build())
                                                .withArgument(stringLiteral("x"))
                                                .withArgument(longLiteral(0L))
                                                .build())
                                .build());

        assertThatThrownBy(() -> new BytecodeMapper().write(model))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining("that needs a stack-map frame")
                .hasMessageContaining("super(...)/this(...)")
                .hasMessageContaining("uninitializedThis");
    }

    @Test
    @DisplayName(
            "this() -> this(int) -> this(int, String) -> super(...) — a two-hop sibling chain executes")
    void thisChainDelegatesThroughTwoHops() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.CtorArgs_thisChain";
        KekropMethodParameter number = param("number", intType());
        KekropMethodParameter text = param("text", stringType());
        // Ctor(int number, String text) { super(number, text, 5L); }
        KekropConstructor base =
                new KekropConstructorBuilder()
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withParameter(number)
                        .withParameter(text)
                        .withStatement(
                                new SuperConstructorInvocationBuilder()
                                        .withArgument(reference(number))
                                        .withArgument(reference(text))
                                        .withArgument(longLiteral(5L))
                                        .build())
                        .build();
        KekropMethodParameter middleNumber = param("number", intType());
        // Ctor(int number) { this(number, "chained"); }
        KekropConstructor middle =
                new KekropConstructorBuilder()
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withParameter(middleNumber)
                        .withStatement(
                                new ThisConstructorInvocationBuilder()
                                        .withArgument(reference(middleNumber))
                                        .withArgument(stringLiteral("chained"))
                                        .build())
                        .build();
        // Ctor() { this(4); }
        KekropConstructor entry =
                new KekropConstructorBuilder()
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(
                                new ThisConstructorInvocationBuilder()
                                        .withArgument(intLiteral(4))
                                        .build())
                        .build();

        byte[] bytes = write(subclassOfBase(binaryName, base, middle, entry));
        // Each hop targets the next descriptor in the chain; only the last one reaches the compiled
        // base.
        assertSingleCall(bytes, "()V", internalName(binaryName), "(I)V");
        assertSingleCall(bytes, "(I)V", internalName(binaryName), "(ILjava/lang/String;)V");
        assertSingleCall(
                bytes, "(ILjava/lang/String;)V", internalName(BASE_NAME), BASE_INIT_DESCRIPTOR);

        Object instance =
                new BytesClassLoader()
                        .define(binaryName, bytes)
                        .getDeclaredConstructor()
                        .newInstance();
        assertThat(read(instance, "getNumber")).isEqualTo(4);
        assertThat(read(instance, "getText")).isEqualTo("chained");
        assertThat(read(instance, "getWide")).isEqualTo(5L);
    }

    @Test
    @DisplayName(
            "super(new Object()) — a reference argument built by a nested new reaches the base")
    void referenceArgumentFromNestedNew() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.CtorArgs_newArgument";
        KekropPlainClass model =
                subclassOfObjectBase(
                        binaryName,
                        new NewExpressionBuilder()
                                .withType(complexType("java.lang.Object"))
                                .build());

        byte[] bytes = write(model);
        // The nested `new` completes its own invokespecial while the outer `this` is still
        // uninitialized.
        assertThat(maxStackOf(bytes, "()V")).isEqualTo(3);

        Object instance =
                new BytesClassLoader()
                        .define(binaryName, bytes)
                        .getDeclaredConstructor()
                        .newInstance();
        assertThat(read(instance, "getValue")).isNotNull().hasSameClassAs(new Object());
    }

    // BYTECODE-CONSTRUCTORS-3
    @Test
    @DisplayName(
            "super(null) — an untracked-type argument resolves against an Object formal (BYTECODE-CONSTRUCTORS-3)")
    void nullArgumentResolvesAgainstAnObjectFormal() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.CtorArgs_nullArgument";
        KekropPlainClass model =
                subclassOfObjectBase(binaryName, new NullExpressionBuilder().build());

        byte[] bytes = write(model);
        // `null` is reported as Ljava/lang/Object; — which is exactly why only an Object formal
        // links.
        assertSingleCall(bytes, "()V", internalName(OBJECT_BASE_NAME), OBJECT_BASE_INIT_DESCRIPTOR);

        Object instance =
                new BytesClassLoader()
                        .define(binaryName, bytes)
                        .getDeclaredConstructor()
                        .newInstance();
        assertThat(read(instance, "getValue")).isNull();
    }

    // BYTECODE-CONSTRUCTORS-5
    @Test
    @DisplayName("a comparison argument fails fast — the guard is not limited to the ternary")
    void comparisonArgumentFailsFast() {
        // super(1 < 2, ...): materialising a boolean as a value needs the same merge frame a
        // ternary does.
        assertThatThrownBy(() ->
                        new BytecodeMapper()
                                .write(
                                        subclassOfBaseWithFirstArgument(
                                                "org.kekrop.bytecode.generated.CtorArgs_comparison",
                                                binary(
                                                        intLiteral(1),
                                                        BinaryOperator.LESS,
                                                        intLiteral(2)))))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining("that needs a stack-map frame")
                .hasMessageContaining("uninitializedThis");
    }

    // BYTECODE-CONSTRUCTORS-5
    @Test
    @DisplayName("an && argument fails fast — short-circuit materialisation needs a frame too")
    void shortCircuitArgumentFailsFast() {
        // super(1 < 2 && 3 < 4, ...): the skip label of the short circuit carries a frame.
        assertThatThrownBy(() ->
                        new BytecodeMapper()
                                .write(
                                        subclassOfBaseWithFirstArgument(
                                                "org.kekrop.bytecode.generated.CtorArgs_shortCircuit",
                                                binary(
                                                        binary(
                                                                intLiteral(1),
                                                                BinaryOperator.LESS,
                                                                intLiteral(2)),
                                                        BinaryOperator.AND,
                                                        binary(
                                                                intLiteral(3),
                                                                BinaryOperator.LESS,
                                                                intLiteral(4))))))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining("that needs a stack-map frame")
                .hasMessageContaining("uninitializedThis");
    }

    @Test
    @DisplayName(
            "the frame block is scoped to the arguments: a ternary elsewhere in the class still lowers")
    void frameBlockDoesNotLeakOutsideTheArgumentWindow() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.CtorArgs_frameBlockScope";
        // Ctor() { super(1, "x", 0L); }  +  int pick() { return 1 < 2 ? 10 : 20; }
        // The method shares the class (and is emitted after the constructor), so a leaked block
        // would throw.
        KekropConstructor constructor =
                new KekropConstructorBuilder()
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(
                                new SuperConstructorInvocationBuilder()
                                        .withArgument(intLiteral(1))
                                        .withArgument(stringLiteral("x"))
                                        .withArgument(longLiteral(0L))
                                        .build())
                        .build();
        KekropPlainMethod pick =
                new KekropPlainMethodBuilder("pick", new KekropReturnTypeBuilder(intType()).build())
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new ConditionalExpressionBuilder()
                                                        .withCondition(
                                                                binary(
                                                                        intLiteral(1),
                                                                        BinaryOperator.LESS,
                                                                        intLiteral(2)))
                                                        .withTrueExpression(intLiteral(10))
                                                        .withFalseExpression(intLiteral(20))
                                                        .build())
                                        .build())
                        .build();
        KekropPlainClass model =
                new KekropPlainClassBuilder()
                        .withQName(binaryName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withSuperClass(complexType(BASE_NAME))
                        .withConstructor(constructor)
                        .withMethod(pick)
                        .build();

        // Loading and running the class is the second oracle here, next to the verifier.
        Object instance = writeAndInstantiate(binaryName, model);
        assertThat(read(instance, "pick")).isEqualTo(10);
        assertThat(read(instance, "getNumber")).isEqualTo(1);
    }

    @Test
    @DisplayName(
            "the block is released by the invocation: a ternary AFTER super(...) lowers in the same body")
    void ternaryAfterTheInvocationLowersInTheSameConstructor() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.CtorArgs_afterInvocation";
        // Ctor() { super(2, "x", 0L); int pickedInsideCtor = 1 < 2 ? 10 : 20; }
        // Same frame guard as the guarded argument window — a block that were not restored would
        // throw here,
        // and once `this` is initialized the merge frame is legal, which the class load proves.
        KekropPlainClass model =
                subclassOfBase(
                        binaryName,
                        new KekropConstructorBuilder()
                                .withOwnClass(owner(binaryName))
                                .withAccessLevel(AccessLevel.PUBLIC)
                                .withStatement(
                                        new SuperConstructorInvocationBuilder()
                                                .withArgument(intLiteral(2))
                                                .withArgument(stringLiteral("x"))
                                                .withArgument(longLiteral(0L))
                                                .build())
                                .withStatement(
                                        new VariableDefinitionStatementBuilder()
                                                .withLocalVariable(
                                                        new KekropLocalVariableBuilder(
                                                                        "pickedInsideCtor",
                                                                        intType())
                                                                .build())
                                                .withInitializer(
                                                        new ConditionalExpressionBuilder()
                                                                .withCondition(
                                                                        binary(
                                                                                intLiteral(1),
                                                                                BinaryOperator.LESS,
                                                                                intLiteral(2)))
                                                                .withTrueExpression(intLiteral(10))
                                                                .withFalseExpression(intLiteral(20))
                                                                .build())
                                                .build())
                                .build());

        Object instance = writeAndInstantiate(binaryName, model);
        assertThat(read(instance, "getNumber")).isEqualTo(2);
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    /** A {@code public} class extending {@link ArgsBase} with the given constructors. */
    private static KekropPlainClass subclassOfBase(
            String binaryName, KekropConstructor... constructors) {
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder()
                        .withQName(binaryName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withSuperClass(complexType(BASE_NAME));
        for (KekropConstructor constructor : constructors) {
            builder.withConstructor(constructor);
        }
        return builder.build();
    }

    /** A {@code public} class extending {@link ObjectBase} through {@code super(value)}. */
    private static KekropPlainClass subclassOfObjectBase(
            String binaryName, KekropExpression value) {
        return new KekropPlainClassBuilder()
                .withQName(binaryName)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withSuperClass(complexType(OBJECT_BASE_NAME))
                .withConstructor(
                        new KekropConstructorBuilder()
                                .withOwnClass(owner(binaryName))
                                .withAccessLevel(AccessLevel.PUBLIC)
                                .withStatement(
                                        new SuperConstructorInvocationBuilder()
                                                .withArgument(value)
                                                .build())
                                .build())
                .build();
    }

    /** A {@link ArgsBase} subclass whose {@code super(...)} takes {@code first} in place of the int literal. */
    private static KekropPlainClass subclassOfBaseWithFirstArgument(
            String binaryName, KekropExpression first) {
        return subclassOfBase(
                binaryName,
                new KekropConstructorBuilder()
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(
                                new SuperConstructorInvocationBuilder()
                                        .withArgument(first)
                                        .withArgument(stringLiteral("x"))
                                        .withArgument(longLiteral(0L))
                                        .build())
                        .build());
    }

    /** Writes the model and asserts the bytes pass {@code BytecodeAssertions}. */
    private static byte[] write(KekropPlainClass model) {
        byte[] bytes = new BytecodeMapper().write(model);
        BytecodeAssertions.assertValid(bytes);
        return bytes;
    }

    private static Object writeAndInstantiate(String binaryName, KekropPlainClass model)
            throws Exception {
        return new BytesClassLoader()
                .define(binaryName, write(model))
                .getDeclaredConstructor()
                .newInstance();
    }

    private static Object read(Object instance, String getter) throws Exception {
        return instance.getClass().getMethod(getter).invoke(instance);
    }

    /**
     * Asserts that the constructor with {@code constructorDescriptor} holds exactly one call instruction, and
     * that it is {@code invokespecial <expectedOwner>.<init><expectedCallDescriptor>} — this pins the emitted
     * {@code <init>} descriptor independently of what merely happens to link at run time.
     */
    private static void assertSingleCall(
            byte[] bytes,
            String constructorDescriptor,
            String expectedOwner,
            String expectedCallDescriptor) {
        MethodModel constructor = methodNode(bytes, constructorDescriptor);
        List<InvokeInstruction> calls =
                constructor.code().orElseThrow().elementList().stream()
                        .filter(InvokeInstruction.class::isInstance)
                        .map(InvokeInstruction.class::cast)
                        .toList();

        assertThat(calls).hasSize(1);
        assertThat(calls.getFirst().opcode()).isEqualTo(Opcode.INVOKESPECIAL);
        assertThat(calls.getFirst().name().stringValue()).isEqualTo("<init>");
        assertThat(calls.getFirst().owner().asInternalName()).isEqualTo(expectedOwner);
        assertThat(calls.getFirst().type().stringValue()).isEqualTo(expectedCallDescriptor);
    }

    private static int maxStackOf(byte[] bytes, String constructorDescriptor) {
        return methodNode(bytes, constructorDescriptor)
                .findAttribute(Attributes.code())
                .orElseThrow()
                .maxStack();
    }

    private static MethodModel methodNode(byte[] bytes, String descriptor) {
        return ClassFile.of().parse(bytes).methods().stream()
                .filter(candidate ->
                        "<init>".equals(candidate.methodName().stringValue())
                                && descriptor.equals(candidate.methodType().stringValue()))
                .findFirst()
                .orElseThrow(() ->
                        new AssertionError(
                                "no constructor '" + descriptor + "' in the generated class"));
    }

    private static String internalName(String binaryName) {
        return binaryName.replace('.', '/');
    }

    private static KekropMethodParameter param(String name, KekropType type) {
        return new KekropMethodParameterBuilder(name, type).build();
    }

    private static KekropExpression intLiteral(int value) {
        return new IntLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropExpression longLiteral(long value) {
        return new LongLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropExpression stringLiteral(String value) {
        return new StringLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropClass<?> owner(String qName) {
        return new KekropPlainClassBuilder().withQName(qName).build();
    }

    private static KekropComplexType complexType(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static KekropType intType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build();
    }

    private static KekropType stringType() {
        return complexType("java.lang.String");
    }

    private static KekropExpression reference(KekropMethodParameter parameter) {
        return new MethodParameterReferenceExpressionBuilder()
                .withMethodParameter(parameter)
                .build();
    }

    private static KekropExpression binary(
            KekropExpression left, BinaryOperator operator, KekropExpression right) {
        return new BinaryOperationExpressionBuilder()
                .withLeft(left)
                .withOperator(operator)
                .withRight(right)
                .build();
    }

    /** A minimal class loader that defines a class from a byte array. */
    private static final class BytesClassLoader extends ClassLoader {
        Class<?> define(String binaryName, byte[] bytes) {
            return defineClass(binaryName, bytes, 0, bytes.length);
        }
    }
}
