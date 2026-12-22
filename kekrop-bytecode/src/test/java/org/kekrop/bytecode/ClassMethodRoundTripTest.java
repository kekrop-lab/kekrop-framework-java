package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationElement;
import java.lang.classfile.ClassFile;
import java.lang.classfile.MethodBuilder;
import java.lang.classfile.attribute.ExceptionsAttribute;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.lang.classfile.attribute.RuntimeVisibleParameterAnnotationsAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.KekropAnnotationBuilder;
import org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameter;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.interface_.KekropInterface;
import org.kekrop.model.ast.class_.interface_.KekropInterfaceBuilder;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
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

/**
 * Specification (first slice) for the <em>abstract</em>-method signature round-trip through the
 * {@link BytecodeMapper} facade: a body-less method ({@code ACC_ABSTRACT}) on a {@code KekropInterface}
 * or an abstract {@code KekropPlainClass} survives {@code read(write(model))}, and the same method in raw
 * bytecode is read and re-emitted valid. Scope is exactly the first slice of BYTECODE-METHODS-3 — descriptor (parameters +
 * return type via BYTECODE-TYPES-1), {@code throws} ({@code exceptions[]}), modifiers
 * (via BYTECODE-MODIFIERS-1 under {@code AccessContext.METHOD}), method annotations and parameter annotations — and nothing
 * else.
 * <p>
 * <strong>Out of this slice (and so out of this suite), per BYTECODE-METHODS-3:</strong> concrete method bodies and any
 * stub {@code Code}, {@code <init>} / {@code <clinit>} and the constructor/initializer subtypes,
 * instance-initializer blocks, and the {@code AnnotationDefault} attribute for
 * {@code KekropAnnotationMethod}. A method that is neither {@code ACC_ABSTRACT} nor {@code ACC_NATIVE}
 * <em>must</em> carry a {@code Code} attribute (JVMS §4.7.3), and bodies are the behavioral layer deferred
 * to a later layer — restricting the slice to abstract methods keeps it a clean structural cut, exactly parallel
 * to how the field slice kept fields to the signature.
 * <p>
 * <strong>The oracle is asserted field-by-field, NOT via {@code KekropPlainMethod.equals}.</strong> That
 * {@code equals} compares the method <em>name and parameter list ALONE</em> (a descriptor-style identity);
 * it pointedly ignores return type, {@code throws}, modifiers and annotations. So — exactly like the
 * {@code KekropClass.equals}-compares-{@code qName}-alone caveat the header tests document — a
 * round-trip here MUST verify {@code getReturnType()}, {@code getThrowableList()}, {@code getModifierList()}
 * and the annotation maps each on their own. {@link OracleCaveat} pins that weakness so the field-by-field
 * approach is justified, not incidental.
 * <p>
 * <strong>Parameter <em>names</em> are deliberately NOT asserted across the round-trip.</strong> A body-less
 * method carries parameter names only in an optional {@code MethodParameters} attribute (BYTECODE-METHODS-1), and whether
 * the first slice reads/writes that attribute is an open contract question (not decided in BYTECODE-METHODS-3). Parameter
 * <em>types</em> and <em>count</em> come straight from the descriptor and ARE in scope, so parameters are
 * verified by position + type (and by the position-keyed parameter annotations), never by name and never by
 * {@code KekropMethodParameter.equals} (which includes the name). When the {@code MethodParameters} decision
 * lands, a name-preservation test is the natural follow-up.
 * <p>
 * Every emitted {@code byte[]} passes the {@link BytecodeAssertions} JVM verifier ({@code AGENTS.md} Part 2 §1).
 */
class ClassMethodRoundTripTest {

    private static final String SERVICE_QNAME = "com.example.Service";
    private static final String SERVICE_INTERNAL_NAME = "com/example/Service";
    private static final String ANNO_QNAME = "com.example.Anno";
    private static final String ANNO_DESCRIPTOR = "Lcom/example/Anno;";
    private static final String IO_EXCEPTION_QNAME = "java.io.IOException";
    private static final String IO_EXCEPTION_INTERNAL = "java/io/IOException";

