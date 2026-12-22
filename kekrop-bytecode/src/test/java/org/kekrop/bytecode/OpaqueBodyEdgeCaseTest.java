package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.lang.classfile.ClassBuilder;
import java.lang.classfile.ClassFile;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.Label;
import java.lang.classfile.attribute.ExceptionsAttribute;
import java.lang.classfile.attribute.MethodParameterInfo;
import java.lang.classfile.attribute.MethodParametersAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.lang.reflect.Method;
import java.util.Optional;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.interface_.KekropInterface;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.method.constructor.KekropConstructor;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.statement.unparsed.UnparsedStatement;

/**
 * Edge-case specification for the <strong>opaque method body</strong> machinery, complementing
 * {@link OpaqueBodyRoundTripTest} (the happy path). These tests deliberately stress the parts the
 * happy-path fixture does not exercise: the {@code name + descriptor} key that disambiguates overloads,
 * non-trivial method bodies that carry a {@code StackMapTable} or an exception table (which the verbatim
 * copy must preserve un-re-encoded), reference/array/wide parameter descriptors, parameterized and
 * throwing constructors, the absence of a {@code <clinit>}, the no-opaque-body fast path, statelessness
 * of the facade, and the carrier boundary (only a plain class is the carrier).
 * <p>
 * Per BYTECODE-OPACITY-8 the oracle for an opaque body is bytecode validity
 * ({@code BytecodeAssertions}) plus load/execute behavior — not model equality of bodies.
 */
class OpaqueBodyEdgeCaseTest {

    // --- overload disambiguation: the opaque key is name + descriptor, not name alone
    // -----------------

    // BYTECODE-OPACITY-5
    @Test
    void overloadedConcreteMethodsAreCopiedByNameAndDescriptorAndExecute() throws Exception {
        // Arrange: two methods named "add" distinguished only by their descriptor — the case that
        // proves
        // the opaque key must be name + descriptor, not name alone (a name-only key would drop one
        // body).
        String internal = "org/kekrop/bytecode/opaque/Overloads";
        byte[] original =
                publicClass(
                        internal,
                        cw -> {
                            defaultConstructor(cw);
                            method(
                                    cw,
                                    ClassFile.ACC_PUBLIC,
                                    "add",
                                    "(I)I",
                                    cob -> cob.iload(1).iconst_1().iadd().ireturn());
                            method(
                                    cw,
                                    ClassFile.ACC_PUBLIC,
                                    "add",
                                    "(II)I",
                                    cob -> cob.iload(1).iload(2).iadd().ireturn());
                        });
        BytecodeMapper mapper = new BytecodeMapper();

        // Act
        KekropClass<?> model = mapper.read(original);
        byte[] roundTripped = mapper.write(model, WriteOptions.ofOriginalBytes(original));

        // Assert (structure): both overloads survive as opaque methods.
        KekropPlainClass plain = (KekropPlainClass) model;
        assertThat(plain.getDeclaredMethods()).hasSize(2);
        for (KekropPlainMethod method : plain.getDeclaredMethods()) {
            assertThat(method.getName()).isEqualTo("add");
            assertThat(method.getStatementList().get(0)).isInstanceOf(UnparsedStatement.class);
        }

        // Assert (validity + behavior): both bodies are copied verbatim and run.
        BytecodeAssertions.assertValid(roundTripped);
        Class<?> loaded = define("org.kekrop.bytecode.opaque.Overloads", roundTripped);
        Object instance = loaded.getDeclaredConstructor().newInstance();
        assertThat(loaded.getDeclaredMethod("add", int.class).invoke(instance, 5)).isEqualTo(6);
        assertThat(loaded.getDeclaredMethod("add", int.class, int.class).invoke(instance, 5, 7))
                .isEqualTo(12);
    }

    // --- descriptor shapes: reference, array and wide (category-2) parameters
    // --------------------------

