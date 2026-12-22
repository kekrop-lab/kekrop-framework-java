package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.classfile.ClassFile;
import java.lang.classfile.attribute.ExceptionsAttribute;
import java.lang.classfile.attribute.SignatureAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.interface_.KekropInterface;
import org.kekrop.model.ast.class_.interface_.KekropInterfaceBuilder;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.method.KekropMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.throwable.KekropThrowable;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;
import org.kekrop.model.ast.type.variable.KekropTypeVariable;
import org.kekrop.model.ast.type.variable.KekropTypeVariableBuilder;
import org.kekrop.model.ast.type.wildcard.KekropWildcardType;
import org.kekrop.model.ast.type.wildcard.KekropWildcardType.BoundType;
import org.kekrop.model.ast.type.wildcard.KekropWildcardTypeBuilder;
import org.kekrop.model.ast.typearg.KekropTypeArgument;
import org.kekrop.model.ast.typearg.KekropTypeArgumentBuilder;
import org.kekrop.model.ast.typearg.list.KekropTypeArgumentList;
import org.kekrop.model.ast.typeparam.KekropTypeParameter;
import org.kekrop.model.ast.typeparam.KekropTypeParameterBuilder;

/**
 * Specification (BYTECODE-GENERICS-1) for the <em>generic method-signature</em> round-trip through
 * the {@link BytecodeMapper} facade: a method's generic shape — formal type parameters, generic
 * parameter types and generic return type, carried by the method's {@code Signature} attribute, not its
 * (erased) descriptor — survives {@code read(write(model))}, and the same method in raw bytecode is read
 * and re-emitted valid. Carrier is {@code KekropPlainMethod} as a body-less abstract method (BYTECODE-METHODS-3), on a
 * {@code KekropInterface}. Scope is exactly the third slice of BYTECODE-GENERICS-1.
 * <p>
 * <strong>A method signature is a {@code MethodSignature}</strong> ({@code [<formals>] (params) Result
 * ^throws*}), read via {@code SignatureReader.accept(...)}. It reuses the 6.1/6.2 type machinery for each
 * type position, and adds the method's own formal type parameters.
 * <p>
 * <strong>The load-bearing 6.3 mechanic: a nested scope.</strong> A method introduces its own type
 * parameters <em>over</em> the enclosing class's, and its signature may reference both
 * ({@code interface Box<T> { <R> R map(R r, T t); }} — {@code R} is the method's, {@code T} the class's).
 * So the read scope is the class's type-parameter names (as in 6.2) <em>plus</em> the method's own formal
 * parameters (two-phase as in 6.1). The fixtures that reference a class type variable declare the host
 * with that {@code T} (the 6.1 carrier); every use-site variable is built from a name-only parameter
 * (BYTECODE-GENERICS-4, rule 2).
 * <p>
 * <strong>Type-variable descriptor erasure (write side).</strong> A parameter or return typed as a type
 * variable erases to {@code java.lang.Object} (a name-only use site carries no bound — BYTECODE-GENERICS-4 rule 2),
 * while the {@code Signature} carries the real type. The fixtures use unbounded method type parameters in
 * the emit direction, for which {@code Object} is the exact erasure; the read direction feeds genuine
 * javac-shaped bytes (where a bounded {@code <R extends Number>} erases its descriptor to {@code Number}).
 * <p>
 * <strong>Generic {@code throws} is the type-variable case, and it is a gap in the model — out of scope.</strong>
 * Exceptions cannot be parameterized, so the only generic {@code throws} form is a type variable
 * ({@code <X extends Throwable> void m() throws X} → {@code ^TX;}). But {@code KekropThrowable} holds a
 * {@code KekropComplexType} only, not a type variable, so the model cannot represent it; it is therefore
 * NOT round-tripped here. A generic method that throws a <em>concrete</em> exception is covered: javac
 * keeps that exception in {@code exceptions[]} (erased) and omits it from the signature, so it round-trips
 * via the BYTECODE-METHODS-3 path — {@link EmitThenRead#genericMethodThrowingConcreteException_roundTrips} pins that
 * coexistence.
 * <p>
 * <strong>The oracle is asserted field-by-field, NOT via {@code KekropPlainMethod.equals}</strong> — which
 * compares name + parameters alone and ignores return type, {@code throws}, modifiers and (now) type
 * parameters (BYTECODE-METHODS-3 {@code OracleCaveat}). Each test asserts {@code getTypeParameterList()},
 * {@code getReturnType().getType()}, the parameter types by position, and {@code getThrowableList()}
 * explicitly; parameter <em>names</em> are out of contract (BYTECODE-METHODS-3). Type equality is real for generics
 * ({@code KekropComplexType.equals} compares {@code argumentList}, {@code KekropTypeVariable.equals} the
 * referenced parameter, {@code KekropTypeParameter.equals} the bounds). Every emitted {@code byte[]}
 * passes the {@link BytecodeAssertions} JVM verifier.
 */
