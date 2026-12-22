package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationValue;
import java.lang.classfile.ClassFile;
import java.lang.classfile.MethodBuilder;
import java.lang.classfile.attribute.AnnotationDefaultAttribute;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.util.function.Consumer;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.KekropAnnotationBuilder;
import org.kekrop.model.ast.annotation.enumconstant.KekropEnumConstantRef;
import org.kekrop.model.ast.annotation.enumconstant.KekropEnumConstantRefBuilder;
import org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameter;
import org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameterBuilder;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.annotation.KekropAnnotationClass;
import org.kekrop.model.ast.class_.annotation.KekropAnnotationClassBuilder;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.method.annotationmethod.KekropAnnotationMethod;
import org.kekrop.model.ast.method.annotationmethod.KekropAnnotationMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.array.KekropArrayTypeBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Specification (BYTECODE-METHODS-4) for the <em>annotation-type member-method</em> round-trip
 * through the {@link BytecodeMapper} facade: a member of an annotation type
 * ({@code KekropAnnotationMethod} on a {@code KekropAnnotationClass}) — its name, return type, its own
 * annotations and its {@code default} value via the {@code AnnotationDefault} attribute — survives
 * {@code read(write(model))}, and the same member in raw bytecode is read and re-emitted valid. Scope is
 * exactly the second slice of BYTECODE-METHODS-4 and nothing else.
 * <p>
 * <strong>Why this slice is structural (independent of the method-body work).</strong> An annotation element is, in
 * bytecode, an {@code ABSTRACT} zero-arg interface method carrying no {@code Code} (the JLS restricts
 * annotation elements to parameterless, {@code throws}-free methods). So it falls under the same
 * body-less-method rule that made the first slice (BYTECODE-METHODS-3) safe, and it completes the structural
 * portion of method round-tripping. {@code <init>}/{@code <clinit>}, constructors, instance-initializer blocks and concrete
 * bodies all require a {@code Code} attribute and are deferred to the method-body layer — they are out of this suite.
 * <p>
 * <strong>The carrier today drops its members.</strong> Before this slice lands,
 * {@code ClassModelVisitor.buildAnnotation} never materializes methods and {@code ClassEmitter.emitMethods}
 * falls through to {@code return} for the annotation kind, so an {@code @interface}'s elements vanish on
 * both read and write. This suite pins exactly that gap closed.
 * <p>
 * <strong>The oracle is asserted field-by-field, per BYTECODE-METHODS-4.</strong> Each surviving member is checked on
 * its {@code getName()}, {@code getReturnType().getType()} and {@code getDefaultValue()} (compared as a
 * {@code KekropAnnotationParameter}, i.e. on its {@code valueType} + value list). Note
 * {@code KekropAnnotationMethod.equals} is in fact <em>richer</em> than {@code KekropPlainMethod.equals}
 * — it covers {@code name + returnType + defaultValue + ownClass} rather than name+params alone — but its
 * {@code ownClass} term is compared through {@code KekropClass.equals}, which is qName-only (the header-test
 * caveat), so {@code .equals} would silently fold in the owner stand-in the read side attaches. The
 * explicit field-by-field assertion is therefore the deliberate oracle, consistent with the rest of the
 * module. The default value's component-type rules (and their accepted losses) are inherited verbatim
 * from BYTECODE-ANNOTATIONS-1/BYTECODE-ANNOTATIONS-7 — see the empty-array case below.
 * <p>
 * Every emitted {@code byte[]} passes the {@link BytecodeAssertions} JVM verifier ({@code AGENTS.md} Part 2 §1).
 */
class AnnotationMemberRoundTripTest {

    private static final String ANNO_QNAME = "com.example.Anno";
    private static final String ANNO_INTERNAL_NAME = "com/example/Anno";
    private static final String ANNOTATION_INTERFACE = "java/lang/annotation/Annotation";
    private static final String STRING_QNAME = "java.lang.String";
    private static final String CLASS_QNAME = "java.lang.Class";
    private static final String RETENTION_QNAME = "java.lang.annotation.RetentionPolicy";
    private static final String RETENTION_DESCRIPTOR = "Ljava/lang/annotation/RetentionPolicy;";
    private static final String INNER_QNAME = "com.example.Inner";
    private static final String DEPRECATED_QNAME = "java.lang.Deprecated";
    private static final String DEPRECATED_DESCRIPTOR = "Ljava/lang/Deprecated;";