    @Test
    void referenceAndArrayParameterDescriptorsRoundTripAndExecute() throws Exception {
        // The opaque key for a method is computed from the (erased) model descriptor; it must match
        // the raw
        // descriptor in the original bytes for reference/array parameters, or the body would not be
        // copied.
        String internal = "org/kekrop/bytecode/opaque/Descriptors";
        byte[] original =
                publicClass(
                        internal,
                        cw -> {
                            defaultConstructor(cw);
                            method(
                                    cw,
                                    ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                                    "firstString",
                                    "([Ljava/lang/String;)Ljava/lang/String;",
                                    cob -> cob.aload(0).iconst_0().aaload().areturn());
                            method(
                                    cw,
                                    ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                                    "firstInt",
                                    "([I)I",
                                    cob -> cob.aload(0).iconst_0().iaload().ireturn());
                        });
        BytecodeMapper mapper = new BytecodeMapper();

        // Act
        byte[] roundTripped =
                mapper.write(mapper.read(original), WriteOptions.ofOriginalBytes(original));

        // Assert
        BytecodeAssertions.assertValid(roundTripped);
        Class<?> loaded = define("org.kekrop.bytecode.opaque.Descriptors", roundTripped);
        Object firstString =
                loaded.getDeclaredMethod("firstString", String[].class)
                        .invoke(null, (Object) new String[] {"a", "b"});
        assertThat(firstString).isEqualTo("a");
        Object firstInt =
                loaded.getDeclaredMethod("firstInt", int[].class)
                        .invoke(null, (Object) new int[] {42, 7});
        assertThat(firstInt).isEqualTo(42);
    }

    @Test
    void wideCategoryTwoParametersRoundTripAndExecute() throws Exception {
        // long/double occupy two local slots; the verbatim copy carries the body's maxs as-is, so a
        // wide
        // descriptor must round-trip without frame/maxs recomputation.
        String internal = "org/kekrop/bytecode/opaque/Wide";
        byte[] original =
                publicClass(
                        internal,
                        cw -> {
                            defaultConstructor(cw);
                            method(
                                    cw,
                                    ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                                    "addLong",
                                    "(JJ)J",
                                    cob -> cob.lload(0).lload(2).ladd().lreturn());
                        });
        BytecodeMapper mapper = new BytecodeMapper();

        // Act
        byte[] roundTripped =
                mapper.write(mapper.read(original), WriteOptions.ofOriginalBytes(original));

        // Assert
        BytecodeAssertions.assertValid(roundTripped);
        Class<?> loaded = define("org.kekrop.bytecode.opaque.Wide", roundTripped);
        assertThat(loaded.getDeclaredMethod("addLong", long.class, long.class).invoke(null, 2L, 3L))
                .isEqualTo(5L);
    }

    // --- non-trivial bodies: StackMapTable (a branch) and an exception table (try/catch)
    // --------------

    @Test
    void branchingMethodPreservesStackMapTableAndExecutes() throws Exception {
        // A conditional jump forces a StackMapTable in the original. The verbatim copy must carry
        // that
        // frame across untouched (the copy never recomputes frames).
        String internal = "org/kekrop/bytecode/opaque/Branching";
        byte[] original =
                publicClass(
                        internal,
                        cw -> {
                            defaultConstructor(cw);
                            method(
                                    cw,
                                    ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                                    "max",
                                    "(II)I",
                                    cob -> {
                                        Label elseBranch = cob.newLabel();
                                        cob.iload(0)
                                                .iload(1)
                                                .if_icmple(elseBranch)
                                                .iload(0)
                                                .ireturn()
                                                .labelBinding(elseBranch)
                                                .iload(1)
                                                .ireturn();
                                    });
                        });
        BytecodeMapper mapper = new BytecodeMapper();

        // Act
        byte[] roundTripped =
                mapper.write(mapper.read(original), WriteOptions.ofOriginalBytes(original));

        // Assert
        BytecodeAssertions.assertValid(roundTripped);
        Class<?> loaded = define("org.kekrop.bytecode.opaque.Branching", roundTripped);
        Method max2 = loaded.getDeclaredMethod("max", int.class, int.class);
        assertThat(max2.invoke(null, 3, 7)).isEqualTo(7);
        assertThat(max2.invoke(null, 9, 4)).isEqualTo(9);
    }