class ClassMethodGenericSignatureRoundTripTest {

    private static final String SERVICE_QNAME = "com.example.Service";
    private static final String SERVICE_INTERNAL_NAME = "com/example/Service";
    private static final String STRING = "java.lang.String";
    private static final String IO_EXCEPTION_QNAME = "java.io.IOException";
    private static final String IO_EXCEPTION_INTERNAL = "java/io/IOException";

    private final BytecodeMapper mapper = new BytecodeMapper();

    // --- read(write(model)): emit a hand-built generic method, verify the bytes, read it back
    // --------

    @Nested
    class EmitThenRead {

        // BYTECODE-GENERICS-7
        @Test
        void methodTypeParameter_withTypeVariableParamAndReturn_roundTrip() throws Exception {

            // <R> R identity(R arg) — a method-only generic; the host need not be generic.
            KekropPlainMethod identity =
                    absMethodBuilder("identity", typeVar("R"), AccessLevel.PUBLIC)
                            .withTypeParameter(typeParam("R"))
                            .withParameter(param("arg", typeVar("R")))
                            .build();
            KekropInterface model = iface(identity);

            KekropPlainMethod result = method(emitReadBack(model), "identity");

            assertThat(result).isNotNull();
            assertThat(result.getTypeParameterList()).containsExactly(typeParam("R"));
            assertThat(result.getReturnType().getType()).isEqualTo(typeVar("R"));
            assertThat(paramTypes(result)).containsExactly(typeVar("R"));
        }

        @Test
        void genericReturnType_roundTrips() throws Exception {

            KekropType listOfString = complex("java.util.List", arg(type(STRING)));
            KekropPlainMethod getAll =
                    absMethodBuilder("getAll", listOfString, AccessLevel.PUBLIC).build();
            KekropInterface model = iface(getAll);

            KekropPlainMethod result = method(emitReadBack(model), "getAll");

            assertThat(result).isNotNull();
            assertThat(result.getReturnType().getType()).isEqualTo(listOfString);
        }

        @Test
        void genericParameterType_roundTrips() throws Exception {

            KekropType listOfString = complex("java.util.List", arg(type(STRING)));
            KekropPlainMethod accept =
                    absMethodBuilder("accept", voidType(), AccessLevel.PUBLIC)
                            .withParameter(param("items", listOfString))
                            .build();
            KekropInterface model = iface(accept);

            KekropPlainMethod result = method(emitReadBack(model), "accept");

            assertThat(result).isNotNull();
            assertThat(paramTypes(result)).containsExactly(listOfString);
        }

        @Test
        void returnTypedAsEnclosingClassTypeVariable_roundTrips() throws Exception {

            // interface Box<T> { T first(); } — the return references the CLASS type variable.
            KekropPlainMethod first =
                    absMethodBuilder("first", typeVar("T"), AccessLevel.PUBLIC).build();
            KekropInterface model = genericIface(typeParam("T"), first);

            KekropPlainMethod result = method(emitReadBack(model), "first");

            assertThat(result).isNotNull();
            assertThat(result.getReturnType().getType()).isEqualTo(typeVar("T"));
        }