    private final BytecodeMapper mapper = new BytecodeMapper();

    // --- read(write(model)): emit a hand-built model, verify the bytes, read the method back
    // ---------

    @Nested
    class EmitThenRead {

        // BYTECODE-METHODS-3
        @Test
        void voidNoArgAbstractMethod_onInterface_roundTrips() throws Exception {

            KekropPlainMethod run = absMethodBuilder("run", voidType(), AccessLevel.PUBLIC).build();
            KekropInterface model = iface(run);

            KekropPlainMethod result = method(emitReadBack(model), "run");

            assertThat(result).as("the abstract method must survive the round-trip").isNotNull();
            assertThat(result.getReturnType().getType()).isEqualTo(voidType());
            assertThat(result.getParameterList().isEmpty()).isTrue();
            assertThat(result.getModifierList()).contains(KekropModifier.ABSTRACT);
        }

        // BYTECODE-METHODS-1
        @Test
        void abstractMethodWithParamsAndReturn_roundTripsItsDescriptor() throws Exception {

            KekropPlainMethod compute =
                    absMethodBuilder("compute", prim(SimpleTypeEnum.INT), AccessLevel.PUBLIC)
                            .withParameter(param("base", prim(SimpleTypeEnum.INT)))
                            .withParameter(param("label", type("java.lang.String")))
                            .build();
            KekropInterface model = iface(compute);

            KekropPlainMethod result = method(emitReadBack(model), "compute");

            assertThat(result).isNotNull();
            assertThat(result.getReturnType().getType()).isEqualTo(prim(SimpleTypeEnum.INT));
            // Parameters are checked by position + type only — names are out of the slice's
            // contract.
            List<KekropMethodParameter> params = params(result);
            assertThat(params).hasSize(2);
            assertThat(params.get(0).getType()).isEqualTo(prim(SimpleTypeEnum.INT));
            assertThat(params.get(1).getType()).isEqualTo(type("java.lang.String"));
        }

        // BYTECODE-METHODS-1
        @Test
        void abstractMethodThrowsClause_roundTrips() throws Exception {

            KekropPlainMethod load =
                    absMethodBuilder("load", type("java.lang.String"), AccessLevel.PUBLIC)
                            .withThrowable(type(IO_EXCEPTION_QNAME))
                            .build();
            KekropInterface model = iface(load);

            KekropPlainMethod result = method(emitReadBack(model), "load");

            assertThat(result).isNotNull();
            assertThat(throwableTypes(result)).containsExactly(type(IO_EXCEPTION_QNAME));
        }

        // BYTECODE-METHODS-3
        @Test
        void protectedAbstractMethod_onAbstractPlainClass_roundTrips() throws Exception {

            // The second carrier (BYTECODE-METHODS-3): an abstract method on an abstract plain
            // class.
            // PROTECTED is a level an interface method cannot carry, so it also pins the
            // access-level
            // decode under AccessContext.METHOD on a non-interface host.
            KekropPlainMethod render =
                    absMethodBuilder("render", voidType(), AccessLevel.PROTECTED).build();
            KekropPlainClass model = abstractClass(render);

            KekropPlainMethod result = method(emitReadBack(model), "render");

            assertThat(result).isNotNull();
            assertThat(result.getModifierList().getAccessLevel()).isEqualTo(AccessLevel.PROTECTED);
            assertThat(result.getModifierList()).contains(KekropModifier.ABSTRACT);
        }

        @Test
        void annotatedAbstractMethod_carriesItsMethodAnnotation() throws Exception {

            // The method annotation reuses the read/write pair through a RuntimeVisibleAnnotations
            // attribute on the method.
            KekropAnnotation anno =
                    new KekropAnnotationBuilder(type(ANNO_QNAME))
                            .withParameter("value", prim(SimpleTypeEnum.INT), 7)
                            .build();
            KekropPlainMethod audited =
                    absMethodBuilder("audited", voidType(), AccessLevel.PUBLIC)
                            .withAnnotation(anno)
                            .build();
            KekropInterface model = iface(audited);

            KekropPlainMethod result = method(emitReadBack(model), "audited");

            assertThat(result).isNotNull();
            assertThat(result.getAnnotationMap().get(type(ANNO_QNAME))).isEqualTo(anno);
        }