    @Test
    void tryCatchMethodPreservesExceptionTableAndExecutes() throws Exception {
        // The exception table (and the handler frame) is part of the opaque Code; the verbatim copy
        // must
        // preserve it so the catch still fires after the round-trip.
        String internal = "org/kekrop/bytecode/opaque/Guarded";
        byte[] original =
                publicClass(
                        internal,
                        cw -> {
                            defaultConstructor(cw);
                            method(
                                    cw,
                                    ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                                    "safeDiv",
                                    "(II)I",
                                    cob -> {
                                        Label start = cob.newLabel();
                                        Label end = cob.newLabel();
                                        Label handler = cob.newLabel();
                                        cob.exceptionCatch(
                                                        start,
                                                        end,
                                                        handler,
                                                        ClassDesc.ofInternalName(
                                                                "java/lang/ArithmeticException"))
                                                .labelBinding(start)
                                                .iload(0)
                                                .iload(1)
                                                .idiv()
                                                .ireturn()
                                                .labelBinding(end)
                                                .labelBinding(handler)
                                                .pop() // discard the caught exception
                                                .iconst_0()
                                                .ireturn();
                                    });
                        });
        BytecodeMapper mapper = new BytecodeMapper();

        // Act
        byte[] roundTripped =
                mapper.write(mapper.read(original), WriteOptions.ofOriginalBytes(original));

        // Assert
        BytecodeAssertions.assertValid(roundTripped);
        Class<?> loaded = define("org.kekrop.bytecode.opaque.Guarded", roundTripped);
        Method safeDiv = loaded.getDeclaredMethod("safeDiv", int.class, int.class);
        assertThat(safeDiv.invoke(null, 10, 2)).isEqualTo(5);
        assertThat(safeDiv.invoke(null, 10, 0)).isEqualTo(0); // caught -> 0
    }

    // --- constructors: overloads, and a throws clause
    // -------------------------------------------------

    @Test
    void overloadedConstructorsRoundTripAndExecute() throws Exception {
        // A default constructor and a parameterized one — both opaque, keyed by their (params)V
        // descriptor.
        String internal = "org/kekrop/bytecode/opaque/Ctors";
        ClassDesc self = ClassDesc.ofInternalName(internal);
        byte[] original =
                publicClass(
                        internal,
                        cw -> {
                            cw.withField("value", ConstantDescs.CD_int, ClassFile.ACC_PRIVATE);
                            defaultConstructor(cw);
                            method(
                                    cw,
                                    ClassFile.ACC_PUBLIC,
                                    "<init>",
                                    "(I)V",
                                    cob ->
                                            cob.aload(0)
                                                    .invokespecial(
                                                            ConstantDescs.CD_Object,
                                                            "<init>",
                                                            ConstantDescs.MTD_void)
                                                    .aload(0)
                                                    .iload(1)
                                                    .putfield(self, "value", ConstantDescs.CD_int)
                                                    .return_());
                            method(
                                    cw,
                                    ClassFile.ACC_PUBLIC,
                                    "getValue",
                                    "()I",
                                    cob ->
                                            cob.aload(0)
                                                    .getfield(self, "value", ConstantDescs.CD_int)
                                                    .ireturn());
                        });
        BytecodeMapper mapper = new BytecodeMapper();

        // Act
        KekropClass<?> model = mapper.read(original);
        byte[] roundTripped = mapper.write(model, WriteOptions.ofOriginalBytes(original));

        // Assert (structure): two opaque constructors with the right parameter counts.
        KekropPlainClass plain = (KekropPlainClass) model;
        assertThat(plain.getConstructorList()).hasSize(2);
        assertThat(plain.getConstructorList())
                .extracting(ctor -> ctor.getParameterList().size())
                .containsExactlyInAnyOrder(0, 1);
        for (KekropConstructor ctor : plain.getConstructorList()) {
            assertThat(ctor.getStatementList().get(0)).isInstanceOf(UnparsedStatement.class);
        }

        // Assert (behavior): both constructors run, the field is set by the int ctor and defaults
        // to 0.
        BytecodeAssertions.assertValid(roundTripped);
        Class<?> loaded = define("org.kekrop.bytecode.opaque.Ctors", roundTripped);
        Method getter = loaded.getDeclaredMethod("getValue");
        assertThat(getter.invoke(loaded.getDeclaredConstructor().newInstance())).isEqualTo(0);
        assertThat(getter.invoke(loaded.getDeclaredConstructor(int.class).newInstance(99)))
                .isEqualTo(99);
    }

