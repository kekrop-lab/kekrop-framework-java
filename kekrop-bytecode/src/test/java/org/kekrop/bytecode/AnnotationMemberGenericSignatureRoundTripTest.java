package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.classfile.ClassFile;
import java.lang.classfile.attribute.SignatureAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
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
import org.kekrop.model.ast.type.wildcard.KekropWildcardType;
import org.kekrop.model.ast.type.wildcard.KekropWildcardType.BoundType;
import org.kekrop.model.ast.type.wildcard.KekropWildcardTypeBuilder;
import org.kekrop.model.ast.typearg.KekropTypeArgument;
import org.kekrop.model.ast.typearg.KekropTypeArgumentBuilder;
import org.kekrop.model.ast.typearg.list.KekropTypeArgumentList;

/**
 * Specification (BYTECODE-GENERICS-1) for an <em>annotation element's generic return</em> round-trip
 * through the {@link BytecodeMapper} facade: the only generic shape an annotation element can take — a
 * {@code Class<...>} return (with a wildcard bound) or an array thereof, carried by the element method's
 * {@code Signature} attribute rather than its (erased) descriptor — survives {@code read(write(model))},
 * and the same element in raw bytecode is read and re-emitted valid. Carrier is {@code KekropAnnotationMethod}
 * on a {@code KekropAnnotationClass} (the BYTECODE-METHODS-4 path). Scope is exactly the annotation-member part of BYTECODE-GENERICS-1 and nothing
 * else.
 * <p>
 * <strong>The load-bearing simplification vs 6.1–6.3: an empty type-variable scope.</strong> An annotation
 * type cannot be generic (JLS §9.6) and an element declares no type parameters, so the return signature
 * contains no type variables; the read side resolves it straight away (no deferred class scope, no
 * two-phase pass). The only generic content is therefore a {@code Class} parameterized by a wildcard.
 * <p>
 * <strong>The {@code Signature} attribute is a {@code MethodTypeSignature} ({@code ()Result}), not a bare
 * {@code FieldTypeSignature}.</strong> The element is a parameterless method, so its attribute is built /
 * parsed through the shared method-signature pair with an empty formal and parameter section.
 * <p>
 * <strong>The oracle is asserted field-by-field, per BYTECODE-METHODS-4.</strong> Each surviving element is checked on
 * its {@code getReturnType().getType()}, which carries the rich {@link KekropComplexType} (its
 * {@code argumentList}) / {@link KekropWildcardType} ({@code boundType + bound}); model equality there is
 * the generic oracle. Every emitted {@code byte[]} passes the {@link BytecodeAssertions} JVM verifier ({@code AGENTS.md}
 * Part 2 §1).
 */
class AnnotationMemberGenericSignatureRoundTripTest {

    private static final String ANNO_QNAME = "com.example.Anno";
    private static final String ANNO_INTERNAL_NAME = "com/example/Anno";
    private static final String ANNOTATION_INTERFACE = "java/lang/annotation/Annotation";
    private static final String CLASS_QNAME = "java.lang.Class";
    private static final String NUMBER_QNAME = "java.lang.Number";
    private static final String STRING_QNAME = "java.lang.String";

    private final BytecodeMapper mapper = new BytecodeMapper();

    // --- read(write(model)): emit a hand-built annotation, verify the bytes, read the member back
    // ---

    @Nested
    class EmitThenRead {

        // BYTECODE-GENERICS-9
        @Test
        void unboundedClassWildcard_roundTripsItsReturnType() throws Exception {

            // Class<?> value();
            KekropComplexType returnType =
                    complex(CLASS_QNAME, arg(wildcard(BoundType.UNBOUNDED, null)));
            KekropAnnotationClass model = annotation(element("value", returnType).build());

            KekropAnnotationMethod result = member(emitReadBack(model), "value");

            assertThat(result).as("the element must survive the round-trip").isNotNull();
            assertThat(result.getReturnType().getType()).isEqualTo(returnType);
        }