        // BYTECODE-METHODS-1
        @Test
        void abstractMethodWithParameterAnnotation_carriesItByPosition() throws Exception {

            // Parameter annotations are keyed by position (position in the
            // RuntimeVisibleParameterAnnotations attribute), so they
            // survive regardless of the parameter-name question — checked on parameter 0.
            KekropAnnotation anno = new KekropAnnotationBuilder(type(ANNO_QNAME)).build();
            KekropMethodParameter annotated =
                    new KekropMethodParameterBuilder("subject", type("java.lang.String"))
                            .withAnnotation(anno)
                            .build();
            KekropPlainMethod save =
                    absMethodBuilder("save", voidType(), AccessLevel.PUBLIC)
                            .withParameter(annotated)
                            .build();
            KekropInterface model = iface(save);

            KekropPlainMethod result = method(emitReadBack(model), "save");

            assertThat(result).isNotNull();
            assertThat(params(result)).hasSize(1);
            assertThat(params(result).getFirst().getAnnotationMap().get(type(ANNO_QNAME)))
                    .isEqualTo(anno);
        }

        // BYTECODE-METHODS-3
        @Test
        void multipleAbstractMethods_areAllPreserved() throws Exception {

            KekropPlainMethod a = absMethodBuilder("alpha", voidType(), AccessLevel.PUBLIC).build();
            KekropPlainMethod b =
                    absMethodBuilder("beta", prim(SimpleTypeEnum.BOOLEAN), AccessLevel.PUBLIC)
                            .withParameter(param("flag", prim(SimpleTypeEnum.BOOLEAN)))
                            .build();
            KekropPlainMethod c =
                    absMethodBuilder("gamma", type("java.lang.Object"), AccessLevel.PUBLIC).build();
            KekropInterface model = iface(a, b, c);

            KekropClass<?> readBack = emitReadBack(model);

            assertThat(method(readBack, "alpha")).isNotNull();
            KekropPlainMethod beta = method(readBack, "beta");
            assertThat(beta).isNotNull();
            assertThat(method(readBack, "gamma")).isNotNull();
            assertThat(beta.getReturnType().getType()).isEqualTo(prim(SimpleTypeEnum.BOOLEAN));
        }

        private KekropClass<?> emitReadBack(KekropClass<?> model) {
            byte[] bytes = mapper.write(model);
            BytecodeAssertions.assertValid(bytes);
            return mapper.read(bytes);
        }
    }

    // --- write(read(bytes)): read javac-shaped abstract-method bytes, verify model and re-emitted
    // bytes ---

    @Nested
    class ReadThenEmit {