    @Test
    void constructorThrowsClauseIsModeledAndRoundTrips() throws Exception {
        // A constructor declaring throws — the opaque-constructor reader captures the exceptions[];
        // the
        // verbatim copy preserves the declared throws and the class still loads and instantiates.
        String internal = "org/kekrop/bytecode/opaque/ThrowingCtor";
        byte[] original =
                publicClass(
                        internal,
                        cw ->
                                cw.withMethod(
                                        "<init>",
                                        ConstantDescs.MTD_void,
                                        ClassFile.ACC_PUBLIC,
                                        mb -> {
                                            mb.with(
                                                    ExceptionsAttribute.ofSymbols(
                                                            ClassDesc.ofInternalName(
                                                                    "java/io/IOException")));
                                            mb.withCode(cob ->
                                                    cob.aload(0)
                                                            .invokespecial(
                                                                    ConstantDescs.CD_Object,
                                                                    "<init>",
                                                                    ConstantDescs.MTD_void)
                                                            .return_());
                                        }));
        BytecodeMapper mapper = new BytecodeMapper();

        // Act
        KekropClass<?> model = mapper.read(original);
        byte[] roundTripped = mapper.write(model, WriteOptions.ofOriginalBytes(original));

        // Assert (structure): the throws clause is modeled on the opaque constructor.
        KekropConstructor ctorModel = ((KekropPlainClass) model).getConstructorList().get(0);
        assertThat(ctorModel.getThrowableList()).hasSize(1);
        assertThat(ctorModel.getStatementList().get(0)).isInstanceOf(UnparsedStatement.class);

        // Assert (behavior): the round-tripped class loads and instantiates (the body does not
        // throw).
        BytecodeAssertions.assertValid(roundTripped);
        Class<?> loaded = define("org.kekrop.bytecode.opaque.ThrowingCtor", roundTripped);
        assertThatCode(() -> loaded.getDeclaredConstructor().newInstance())
                .doesNotThrowAnyException();
    }

    // --- absence of a static initializer
    // --------------------------------------------------------------

    @Test
    void classWithoutStaticInitializerYieldsNoStaticInitializer() throws Exception {
        // No <clinit> in the original — the model must not invent a spurious static initializer.
        String internal = "org/kekrop/bytecode/opaque/NoClinit";
        byte[] original =
                publicClass(
                        internal,
                        cw -> {
                            defaultConstructor(cw);
                            method(
                                    cw,
                                    ClassFile.ACC_PUBLIC,
                                    "identity",
                                    "(I)I",
                                    cob -> cob.iload(1).ireturn());
                        });
        BytecodeMapper mapper = new BytecodeMapper();

        // Act
        KekropClass<?> model = mapper.read(original);
        byte[] roundTripped = mapper.write(model, WriteOptions.ofOriginalBytes(original));

        // Assert
        assertThat(((KekropPlainClass) model).getStaticInitializerList()).isEmpty();
        BytecodeAssertions.assertValid(roundTripped);
    }

    // --- the no-opaque-body fast path: write(model) without bytes still works
    // -------------------------

    // BYTECODE-OPACITY-7
    @Test
    void writeWithoutBytesSucceedsWhenModelHasNoOpaqueBody() {
        // An abstract class with only an abstract (body-less) method carries no opaque body, so the
        // no-bytes overload must NOT fail-fast — fail-fast is specific to the presence of an opaque
        // body.
        String internal = "org/kekrop/bytecode/opaque/AbstractOnly";
        byte[] original =
                build(
                        internal,
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_ABSTRACT,
                        cw ->
                                cw.withMethod(
                                        "compute",
                                        MethodTypeDesc.of(ConstantDescs.CD_int),
                                        ClassFile.ACC_PUBLIC | ClassFile.ACC_ABSTRACT,
                                        mb -> {}));
        BytecodeMapper mapper = new BytecodeMapper();

        // Act
        KekropClass<?> model = mapper.read(original);

        // Assert: the no-bytes overload succeeds and the output is valid.
        byte[] written = mapper.write(model);
        BytecodeAssertions.assertValid(written);
    }

    // --- statelessness: the facade leaks no per-class state
    // ------------------------------------------

    // BYTECODE-FACADE-4
    @Test
    void mapperReusedAcrossClassesProducesIndependentResults() throws Exception {
        // Read a class WITH a <clinit> then one WITHOUT, on the same mapper: the second must not
        // inherit
        // the first's static-initializer presence (the facade is stateless and per-class).
        BytecodeMapper mapper = new BytecodeMapper();

        String withInternal = "org/kekrop/bytecode/opaque/WithClinit";
        ClassDesc withSelf = ClassDesc.ofInternalName(withInternal);
        byte[] withBytes =
                publicClass(
                        withInternal,
                        cw -> {
                            cw.withField("X", ConstantDescs.CD_int, ClassFile.ACC_STATIC);
                            method(
                                    cw,
                                    ClassFile.ACC_STATIC,
                                    "<clinit>",
                                    "()V",
                                    cob ->
                                            cob.iconst_1()
                                                    .putstatic(withSelf, "X", ConstantDescs.CD_int)
                                                    .return_());
                            defaultConstructor(cw);
                        });

        String withoutInternal = "org/kekrop/bytecode/opaque/WithoutClinit";
        byte[] withoutBytes =
                publicClass(withoutInternal, OpaqueBodyEdgeCaseTest::defaultConstructor);

        // Act
        KekropPlainClass withModel = (KekropPlainClass) mapper.read(withBytes);
        KekropPlainClass withoutModel = (KekropPlainClass) mapper.read(withoutBytes);

        // Assert: each result reflects only its own class.
        assertThat(withModel.getStaticInitializerList()).hasSize(1);
        assertThat(withoutModel.getStaticInitializerList()).isEmpty();
    }