        // BYTECODE-GENERICS-7
        @Test
        void nestedScope_methodAndClassTypeVariables_roundTrip() throws Exception {

            // interface Box<T> { <R> R map(R r, T t); } — the signature mixes the method's own R
            // and the
            // class's T; the read scope is class-params (T) + method-params (R).
            KekropPlainMethod map =
                    absMethodBuilder("map", typeVar("R"), AccessLevel.PUBLIC)
                            .withTypeParameter(typeParam("R"))
                            .withParameter(param("r", typeVar("R")))
                            .withParameter(param("t", typeVar("T")))
                            .build();
            KekropInterface model = genericIface(typeParam("T"), map);

            KekropPlainMethod result = method(emitReadBack(model), "map");

            assertThat(result).isNotNull();
            assertThat(result.getTypeParameterList()).containsExactly(typeParam("R"));
            assertThat(result.getReturnType().getType()).isEqualTo(typeVar("R"));
            assertThat(paramTypes(result)).containsExactly(typeVar("R"), typeVar("T"));
        }

        @Test
        void boundedMethodTypeParameter_roundTrips() throws Exception {

            // <R extends Number> R bounded(R arg)
            KekropTypeParameter boundedR = typeParam("R", type("java.lang.Number"));
            KekropPlainMethod bounded =
                    absMethodBuilder("bounded", typeVar("R"), AccessLevel.PUBLIC)
                            .withTypeParameter(boundedR)
                            .withParameter(param("arg", typeVar("R")))
                            .build();
            KekropInterface model = iface(bounded);

            KekropPlainMethod result = method(emitReadBack(model), "bounded");

            assertThat(result).isNotNull();
            assertThat(result.getTypeParameterList()).containsExactly(boundedR);
            assertThat(result.getReturnType().getType()).isEqualTo(typeVar("R"));
        }

        @Test
        void genericMethodThrowingConcreteException_roundTrips() throws Exception {

            // <R> R load() throws IOException — the concrete throws stays in exceptions[] (erased)
            // and is
            // omitted from the signature, so it round-trips via the BYTECODE-METHODS-3 path
            // alongside the type parameter.
            KekropPlainMethod load =
                    absMethodBuilder("load", typeVar("R"), AccessLevel.PUBLIC)
                            .withTypeParameter(typeParam("R"))
                            .withThrowable(type(IO_EXCEPTION_QNAME))
                            .build();
            KekropInterface model = iface(load);

            KekropPlainMethod result = method(emitReadBack(model), "load");

            assertThat(result).isNotNull();
            assertThat(result.getTypeParameterList()).containsExactly(typeParam("R"));
            assertThat(result.getReturnType().getType()).isEqualTo(typeVar("R"));
            assertThat(throwableTypes(result)).containsExactly(type(IO_EXCEPTION_QNAME));
        }

        @Test
        void wildcardParameterType_roundTrips() throws Exception {

            KekropType listOfWild =
                    complex(
                            "java.util.List",
                            arg(wildcard(BoundType.EXTENDS, type("java.lang.Number"))));
            KekropPlainMethod consume =
                    absMethodBuilder("consume", voidType(), AccessLevel.PUBLIC)
                            .withParameter(param("nums", listOfWild))
                            .build();
            KekropInterface model = iface(consume);

            KekropPlainMethod result = method(emitReadBack(model), "consume");

            assertThat(result).isNotNull();
            assertThat(paramTypes(result)).containsExactly(listOfWild);
        }

        private KekropClass<?> emitReadBack(KekropClass<?> model) {
            byte[] bytes = mapper.write(model);
            BytecodeAssertions.assertValid(bytes);
            return mapper.read(bytes);
        }
    }

    // --- write(read(bytes)): read javac-shaped method signatures, verify the model and re-emitted
    // bytes -

    @Nested
    class ReadThenEmit {