        @Test
        void interfaceAbstractMethod_fromRawBytecode_isReadIntoTheModel() {

            byte[] bytes = rawInterfaceWithMethod(mb -> {}, "compute", "(I)I", null);

            KekropInterface model = (KekropInterface) mapper.read(bytes);

            KekropPlainMethod method = method(model, "compute");
            assertThat(method).isNotNull();
            assertThat(method.getReturnType().getType()).isEqualTo(prim(SimpleTypeEnum.INT));
            assertThat(params(method)).hasSize(1);
            assertThat(params(method).getFirst().getType()).isEqualTo(prim(SimpleTypeEnum.INT));
            assertThat(method.getModifierList()).contains(KekropModifier.ABSTRACT);
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        @Test
        void methodThrowsClause_fromRawBytecode_isRead() {

            byte[] bytes =
                    rawInterfaceWithMethod(
                            mb -> {},
                            "load",
                            "()Ljava/lang/String;",
                            new String[] {IO_EXCEPTION_INTERNAL});

            KekropInterface model = (KekropInterface) mapper.read(bytes);

            KekropPlainMethod method = method(model, "load");
            assertThat(method).isNotNull();
            assertThat(throwableTypes(method)).containsExactly(type(IO_EXCEPTION_QNAME));
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        @Test
        void methodAnnotation_fromRawBytecode_isReadOntoTheMethod() {

            byte[] bytes =
                    rawInterfaceWithMethod(
                            mb ->
                                    mb.with(
                                            RuntimeVisibleAnnotationsAttribute.of(
                                                    Annotation.of(
                                                            ClassDesc.ofDescriptor(ANNO_DESCRIPTOR),
                                                            AnnotationElement.ofInt("value", 7)))),
                            "audited",
                            "()V",
                            null);

            KekropInterface model = (KekropInterface) mapper.read(bytes);

            KekropPlainMethod method = method(model, "audited");
            assertThat(method).isNotNull();
            KekropAnnotation anno = method.getAnnotationMap().get(type(ANNO_QNAME));
            assertThat(anno).isNotNull();
            KekropAnnotationParameter valueParam = anno.getValues().get("value");
            assertThat(valueParam).isNotNull();
            assertThat(valueParam.getValue()).isEqualTo(7);
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        @Test
        void parameterAnnotation_fromRawBytecode_isReadOntoTheParameter() {

            byte[] bytes =
                    rawInterfaceWithMethod(
                            mb ->
                                    mb.with(
                                            RuntimeVisibleParameterAnnotationsAttribute.of(
                                                    List.of(
                                                            List.of(
                                                                    Annotation.of(
                                                                            ClassDesc.ofDescriptor(
                                                                                    ANNO_DESCRIPTOR)))))),
                            "save",
                            "(Ljava/lang/String;)V",
                            null);

            KekropInterface model = (KekropInterface) mapper.read(bytes);

            KekropPlainMethod method = method(model, "save");
            assertThat(method).isNotNull();
            assertThat(params(method)).hasSize(1);
            assertThat(params(method).getFirst().getAnnotationMap().get(type(ANNO_QNAME)))
                    .isNotNull();
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        // BYTECODE-METHODS-3
        @Test
        void abstractMethod_onAbstractPlainClass_fromRawBytecode_isRead() {

            byte[] bytes = rawAbstractClassWithMethod(mb -> {}, "render", "()V", null);

            KekropPlainClass model = (KekropPlainClass) mapper.read(bytes);

            KekropPlainMethod method = method(model, "render");
            assertThat(method).isNotNull();
            assertThat(method.getReturnType().getType()).isEqualTo(voidType());
            assertThat(method.getModifierList()).contains(KekropModifier.ABSTRACT);
            BytecodeAssertions.assertValid(mapper.write(model));
        }
    }

    // --- the translator holds no state between calls (cross-cutting contract)
    // ------------------------

    @Nested
    class Statelessness {

        @Test
        void sameInstance_readsTwoInterfacesWithDifferentMethodsIndependently() {

            byte[] firstBytes = rawNamedInterfaceWithMethod("com/example/First", "alpha", "()V");
            byte[] secondBytes = rawNamedInterfaceWithMethod("com/example/Second", "beta", "(I)I");

            KekropInterface first = (KekropInterface) mapper.read(firstBytes);
            KekropInterface second = (KekropInterface) mapper.read(secondBytes);

            // No bleed-through: each interface carries only its own single method.
            assertThat(method(first, "alpha")).isNotNull();
            assertThat(method(first, "beta")).isNull();
            assertThat(method(second, "beta")).isNotNull();
            assertThat(method(second, "alpha")).isNull();
        }
    }

    // --- why the oracle is field-by-field: KekropPlainMethod.equals is name + params only
    // ------------

    @Nested
    class OracleCaveat {

        @Test
        void methodIdentityIsNameAndParametersAlone_soSignatureMustBeAssertedField_byField()
                throws Exception {

            // Two methods identical in name and parameters but differing in return type AND throws
            // are
            // still equal() — the proof that a round-trip cannot lean on .equals to catch a dropped
            // return type or throws clause. This is a model-only invariant (independent of
            // annotation support).
            KekropPlainMethod intReturning =
                    new KekropPlainMethodBuilder("f")
                            .withReturnType(prim(SimpleTypeEnum.INT))
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withOwnClass(owner())
                            .build();
            KekropPlainMethod stringReturning =
                    new KekropPlainMethodBuilder("f")
                            .withReturnType(type("java.lang.String"))
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withThrowable(type(IO_EXCEPTION_QNAME))
                            .withOwnClass(owner())
                            .build();

            assertThat(intReturning)
                    .as("name+params identity: return type and throws are invisible to equals")
                    .isEqualTo(stringReturning);
        }
    }

    // === fixtures
    // ===================================================================================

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

    private static KekropPlainClass abstractClass(KekropPlainMethod... methods) throws Exception {
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder(SERVICE_QNAME)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.ABSTRACT);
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

    // === raw, javac-shaped bytecode (independent of our own emitter)
    // ================================

    /** A minimal public interface declaring exactly one abstract method. */
    private static byte[] rawInterfaceWithMethod(
            Consumer<MethodBuilder> body, String name, String descriptor, String[] exceptions) {
        return rawTypeWithMethod(
                SERVICE_INTERNAL_NAME,
                ClassFile.ACC_PUBLIC | ClassFile.ACC_ABSTRACT | ClassFile.ACC_INTERFACE,
                body,
                name,
                descriptor,
                exceptions);
    }

    /** A minimal public abstract class declaring exactly one abstract method. */
    private static byte[] rawAbstractClassWithMethod(
            Consumer<MethodBuilder> body, String name, String descriptor, String[] exceptions) {
        return rawTypeWithMethod(
                SERVICE_INTERNAL_NAME,
                ClassFile.ACC_PUBLIC | ClassFile.ACC_ABSTRACT | ClassFile.ACC_SUPER,
                body,
                name,
                descriptor,
                exceptions);
    }

    /** A named public interface with one abstract method, used to prove read-calls do not share state. */
    private static byte[] rawNamedInterfaceWithMethod(
            String internalName, String methodName, String descriptor) {
        return rawTypeWithMethod(
                internalName,
                ClassFile.ACC_PUBLIC | ClassFile.ACC_ABSTRACT | ClassFile.ACC_INTERFACE,
                mb -> {},
                methodName,
                descriptor,
                null);
    }

    private static byte[] rawTypeWithMethod(
            String internalName,
            int classFlags,
            Consumer<MethodBuilder> body,
            String name,
            String descriptor,
            String[] exceptions) {
        return ClassFile.of()
                .build(
                        ClassDesc.ofInternalName(internalName),
                        clb -> {
                            clb.withVersion(ClassFile.JAVA_21_VERSION, 0);
                            clb.withFlags(classFlags);
                            clb.withSuperclass(ConstantDescs.CD_Object);
                            clb.withMethod(
                                    name,
                                    MethodTypeDesc.ofDescriptor(descriptor),
                                    ClassFile.ACC_PUBLIC | ClassFile.ACC_ABSTRACT,
                                    mb -> {
                                        if (exceptions != null) {
                                            ClassDesc[] thrown = new ClassDesc[exceptions.length];
                                            for (int i = 0; i < exceptions.length; i++) {
                                                thrown[i] = ClassDesc.ofInternalName(exceptions[i]);
                                            }
                                            mb.with(ExceptionsAttribute.ofSymbols(thrown));
                                        }
                                        body.accept(mb);
                                    });
                        });
    }

    // === helpers
    // ====================================================================================

    /** Finds a declared plain method by name, or {@code null} if absent. */
    private static KekropPlainMethod method(KekropClass<?> clazz, String name) {
        for (KekropMethod candidate : clazz.getDeclaredMethods()) {
            if (candidate instanceof KekropPlainMethod plain && plain.getName().equals(name)) {
                return plain;
            }
        }
        return null;
    }

    private static List<KekropMethodParameter> params(KekropPlainMethod method) {
        List<KekropMethodParameter> result = new ArrayList<>();
        for (KekropMethodParameter parameter : method.getParameterList()) {
            result.add(parameter);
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

    private static KekropComplexType type(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static KekropType prim(SimpleTypeEnum kind) {
        return new KekropSimpleTypeBuilder().withType(kind).build();
    }

    private static KekropType voidType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.VOID).build();
    }
}