    // --- carrier boundary: only a plain class is the carrier --------------------------------

    // BYTECODE-OPACITY-4
    @Test
    void concreteInterfaceDefaultMethodIsSkipped() {
        // The opaque-body carrier is the plain class only; a concrete (default) method on an
        // interface is out of
        // scope and skipped on read (an accepted, documented loss).
        String internal = "org/kekrop/bytecode/opaque/WithDefault";
        byte[] bytes =
                build(
                        internal,
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_INTERFACE | ClassFile.ACC_ABSTRACT,
                        cw -> {
                            cw.withMethod(
                                    "abstractOne",
                                    MethodTypeDesc.of(ConstantDescs.CD_int),
                                    ClassFile.ACC_PUBLIC | ClassFile.ACC_ABSTRACT,
                                    mb -> {});
                            concreteMethod(cw, "defaultOne");
                        });
        BytecodeMapper mapper = new BytecodeMapper();

        // Act
        KekropClass<?> model = mapper.read(bytes);

        // Assert: only the abstract method is modeled; the default (concrete) method is skipped.
        assertThat(model).isInstanceOf(KekropInterface.class);
        KekropInterface interfaceModel = (KekropInterface) model;
        assertThat(interfaceModel.getDeclaredMethods())
                .extracting(KekropPlainMethod::getName)
                .containsExactly("abstractOne");
    }

    // Pins BYTECODE-OPACITY-4
    @Test
    void concreteEnumMethodAndStaticInitializerAreSkipped() {
        byte[] bytes =
                ClassFile.of()
                        .build(
                                ClassDesc.ofInternalName("org/kekrop/bytecode/opaque/WithConcrete"),
                                cw -> {
                                    cw.withVersion(ClassFile.JAVA_21_VERSION, 0);
                                    cw.withFlags(
                                            ClassFile.ACC_PUBLIC
                                                    | ClassFile.ACC_FINAL
                                                    | ClassFile.ACC_ENUM
                                                    | ClassFile.ACC_SUPER);
                                    cw.withSuperclass(ClassDesc.ofInternalName("java/lang/Enum"));
                                    concreteMethod(cw, "helper");
                                    method(
                                            cw,
                                            ClassFile.ACC_STATIC,
                                            "<clinit>",
                                            "()V",
                                            CodeBuilder::return_);
                                });

        KekropClass<?> model = new BytecodeMapper().read(bytes);

        assertThat(model).isInstanceOf(org.kekrop.model.ast.class_.enum_.KekropEnum.class);
        assertThat(model.getDeclaredMethods()).isEmpty();
    }

    // Pins BYTECODE-OPACITY-4
    @Test
    void concreteAnnotationTypeMethodIsSkipped() {
        byte[] bytes =
                ClassFile.of()
                        .build(
                                ClassDesc.ofInternalName(
                                        "org/kekrop/bytecode/opaque/AnnoWithConcrete"),
                                cw -> {
                                    cw.withVersion(ClassFile.JAVA_21_VERSION, 0);
                                    cw.withFlags(
                                            ClassFile.ACC_PUBLIC
                                                    | ClassFile.ACC_ANNOTATION
                                                    | ClassFile.ACC_INTERFACE
                                                    | ClassFile.ACC_ABSTRACT);
                                    cw.withSuperclass(ConstantDescs.CD_Object);
                                    cw.withInterfaceSymbols(
                                            ClassDesc.ofInternalName(
                                                    "java/lang/annotation/Annotation"));
                                    concreteMethod(cw, "helper");
                                });

        KekropClass<?> model = new BytecodeMapper().read(bytes);

        assertThat(model)
                .isInstanceOf(org.kekrop.model.ast.class_.annotation.KekropAnnotationClass.class);
        assertThat(model.getDeclaredMethods()).isEmpty();
    }