        @Test
        void extendsBoundedClassWildcard_roundTripsItsReturnType() throws Exception {

            // Class<? extends Number> value();
            KekropComplexType returnType =
                    complex(CLASS_QNAME, arg(wildcard(BoundType.EXTENDS, type(NUMBER_QNAME))));
            KekropAnnotationClass model = annotation(element("value", returnType).build());

            KekropAnnotationMethod result = member(emitReadBack(model), "value");

            assertThat(result).isNotNull();
            assertThat(result.getReturnType().getType()).isEqualTo(returnType);
        }

        @Test
        void superBoundedClassWildcard_roundTripsItsReturnType() throws Exception {

            // Class<? super String> value();
            KekropComplexType returnType =
                    complex(CLASS_QNAME, arg(wildcard(BoundType.SUPER, type(STRING_QNAME))));
            KekropAnnotationClass model = annotation(element("value", returnType).build());

            KekropAnnotationMethod result = member(emitReadBack(model), "value");

            assertThat(result).isNotNull();
            assertThat(result.getReturnType().getType()).isEqualTo(returnType);
        }

        // BYTECODE-GENERICS-9
        @Test
        void arrayOfGenericClass_roundTripsItsReturnType() throws Exception {

            // Class<? extends Number>[] value();
            KekropComplexType component =
                    complex(CLASS_QNAME, arg(wildcard(BoundType.EXTENDS, type(NUMBER_QNAME))));
            KekropType returnType = arrayOf(component);
            KekropAnnotationClass model = annotation(element("value", returnType).build());

            KekropAnnotationMethod result = member(emitReadBack(model), "value");

            assertThat(result).isNotNull();
            assertThat(result.getReturnType().getType()).isEqualTo(returnType);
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
        void unboundedClassWildcard_fromRawBytecode_isReadWithGenericReturn() {

            byte[] bytes =
                    rawAnnotationWithMember(
                            "value", "()Ljava/lang/Class;", "()Ljava/lang/Class<*>;");

            KekropAnnotationClass model = (KekropAnnotationClass) mapper.read(bytes);

            KekropAnnotationMethod member = member(model, "value");
            assertThat(member).isNotNull();
            assertThat(member.getReturnType().getType())
                    .isEqualTo(complex(CLASS_QNAME, arg(wildcard(BoundType.UNBOUNDED, null))));
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        // BYTECODE-GENERICS-9
        @Test
        void extendsBoundedClassWildcard_fromRawBytecode_isReadWithGenericReturn() {

            byte[] bytes =
                    rawAnnotationWithMember(
                            "value",
                            "()Ljava/lang/Class;",
                            "()Ljava/lang/Class<+Ljava/lang/Number;>;");

            KekropAnnotationClass model = (KekropAnnotationClass) mapper.read(bytes);

            KekropAnnotationMethod member = member(model, "value");
            assertThat(member).isNotNull();
            assertThat(member.getReturnType().getType())
                    .isEqualTo(
                            complex(
                                    CLASS_QNAME,
                                    arg(wildcard(BoundType.EXTENDS, type(NUMBER_QNAME)))));
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        @Test
        void superBoundedClassWildcard_fromRawBytecode_isReadWithGenericReturn() {

            byte[] bytes =
                    rawAnnotationWithMember(
                            "value",
                            "()Ljava/lang/Class;",
                            "()Ljava/lang/Class<-Ljava/lang/String;>;");

            KekropAnnotationClass model = (KekropAnnotationClass) mapper.read(bytes);

            KekropAnnotationMethod member = member(model, "value");
            assertThat(member).isNotNull();
            assertThat(member.getReturnType().getType())
                    .isEqualTo(
                            complex(
                                    CLASS_QNAME,
                                    arg(wildcard(BoundType.SUPER, type(STRING_QNAME)))));
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        @Test
        void arrayOfGenericClass_fromRawBytecode_isReadWithGenericReturn() {

            byte[] bytes =
                    rawAnnotationWithMember(
                            "value",
                            "()[Ljava/lang/Class;",
                            "()[Ljava/lang/Class<+Ljava/lang/Number;>;");

            KekropAnnotationClass model = (KekropAnnotationClass) mapper.read(bytes);

            KekropAnnotationMethod member = member(model, "value");
            assertThat(member).isNotNull();
            KekropComplexType component =
                    complex(CLASS_QNAME, arg(wildcard(BoundType.EXTENDS, type(NUMBER_QNAME))));
            assertThat(member.getReturnType().getType()).isEqualTo(arrayOf(component));
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        // BYTECODE-GENERICS-1
        @Test
        void nonGenericClassReturn_fromRawBytecode_staysOnTheErasedPath() {

            // No Signature attribute: a raw Class return stays erased (no argument list), proving
            // the
            // signature == null branch is untouched by the generic-return handling.
            byte[] bytes = rawAnnotationWithMember("value", "()Ljava/lang/Class;", null);

            KekropAnnotationClass model = (KekropAnnotationClass) mapper.read(bytes);

            KekropAnnotationMethod member = member(model, "value");
            assertThat(member).isNotNull();
            assertThat(member.getReturnType().getType()).isEqualTo(type(CLASS_QNAME));
            BytecodeAssertions.assertValid(mapper.write(model));
        }
    }

    // --- the translator holds no state between calls (cross-cutting contract)
    // ------------------------

    @Nested
    class Statelessness {

        @Test
        void sameInstance_readsTwoAnnotationsWithDifferentGenericReturnsIndependently() {

            byte[] first =
                    rawNamedAnnotationWithMember(
                            "com/example/First",
                            "value",
                            "()Ljava/lang/Class;",
                            "()Ljava/lang/Class<+Ljava/lang/Number;>;");
            byte[] second =
                    rawNamedAnnotationWithMember(
                            "com/example/Second",
                            "value",
                            "()Ljava/lang/Class;",
                            "()Ljava/lang/Class<-Ljava/lang/String;>;");

            KekropAnnotationClass one = (KekropAnnotationClass) mapper.read(first);
            KekropAnnotationClass two = (KekropAnnotationClass) mapper.read(second);

            KekropAnnotationMethod valueOfOne = member(one, "value");
            KekropAnnotationMethod valueOfTwo = member(two, "value");
            assertThat(valueOfOne).isNotNull();
            assertThat(valueOfTwo).isNotNull();
            assertThat(valueOfOne.getReturnType().getType())
                    .isEqualTo(
                            complex(
                                    CLASS_QNAME,
                                    arg(wildcard(BoundType.EXTENDS, type(NUMBER_QNAME)))));
            assertThat(valueOfTwo.getReturnType().getType())
                    .isEqualTo(
                            complex(
                                    CLASS_QNAME,
                                    arg(wildcard(BoundType.SUPER, type(STRING_QNAME)))));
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
                .withOwnClass(new KekropPlainClassBuilder("com.example.Owner").build());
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

    /** A wildcard argument; {@code bound} is ignored (and may be {@code null}) for an unbounded wildcard. */
    private static KekropWildcardType wildcard(BoundType boundType, KekropType bound) {
        KekropWildcardTypeBuilder builder =
                new KekropWildcardTypeBuilder().withBoundType(boundType);
        if (boundType != BoundType.UNBOUNDED) {
            builder.withBound(arg(bound));
        }
        return builder.build();
    }

    private static KekropType arrayOf(KekropType component) {
        return new KekropArrayTypeBuilder().withType(component).build();
    }

    // === raw, javac-shaped bytecode (independent of our own emitter)
    // ================================

    /** A minimal annotation type ({@code @interface}) declaring one element with the given signature. */
    private static byte[] rawAnnotationWithMember(
            String name, String descriptor, String signature) {
        return rawNamedAnnotationWithMember(ANNO_INTERNAL_NAME, name, descriptor, signature);
    }

    private static byte[] rawNamedAnnotationWithMember(
            String internalName, String name, String descriptor, String signature) {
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
                                    mb -> {
                                        if (signature != null) {
                                            mb.with(
                                                    SignatureAttribute.of(
                                                            mb.constantPool()
                                                                    .utf8Entry(signature)));
                                        }
                                    });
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
}