    private final BytecodeMapper mapper = new BytecodeMapper();

    // --- read(write(model)): emit a hand-built annotation, verify the bytes, read the member back
    // ---

    @Nested
    class EmitThenRead {

        @Test
        void elementWithoutDefault_roundTripsNameAndReturnType() throws Exception {

            KekropAnnotationMethod name = element("name", type(STRING_QNAME)).build();
            KekropAnnotationClass model = annotation(name);

            KekropAnnotationMethod result = member(emitReadBack(model), "name");

            assertThat(result).as("the element must survive the round-trip").isNotNull();
            assertThat(result.getReturnType().getType()).isEqualTo(type(STRING_QNAME));
            assertThat(result.getDefaultValue()).as("no default declared").isNull();
        }

        // BYTECODE-METHODS-4
        @Test
        void intElementWithDefault_roundTripsItsDefaultValue() throws Exception {

            KekropAnnotationParameter def = param(prim(SimpleTypeEnum.INT), 7);
            KekropAnnotationMethod count =
                    element("count", prim(SimpleTypeEnum.INT)).withDefaultValue(def).build();
            KekropAnnotationClass model = annotation(count);

            KekropAnnotationMethod result = member(emitReadBack(model), "count");

            assertThat(result).isNotNull();
            assertThat(result.getReturnType().getType()).isEqualTo(prim(SimpleTypeEnum.INT));
            assertThat(result.getDefaultValue()).isEqualTo(def);
        }

        @Test
        void stringElementWithDefault_roundTripsItsDefaultValue() throws Exception {

            KekropAnnotationParameter def = param(type(STRING_QNAME), "ok");
            KekropAnnotationMethod label =
                    element("label", type(STRING_QNAME)).withDefaultValue(def).build();
            KekropAnnotationClass model = annotation(label);

            KekropAnnotationMethod result = member(emitReadBack(model), "label");

            assertThat(result).isNotNull();
            assertThat(result.getDefaultValue()).isEqualTo(def);
        }

        @Test
        void classLiteralElementWithDefault_roundTripsItsDefaultValue() throws Exception {

            // A Class-valued default is carried as a KekropType whose declared value type is
            // java.lang.Class (BYTECODE-ANNOTATIONS-1, class-literal row), inside the single
            // default value.
            KekropAnnotationParameter def = param(type(CLASS_QNAME), type(STRING_QNAME));
            KekropAnnotationMethod target =
                    element("target", type(CLASS_QNAME)).withDefaultValue(def).build();
            KekropAnnotationClass model = annotation(target);

            KekropAnnotationMethod result = member(emitReadBack(model), "target");

            assertThat(result).isNotNull();
            assertThat(result.getDefaultValue()).isEqualTo(def);
        }

        @Test
        void enumElementWithDefault_roundTripsItsDefaultValue() throws Exception {

            // BYTECODE-ANNOTATIONS-4: the enum default is a name-based (enumType, constantName)
            // pair, never a live
            // Enum<?>, written/read through the AnnotationDefault attribute.
            KekropAnnotationParameter def = param(type(RETENTION_QNAME), runtimePolicy());
            KekropAnnotationMethod policy =
                    element("policy", type(RETENTION_QNAME)).withDefaultValue(def).build();
            KekropAnnotationClass model = annotation(policy);

            KekropAnnotationMethod result = member(emitReadBack(model), "policy");

            assertThat(result).isNotNull();
            assertThat(result.getDefaultValue()).isEqualTo(def);
        }

        @Test
        void arrayElementWithMultiValueDefault_roundTripsItsDefaultValue() throws Exception {

            // A 3-element default array is unambiguous (no BYTECODE-ANNOTATIONS-7 single-element
            // collapse): it round-trips
            // as a size-3 value list of the int component type.
            KekropAnnotationParameter def =
                    new KekropAnnotationParameterBuilder(prim(SimpleTypeEnum.INT))
                            .withValue(1)
                            .withValue(2)
                            .withValue(3)
                            .build();
            KekropAnnotationMethod ints =
                    element("ints", arrayOf(SimpleTypeEnum.INT)).withDefaultValue(def).build();
            KekropAnnotationClass model = annotation(ints);

            KekropAnnotationMethod result = member(emitReadBack(model), "ints");

            assertThat(result).isNotNull();
            assertThat(result.getDefaultValue()).isEqualTo(def);
        }