    // Pins BYTECODE-METHODS-7
    @Test
    void parameterNamesFromTheMethodParametersAttributeDoNotSurviveTheRead() {
        // What javac -parameters emits: a MethodParameters attribute naming each parameter.
        byte[] bytes =
                ClassFile.of()
                        .build(
                                ClassDesc.ofInternalName("org/kekrop/bytecode/opaque/Named"),
                                cw -> {
                                    cw.withVersion(ClassFile.JAVA_21_VERSION, 0);
                                    cw.withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_SUPER);
                                    cw.withSuperclass(ConstantDescs.CD_Object);
                                    cw.withMethod(
                                            "<init>",
                                            MethodTypeDesc.of(
                                                    ConstantDescs.CD_void, ConstantDescs.CD_String),
                                            ClassFile.ACC_PUBLIC,
                                            mb -> {
                                                mb.with(
                                                        MethodParametersAttribute.of(
                                                                MethodParameterInfo.ofParameter(
                                                                        Optional.of("label"), 0)));
                                                mb.withCode(cob ->
                                                        cob.aload(0)
                                                                .invokespecial(
                                                                        ConstantDescs.CD_Object,
                                                                        "<init>",
                                                                        ConstantDescs.MTD_void)
                                                                .return_());
                                            });
                                    cw.withMethod(
                                            "add",
                                            MethodTypeDesc.of(
                                                    ConstantDescs.CD_int,
                                                    ConstantDescs.CD_int,
                                                    ConstantDescs.CD_int),
                                            ClassFile.ACC_PUBLIC,
                                            mb -> {
                                                mb.with(
                                                        MethodParametersAttribute.of(
                                                                MethodParameterInfo.ofParameter(
                                                                        Optional.of("left"), 0),
                                                                MethodParameterInfo.ofParameter(
                                                                        Optional.of("right"), 0)));
                                                mb.withCode(cob ->
                                                        cob.iload(1).iload(2).iadd().ireturn());
                                            });
                                });

        KekropPlainClass model = (KekropPlainClass) new BytecodeMapper().read(bytes);

        assertThat(model.getDeclaredMethods().get(0).getParameterList())
                .extracting(KekropMethodParameter::getName)
                .containsExactly("arg0", "arg1");
        assertThat(model.getConstructorList().get(0).getParameterList())
                .extracting(KekropMethodParameter::getName)
                .containsExactly("arg0");
    }

    private static void concreteMethod(ClassBuilder cw, String name) {
        method(cw, ClassFile.ACC_PUBLIC, name, "()I", cob -> cob.iconst_1().ireturn());
    }

    // --- helpers
    // -------------------------------------------------------------------------------------

    /** Builds a public concrete class (the original-side fixture); the caller declares its members. */
    private static byte[] publicClass(String internalName, Consumer<ClassBuilder> members) {
        return build(internalName, ClassFile.ACC_PUBLIC, members);
    }

    /** Builds a class with the given flags, extending {@code Object}; frames and maxs are computed. */
    private static byte[] build(String internalName, int flags, Consumer<ClassBuilder> members) {
        return ClassFile.of()
                .build(
                        ClassDesc.ofInternalName(internalName),
                        cw -> {
                            cw.withVersion(ClassFile.JAVA_21_VERSION, 0);
                            cw.withFlags(flags);
                            cw.withSuperclass(ConstantDescs.CD_Object);
                            members.accept(cw);
                        });
    }

    /** Declares a method with a code body built by {@code code}. */
    private static void method(
            ClassBuilder cw,
            int flags,
            String name,
            String descriptor,
            Consumer<CodeBuilder> code) {
        cw.withMethodBody(name, MethodTypeDesc.ofDescriptor(descriptor), flags, code);
    }

    /** Emits a public no-arg constructor that just calls {@code Object.<init>}. */
    private static void defaultConstructor(ClassBuilder cw) {
        method(
                cw,
                ClassFile.ACC_PUBLIC,
                "<init>",
                "()V",
                cob ->
                        cob.aload(0)
                                .invokespecial(
                                        ConstantDescs.CD_Object, "<init>", ConstantDescs.MTD_void)
                                .return_());
    }

    /** Defines a class from a byte array via a throwaway loader (each test gets its own). */
    private static Class<?> define(String binaryName, byte[] bytes) {
        return new BytesClassLoader().define(binaryName, bytes);
    }

    /** A minimal class loader that defines a class from a byte array. */
    private static final class BytesClassLoader extends ClassLoader {
        Class<?> define(String binaryName, byte[] bytes) {
            return defineClass(binaryName, bytes, 0, bytes.length);
        }
    }
}