        @Test
        void methodTypeParameter_fromRawBytecode_isRead() {

            byte[] bytes =
                    rawGenericInterfaceMethod(
                            null,
                            "identity",
                            "(Ljava/lang/Object;)Ljava/lang/Object;",
                            "<R:Ljava/lang/Object;>(TR;)TR;",
                            null);

            KekropInterface model = (KekropInterface) mapper.read(bytes);

            KekropPlainMethod method = method(model, "identity");
            assertThat(method).isNotNull();
            assertThat(method.getTypeParameterList()).containsExactly(typeParam("R"));
            assertThat(method.getReturnType().getType()).isEqualTo(typeVar("R"));
            assertThat(paramTypes(method)).containsExactly(typeVar("R"));
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        @Test
        void genericReturn_fromRawBytecode_isRead() {

            byte[] bytes =
                    rawGenericInterfaceMethod(
                            null,
                            "getAll",
                            "()Ljava/util/List;",
                            "()Ljava/util/List<Ljava/lang/String;>;",
                            null);

            KekropInterface model = (KekropInterface) mapper.read(bytes);

            KekropPlainMethod method = method(model, "getAll");
            assertThat(method).isNotNull();
            assertThat(method.getReturnType().getType())
                    .isEqualTo(complex("java.util.List", arg(type(STRING))));
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        // BYTECODE-GENERICS-7
        @Test
        void returnTypeVariable_fromRawBytecode_resolvesAgainstClassScope() {

            // interface Box<T> { T first(); } — the method signature ()TT; resolves T against the
            // class.
            byte[] bytes =
                    rawGenericInterfaceMethod(
                            "<T:Ljava/lang/Object;>Ljava/lang/Object;",
                            "first",
                            "()Ljava/lang/Object;",
                            "()TT;",
                            null);

            KekropInterface model = (KekropInterface) mapper.read(bytes);

            KekropPlainMethod method = method(model, "first");
            assertThat(method).isNotNull();
            assertThat(method.getReturnType().getType()).isEqualTo(typeVar("T"));
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        // BYTECODE-GENERICS-7
        @Test
        void nestedScope_fromRawBytecode_isRead() {

            byte[] bytes =
                    rawGenericInterfaceMethod(
                            "<T:Ljava/lang/Object;>Ljava/lang/Object;",
                            "map",
                            "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
                            "<R:Ljava/lang/Object;>(TR;TT;)TR;",
                            null);

            KekropInterface model = (KekropInterface) mapper.read(bytes);

            KekropPlainMethod method = method(model, "map");
            assertThat(method).isNotNull();
            assertThat(method.getTypeParameterList()).containsExactly(typeParam("R"));
            assertThat(method.getReturnType().getType()).isEqualTo(typeVar("R"));
            assertThat(paramTypes(method)).containsExactly(typeVar("R"), typeVar("T"));
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        @Test
        void boundedMethodTypeParameter_fromRawBytecode_isRead() {

            // javac erases the descriptor of <R extends Number> to Number; the signature carries R.
            byte[] bytes =
                    rawGenericInterfaceMethod(
                            null,
                            "bounded",
                            "(Ljava/lang/Number;)Ljava/lang/Number;",
                            "<R:Ljava/lang/Number;>(TR;)TR;",
                            null);

            KekropInterface model = (KekropInterface) mapper.read(bytes);

            KekropPlainMethod method = method(model, "bounded");
            assertThat(method).isNotNull();
            assertThat(method.getTypeParameterList())
                    .containsExactly(typeParam("R", type("java.lang.Number")));
            assertThat(method.getReturnType().getType()).isEqualTo(typeVar("R"));
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        @Test
        void genericMethodConcreteThrows_fromRawBytecode_keepsExceptionFromExceptionsArray() {

            // <R> R load() throws IOException: javac omits the concrete throws from the signature
            // (it stays
            // in exceptions[]); read must combine the signature (R) with the exceptions[]
            // throwable.
            byte[] bytes =
                    rawGenericInterfaceMethod(
                            null,
                            "load",
                            "()Ljava/lang/Object;",
                            "<R:Ljava/lang/Object;>()TR;",
                            new String[] {IO_EXCEPTION_INTERNAL});

            KekropInterface model = (KekropInterface) mapper.read(bytes);

            KekropPlainMethod method = method(model, "load");
            assertThat(method).isNotNull();
            assertThat(method.getTypeParameterList()).containsExactly(typeParam("R"));
            assertThat(method.getReturnType().getType()).isEqualTo(typeVar("R"));
            assertThat(throwableTypes(method)).containsExactly(type(IO_EXCEPTION_QNAME));
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        @Test
        void wildcardParameter_fromRawBytecode_isRead() {

            byte[] bytes =
                    rawGenericInterfaceMethod(
                            null,
                            "consume",
                            "(Ljava/util/List;)V",
                            "(Ljava/util/List<+Ljava/lang/Number;>;)V",
                            null);

            KekropInterface model = (KekropInterface) mapper.read(bytes);

            KekropPlainMethod method = method(model, "consume");
            assertThat(method).isNotNull();
            assertThat(paramTypes(method))
                    .containsExactly(
                            complex(
                                    "java.util.List",
                                    arg(wildcard(BoundType.EXTENDS, type("java.lang.Number")))));
            BytecodeAssertions.assertValid(mapper.write(model));
        }
    }

    // --- the translator holds no state between calls (cross-cutting contract)
    // ------------------------

    @Nested
    class Statelessness {

        @Test
        void sameInstance_readsTwoGenericMethodsIndependently() {

            byte[] firstBytes =
                    rawNamedGenericInterfaceMethod(
                            "com/example/First",
                            "alpha",
                            "()Ljava/lang/Object;",
                            "<R:Ljava/lang/Object;>()TR;");
            byte[] secondBytes =
                    rawNamedGenericInterfaceMethod(
                            "com/example/Second",
                            "beta",
                            "()Ljava/util/List;",
                            "()Ljava/util/List<Ljava/lang/String;>;");

            KekropInterface first = (KekropInterface) mapper.read(firstBytes);
            KekropInterface second = (KekropInterface) mapper.read(secondBytes);

            // No bleed-through: each method carries only its own generic shape.
            KekropPlainMethod alpha = method(first, "alpha");
            assertThat(alpha).isNotNull();
            assertThat(alpha.getTypeParameterList()).containsExactly(typeParam("R"));
            assertThat(method(first, "beta")).isNull();
            KekropPlainMethod beta = method(second, "beta");
            assertThat(beta).isNotNull();
            assertThat(beta.getTypeParameterList().isEmpty()).isTrue();
            assertThat(beta.getReturnType().getType())
                    .isEqualTo(complex("java.util.List", arg(type(STRING))));
            assertThat(method(second, "alpha")).isNull();
        }
    }

    // === fixtures: method/class builders
    // =============================================================

    private static KekropPlainMethodBuilder absMethodBuilder(
            String name, KekropType returnType, AccessLevel access) throws Exception {
        return new KekropPlainMethodBuilder(name)
                .withReturnType(returnType)
                .withAccessLevel(access)
                .withModifier(KekropModifier.ABSTRACT)
                .withOwnClass(owner());
    }

    private static KekropInterface iface(KekropPlainMethod... methods) throws Exception {
        KekropInterfaceBuilder builder =
                new KekropInterfaceBuilder(SERVICE_QNAME).withAccessLevel(AccessLevel.PUBLIC);
        for (KekropPlainMethod method : methods) {
            builder.withMethod(method);
        }
        return builder.build();
    }

    private static KekropInterface genericIface(
            KekropTypeParameter typeParameter, KekropPlainMethod... methods) throws Exception {
        KekropInterfaceBuilder builder =
                new KekropInterfaceBuilder(SERVICE_QNAME)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withTypeParameter(typeParameter);
        for (KekropPlainMethod method : methods) {
            builder.withMethod(method);
        }
        return builder.build();
    }

    /** A throwaway owning class — required by the method builder; never asserted on (equals ignores it). */
    private static KekropClass<?> owner() throws Exception {
        return new KekropPlainClassBuilder("com.example.Owner").build();
    }

    private static KekropMethodParameter param(String name, KekropType type) throws Exception {
        return new KekropMethodParameterBuilder(name, type).build();
    }

    // === fixtures: generic type model
    // ================================================================

    private static KekropComplexType type(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static KekropComplexType complex(String qName, KekropTypeArgument... args) {
        return new KekropComplexTypeBuilder()
                .withQName(qName)
                .withArgumentList(KekropTypeArgumentList.of(args))
                .build();
    }

    private static KekropTypeArgument arg(KekropType type) {
        return new KekropTypeArgumentBuilder(type).build();
    }

    private static KekropTypeParameter typeParam(String name) {
        return new KekropTypeParameterBuilder(name).build();
    }

    private static KekropTypeParameter typeParam(String name, KekropType bound) {
        return new KekropTypeParameterBuilder(name).withBound(arg(bound)).build();
    }

    /** A use of a type variable, carrying a NAME-ONLY parameter per BYTECODE-GENERICS-4 rule 2. */
    private static KekropTypeVariable typeVar(String name) {
        return new KekropTypeVariableBuilder().withParameter(typeParam(name)).build();
    }

    private static KekropWildcardType wildcard(BoundType boundType, KekropType bound) {
        return new KekropWildcardTypeBuilder()
                .withBoundType(boundType)
                .withBound(arg(bound))
                .build();
    }

    private static KekropType voidType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.VOID).build();
    }

    // === fixtures: raw, javac-shaped bytecode (independent of our own emitter)
    // ========================

    private static byte[] rawGenericInterfaceMethod(
            String classSignature,
            String methodName,
            String descriptor,
            String methodSignature,
            String[] exceptions) {
        return rawNamedGenericInterfaceMethod(
                SERVICE_INTERNAL_NAME,
                classSignature,
                methodName,
                descriptor,
                methodSignature,
                exceptions);
    }

    private static byte[] rawNamedGenericInterfaceMethod(
            String internalName, String methodName, String descriptor, String methodSignature) {
        return rawNamedGenericInterfaceMethod(
                internalName, null, methodName, descriptor, methodSignature, null);
    }

    private static byte[] rawNamedGenericInterfaceMethod(
            String internalName,
            String classSignature,
            String methodName,
            String descriptor,
            String methodSignature,
            String[] exceptions) {
        return ClassFile.of()
                .build(
                        ClassDesc.ofInternalName(internalName),
                        clb -> {
                            clb.withVersion(ClassFile.JAVA_21_VERSION, 0);
                            clb.withFlags(
                                    ClassFile.ACC_PUBLIC
                                            | ClassFile.ACC_ABSTRACT
                                            | ClassFile.ACC_INTERFACE);
                            clb.withSuperclass(ConstantDescs.CD_Object);
                            if (classSignature != null) {
                                clb.with(
                                        SignatureAttribute.of(
                                                clb.constantPool().utf8Entry(classSignature)));
                            }
                            clb.withMethod(
                                    methodName,
                                    MethodTypeDesc.ofDescriptor(descriptor),
                                    ClassFile.ACC_PUBLIC | ClassFile.ACC_ABSTRACT,
                                    mb -> {
                                        if (methodSignature != null) {
                                            mb.with(
                                                    SignatureAttribute.of(
                                                            mb.constantPool()
                                                                    .utf8Entry(methodSignature)));
                                        }
                                        if (exceptions != null) {
                                            ClassDesc[] thrown = new ClassDesc[exceptions.length];
                                            for (int i = 0; i < exceptions.length; i++) {
                                                thrown[i] = ClassDesc.ofInternalName(exceptions[i]);
                                            }
                                            mb.with(ExceptionsAttribute.ofSymbols(thrown));
                                        }
                                    });
                        });
    }

    // === helpers
    // ====================================================================================

    private static KekropPlainMethod method(KekropClass<?> clazz, String name) {
        for (KekropMethod candidate : clazz.getDeclaredMethods()) {
            if (candidate instanceof KekropPlainMethod plain && plain.getName().equals(name)) {
                return plain;
            }
        }
        return null;
    }

    private static List<KekropType> paramTypes(KekropPlainMethod method) {
        List<KekropType> result = new ArrayList<>();
        for (KekropMethodParameter parameter : method.getParameterList()) {
            result.add(parameter.getType());
        }
        return result;
    }

    private static List<KekropComplexType> throwableTypes(KekropPlainMethod method) {
        List<KekropComplexType> result = new ArrayList<>();
        for (KekropThrowable throwable : method.getThrowableList()) {
            result.add(throwable.getType());
        }
        return result;
    }
}