        @Test
        void nestedAnnotationElementWithDefault_roundTripsItsDefaultValue() throws Exception {

            KekropAnnotation nested =
                    new KekropAnnotationBuilder(type(INNER_QNAME))
                            .withParameter("v", prim(SimpleTypeEnum.INT), 5)
                            .build();
            KekropAnnotationParameter def = param(type(INNER_QNAME), nested);
            KekropAnnotationMethod inner =
                    element("inner", type(INNER_QNAME)).withDefaultValue(def).build();
            KekropAnnotationClass model = annotation(inner);

            KekropAnnotationMethod result = member(emitReadBack(model), "inner");

            assertThat(result).isNotNull();
            assertThat(result.getDefaultValue()).isEqualTo(def);
        }

        // BYTECODE-METHODS-4
        @Test
        void elementCarryingItsOwnAnnotation_roundTripsThatAnnotation() throws Exception {

            // The member's own annotation reuses the pair through a RuntimeVisibleAnnotations
            // attribute on the method
            // (BYTECODE-METHODS-4 "element's own annotations, reuse BYTECODE-ANNOTATIONS-1").
            KekropAnnotation marker = new KekropAnnotationBuilder(type(DEPRECATED_QNAME)).build();
            KekropAnnotationMethod legacy =
                    element("legacy", prim(SimpleTypeEnum.INT)).withAnnotation(marker).build();
            KekropAnnotationClass model = annotation(legacy);

            KekropAnnotationMethod result = member(emitReadBack(model), "legacy");

            assertThat(result).isNotNull();
            assertThat(result.getAnnotationMap().get(type(DEPRECATED_QNAME))).isEqualTo(marker);
        }

        // BYTECODE-METHODS-4
        @Test
        void multipleElements_oneWithDefaultOneWithout_areAllPreserved() throws Exception {

            KekropAnnotationParameter def = param(prim(SimpleTypeEnum.INT), 1);
            KekropAnnotationMethod count =
                    element("count", prim(SimpleTypeEnum.INT)).withDefaultValue(def).build();
            KekropAnnotationMethod name = element("name", type(STRING_QNAME)).build();
            KekropAnnotationClass model = annotation(count, name);

            KekropAnnotationClass readBack = emitReadBack(model);

            KekropAnnotationMethod readCount = member(readBack, "count");
            KekropAnnotationMethod readName = member(readBack, "name");
            assertThat(readCount).isNotNull();
            assertThat(readName).isNotNull();
            assertThat(readCount.getDefaultValue()).isEqualTo(def);
            assertThat(readName.getDefaultValue()).isNull();
        }

        private KekropAnnotationClass emitReadBack(KekropAnnotationClass model) {
            byte[] bytes = mapper.write(model);
            BytecodeAssertions.assertValid(bytes);
            return (KekropAnnotationClass) mapper.read(bytes);
        }
    }

    // --- write(read(bytes)): read javac-shaped annotation bytes, verify model and re-emitted bytes
    // ---

    @Nested
    class ReadThenEmit {

        @Test
        void elementWithoutDefault_fromRawBytecode_isReadWithReturnType() {

            byte[] bytes = rawAnnotationWithMember("name", "()Ljava/lang/String;", mb -> {});

            KekropAnnotationClass model = (KekropAnnotationClass) mapper.read(bytes);

            KekropAnnotationMethod member = member(model, "name");
            assertThat(member).isNotNull();
            assertThat(member.getReturnType().getType()).isEqualTo(type(STRING_QNAME));
            assertThat(member.getDefaultValue()).isNull();
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        // BYTECODE-METHODS-4
        @Test
        void intDefault_fromRawBytecode_isReadOntoTheElement() {

            byte[] bytes =
                    rawAnnotationWithMember(
                            "count",
                            "()I",
                            mb -> mb.with(AnnotationDefaultAttribute.of(AnnotationValue.ofInt(7))));

            KekropAnnotationClass model = (KekropAnnotationClass) mapper.read(bytes);

            KekropAnnotationMethod member = member(model, "count");
            assertThat(member).isNotNull();
            assertThat(member.getDefaultValue()).isEqualTo(param(prim(SimpleTypeEnum.INT), 7));
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        @Test
        void classLiteralDefault_fromRawBytecode_isReadOntoTheElement() {

            byte[] bytes =
                    rawAnnotationWithMember(
                            "target",
                            "()Ljava/lang/Class;",
                            mb ->
                                    mb.with(
                                            AnnotationDefaultAttribute.of(
                                                    AnnotationValue.ofClass(
                                                            ConstantDescs.CD_String))));

            KekropAnnotationClass model = (KekropAnnotationClass) mapper.read(bytes);

            KekropAnnotationMethod member = member(model, "target");
            assertThat(member).isNotNull();
            assertThat(member.getDefaultValue())
                    .isEqualTo(param(type(CLASS_QNAME), type(STRING_QNAME)));
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        @Test
        void enumDefault_fromRawBytecode_isReadNameBased() {

            byte[] bytes =
                    rawAnnotationWithMember(
                            "policy",
                            "()" + RETENTION_DESCRIPTOR,
                            mb ->
                                    mb.with(
                                            AnnotationDefaultAttribute.of(
                                                    AnnotationValue.ofEnum(
                                                            ClassDesc.ofDescriptor(
                                                                    RETENTION_DESCRIPTOR),
                                                            "RUNTIME"))));

            KekropAnnotationClass model = (KekropAnnotationClass) mapper.read(bytes);

            KekropAnnotationMethod member = member(model, "policy");
            assertThat(member).isNotNull();
            assertThat(member.getDefaultValue())
                    .isEqualTo(param(type(RETENTION_QNAME), runtimePolicy()));
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        @Test
        void multiElementArrayDefault_fromRawBytecode_isReadAsAValueList() {

            byte[] bytes =
                    rawAnnotationWithMember(
                            "ints",
                            "()[I",
                            mb ->
                                    mb.with(
                                            AnnotationDefaultAttribute.of(
                                                    AnnotationValue.ofArray(
                                                            AnnotationValue.ofInt(1),
                                                            AnnotationValue.ofInt(2),
                                                            AnnotationValue.ofInt(3)))));

            KekropAnnotationClass model = (KekropAnnotationClass) mapper.read(bytes);

            KekropAnnotationMethod member = member(model, "ints");
            assertThat(member).isNotNull();
            assertThat(member.getDefaultValue()).isNotNull();
            assertThat(member.getDefaultValue().getValueType().getName()).isEqualTo("int");
            assertThat(member.getDefaultValue().getValues()).containsExactly(1, 2, 3);
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        @Test
        void emptyArrayDefault_fromRawBytecode_isReadAsAnEmptyValueList() {

            // BYTECODE-ANNOTATIONS-8: an empty array carries no element, so its component type is
            // unrecoverable on
            // read (a sentinel is assigned) — only the size-0 list is asserted here, and the
            // bytecode
            // round-trip stays valid because valueType is never emitted for an empty array.
            byte[] bytes =
                    rawAnnotationWithMember(
                            "ints",
                            "()[I",
                            mb ->
                                    mb.with(
                                            AnnotationDefaultAttribute.of(
                                                    AnnotationValue.ofArray())));

            KekropAnnotationClass model = (KekropAnnotationClass) mapper.read(bytes);

            KekropAnnotationMethod member = member(model, "ints");
            assertThat(member).isNotNull();
            assertThat(member.getDefaultValue()).isNotNull();
            assertThat(member.getDefaultValue().getValues().isEmpty()).isTrue();
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        @Test
        void memberAnnotation_fromRawBytecode_isReadOntoTheElement() {

            byte[] bytes =
                    rawAnnotationWithMember(
                            "legacy",
                            "()I",
                            mb ->
                                    mb.with(
                                            RuntimeVisibleAnnotationsAttribute.of(
                                                    Annotation.of(
                                                            ClassDesc.ofDescriptor(
                                                                    DEPRECATED_DESCRIPTOR)))));

            KekropAnnotationClass model = (KekropAnnotationClass) mapper.read(bytes);

            KekropAnnotationMethod member = member(model, "legacy");
            assertThat(member).isNotNull();
            assertThat(member.getAnnotationMap().get(type(DEPRECATED_QNAME))).isNotNull();
            BytecodeAssertions.assertValid(mapper.write(model));
        }
    }

    // --- the translator holds no state between calls (cross-cutting contract)
    // ------------------------

    @Nested
    class Statelessness {

        // BYTECODE-FACADE-4
        @Test
        void sameInstance_readsTwoAnnotationsWithDifferentMembersIndependently() {

            byte[] firstBytes = rawNamedAnnotationWithMember("com/example/First", "alpha", "()I");
            byte[] secondBytes = rawNamedAnnotationWithMember("com/example/Second", "beta", "()Z");

            KekropAnnotationClass first = (KekropAnnotationClass) mapper.read(firstBytes);
            KekropAnnotationClass second = (KekropAnnotationClass) mapper.read(secondBytes);

            // No bleed-through: each annotation carries only its own single element.
            assertThat(member(first, "alpha")).isNotNull();
            assertThat(member(first, "beta")).isNull();
            assertThat(member(second, "beta")).isNotNull();
            assertThat(member(second, "alpha")).isNull();
        }
    }

    // === fixtures
    // ===================================================================================

    /** An annotation-element builder primed PUBLIC ABSTRACT (the bytecode shape of every element). */
    private static KekropAnnotationMethodBuilder element(String name, KekropType returnType)
            throws Exception {
        return new KekropAnnotationMethodBuilder()
                .withName(name)
                .withReturnType(returnType)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.ABSTRACT)
                .withOwnClass(owner());
    }

    private static KekropAnnotationClass annotation(KekropAnnotationMethod... members)
            throws Exception {
        KekropAnnotationClassBuilder builder =
                new KekropAnnotationClassBuilder(ANNO_QNAME).withAccessLevel(AccessLevel.PUBLIC);
        for (KekropAnnotationMethod member : members) {
            builder.withMethod(member);
        }
        return builder.build();
    }

    /** A throwaway owning class — required by the method builder; never asserted on (field-by-field oracle). */
    private static KekropClass<?> owner() throws Exception {
        return new KekropPlainClassBuilder("com.example.Owner").build();
    }

    /** A single-value annotation parameter (the default-value holder), of the given type. */
    private static KekropAnnotationParameter param(KekropType valueType, Object value) {
        return new KekropAnnotationParameterBuilder(valueType).withValue(value).build();
    }

    // === raw, javac-shaped bytecode (independent of our own emitter)
    // ================================

    /** A minimal annotation type ({@code @interface}) declaring exactly one element. */
    private static byte[] rawAnnotationWithMember(
            String name, String descriptor, Consumer<MethodBuilder> defaultBody) {
        return rawNamedAnnotation(ANNO_INTERNAL_NAME, name, descriptor, defaultBody);
    }

    /** A named annotation type with one element and no default — proves read-calls do not share state. */
    private static byte[] rawNamedAnnotationWithMember(
            String internalName, String name, String descriptor) {
        return rawNamedAnnotation(internalName, name, descriptor, mb -> {});
    }

    private static byte[] rawNamedAnnotation(
            String internalName,
            String name,
            String descriptor,
            Consumer<MethodBuilder> defaultBody) {
        return ClassFile.of()
                .build(
                        ClassDesc.ofInternalName(internalName),
                        clb -> {
                            clb.withVersion(ClassFile.JAVA_21_VERSION, 0);
                            clb.withFlags(
                                    ClassFile.ACC_PUBLIC
                                            | ClassFile.ACC_ABSTRACT
                                            | ClassFile.ACC_INTERFACE
                                            | ClassFile.ACC_ANNOTATION);
                            clb.withSuperclass(ConstantDescs.CD_Object);
                            clb.withInterfaceSymbols(
                                    ClassDesc.ofInternalName(ANNOTATION_INTERFACE));
                            clb.withMethod(
                                    name,
                                    MethodTypeDesc.ofDescriptor(descriptor),
                                    ClassFile.ACC_PUBLIC | ClassFile.ACC_ABSTRACT,
                                    defaultBody);
                        });
    }

    // === helpers
    // ====================================================================================

    /** Finds a declared annotation element by name, or {@code null} if absent. */
    private static KekropAnnotationMethod member(KekropAnnotationClass annotation, String name) {
        for (KekropAnnotationMethod candidate : annotation.getDeclaredMethods()) {
            if (candidate.getName().equals(name)) {
                return candidate;
            }
        }
        return null;
    }

    private static KekropComplexType type(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static KekropType prim(SimpleTypeEnum kind) {
        return new KekropSimpleTypeBuilder().withType(kind).build();
    }

    private static KekropType arrayOf(SimpleTypeEnum kind) {
        return new KekropArrayTypeBuilder().withType(prim(kind)).build();
    }

    private static KekropEnumConstantRef runtimePolicy() {
        return new KekropEnumConstantRefBuilder()
                .withEnumType(type(RETENTION_QNAME))
                .withConstantName("RUNTIME")
                .build();
    }
}
