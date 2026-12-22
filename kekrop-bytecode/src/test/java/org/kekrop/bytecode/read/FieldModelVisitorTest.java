package org.kekrop.bytecode.read;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationElement;
import java.lang.classfile.ClassFile;
import java.lang.classfile.FieldBuilder;
import java.lang.classfile.FieldModel;
import java.lang.classfile.attribute.RuntimeInvisibleAnnotationsAttribute;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.util.function.Consumer;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.modifier.AccessContext;
import org.kekrop.bytecode.modifier.ModifierMapper;
import org.kekrop.bytecode.type.TypeMapper;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameter;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.list.ReadOnlyKekropModifierList;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Specification for the standalone read-leaf {@link FieldModelVisitor} (bytecode → model),
 * isolated from the write direction so a symmetric bug cannot hide behind a facade round-trip — the
 * mirror of {@code write/FieldEmitterTest} and the same isolation rationale the
 * {@code AnnotationTranslationTest} uses.
 * <p>
 * The reader is built by the host ({@code ClassModelVisitor}) from a parsed {@code FieldModel} once it has
 * primed a {@link KekropClassFieldBuilder} with the field
 * <em>signature</em> (name verbatim, {@code descriptor} via {@code TypeMapper.fromDescriptor},
 * {@code access} via {@code ModifierMapper.fromAccessFlags(access, AccessContext.FIELD)}). This suite
 * reproduces exactly that attach point: it parses a raw, javac-shaped field with the Class-File API
 * and primes the builder the way the host will, then lets the
 * {@code FieldModelVisitor} collect the field annotations into it and asserts {@link
 * FieldModelVisitor#getResult()}. The reader itself owns only the annotation collection (reusing the
 * {@code AnnotationModelVisitor}); the signature decode is the host's job, mirrored here in the
 * test driver.
 * <p>
 * <strong>{@code ConstantValue} is the host's job, not this read leaf's.</strong> The field's
 * {@code ConstantValue} attribute is decoded into {@code KekropClassField.initialValue} by the host
 * ({@code ClassModelVisitor}); it is not forwarded into this reader, which owns only the
 * annotation collection. The round-trip of that decoded value is pinned in
 * {@code ClassFieldConstantValueRoundTripTest}.
 */
class FieldModelVisitorTest {

    private static final String HOST_INTERNAL_NAME = "com/example/Host";
    private static final String ANNO_DESCRIPTOR = "Lcom/example/Anno;";
    private static final String ANNO_QNAME = "com.example.Anno";

    @Nested
    class AnnotationAccumulation {

        @Test
        void fieldWithNoAnnotations_buildsTheBareSignatureWithAnEmptyAnnotationMap() {

            byte[] bytes = hostWithRawField(ClassFile.ACC_PRIVATE, "count", "I", null);

            KekropClassField result = readField(bytes);

            assertThat(result.getName()).isEqualTo("count");
            assertThat(result.getType()).isEqualTo(prim(SimpleTypeEnum.INT));
            assertThat(result.getModifierList().getAccessLevel()).isEqualTo(AccessLevel.PRIVATE);
            assertThat(result.getAnnotationMap().isEmpty())
                    .as("a field with no annotations carries an empty annotation map")
                    .isTrue();
        }

        @Test
        void singleVisibleAnnotation_isAccumulatedOntoTheField() {

            byte[] bytes =
                    hostWithRawField(
                            ClassFile.ACC_PRIVATE,
                            "dep",
                            "Lcom/example/Dependency;",
                            fb ->
                                    fb.with(
                                            RuntimeVisibleAnnotationsAttribute.of(
                                                    annotation(ANNO_DESCRIPTOR))));

            KekropClassField result = readField(bytes);

            KekropAnnotation anno = result.getAnnotationMap().get(type(ANNO_QNAME));
            assertThat(anno).isNotNull();
            assertThat(anno.getType()).isEqualTo(type(ANNO_QNAME));
            assertThat(anno.isVisible()).isTrue();
        }

        @Test
        void annotationWithValues_carriesItsParametersThroughTheReusedStep3Reader() {

            // The field annotation hands off to the AnnotationModelVisitor, so its parameter
            // values must arrive intact — proof the visitor returns a real child visitor, not a
            // no-op.
            byte[] bytes =
                    hostWithRawField(
                            ClassFile.ACC_PRIVATE,
                            "audited",
                            "J",
                            fb ->
                                    fb.with(
                                            RuntimeVisibleAnnotationsAttribute.of(
                                                    Annotation.of(
                                                            ClassDesc.ofDescriptor(ANNO_DESCRIPTOR),
                                                            AnnotationElement.ofInt("value", 7)))));

            KekropClassField result = readField(bytes);

            KekropAnnotation anno = result.getAnnotationMap().get(type(ANNO_QNAME));
            assertThat(anno).isNotNull();
            KekropAnnotationParameter valueParam = anno.getValues().get("value");
            assertThat(valueParam).isNotNull();
            assertThat(valueParam.getValue()).isEqualTo(7);
        }

        @Test
        void invisibleAnnotation_preservesItsVisibilityFlag() {

            byte[] bytes =
                    hostWithRawField(
                            ClassFile.ACC_PRIVATE,
                            "dep",
                            "Lcom/example/Dependency;",
                            fb ->
                                    fb.with(
                                            RuntimeInvisibleAnnotationsAttribute.of(
                                                    annotation(ANNO_DESCRIPTOR))));

            KekropClassField result = readField(bytes);

            KekropAnnotation anno = result.getAnnotationMap().get(type(ANNO_QNAME));
            assertThat(anno).isNotNull();
            assertThat(anno.isVisible()).isFalse();
        }

        @Test
        void multipleAnnotations_areAllAccumulated() {

            byte[] bytes =
                    hostWithRawField(
                            ClassFile.ACC_PRIVATE,
                            "dep",
                            "Lcom/example/Dependency;",
                            fb -> {
                                fb.with(
                                        RuntimeVisibleAnnotationsAttribute.of(
                                                annotation("Lcom/example/First;")));
                                fb.with(
                                        RuntimeInvisibleAnnotationsAttribute.of(
                                                annotation("Lcom/example/Second;")));
                            });

            KekropClassField result = readField(bytes);

            assertThat(result.getAnnotationMap().get(type("com.example.First"))).isNotNull();
            assertThat(result.getAnnotationMap().get(type("com.example.Second"))).isNotNull();
        }
    }

    @Nested
    class Isolation {

        @Test
        void twoVisitors_accumulateTheirOwnFieldsIndependently() {

            // One FieldModelVisitor wraps one field's builder; two of them, driven over two fields,
            // must
            // not bleed annotations into each other (the translator holds no state between calls).
            byte[] firstBytes =
                    hostWithRawField(
                            ClassFile.ACC_PUBLIC,
                            "alpha",
                            "I",
                            fb ->
                                    fb.with(
                                            RuntimeVisibleAnnotationsAttribute.of(
                                                    annotation("Lcom/example/First;"))));
            byte[] secondBytes =
                    hostWithRawField(ClassFile.ACC_PRIVATE, "beta", "Ljava/lang/String;", fb -> {});

            KekropClassField first = readField(firstBytes);
            KekropClassField second = readField(secondBytes);

            assertThat(first.getAnnotationMap().get(type("com.example.First"))).isNotNull();
            assertThat(second.getAnnotationMap().isEmpty())
                    .as("the second field declared no annotations")
                    .isTrue();
        }
    }

    // === helpers
    // ====================================================================================

    /**
     * Drives a single raw field through a {@link FieldModelVisitor} the way the host wiring will: primes
     * a builder with the decoded signature, attaches the visitor, and returns its built field.
     */
    private static KekropClassField readField(byte[] bytes) {
        FieldModel field = ClassFile.of().parse(bytes).fields().getFirst();
        int access = field.flags().flagsMask();
        ReadOnlyKekropModifierList modifiers =
                ModifierMapper.fromAccessFlags(access, AccessContext.FIELD);
        KekropClassFieldBuilder builder =
                new KekropClassFieldBuilder(field.fieldName().stringValue())
                        .withType(TypeMapper.fromDescriptor(field.fieldType().stringValue()))
                        .withAccessLevel(modifiers.getAccessLevel())
                        .withModifiers(modifiers);
        return new FieldModelVisitor(builder, field).getResult();
    }

    /** A minimal host class declaring exactly one raw field, independent of our own emitter. */
    private static byte[] hostWithRawField(
            int access, String name, String descriptor, Consumer<FieldBuilder> body) {
        return ClassFile.of()
                .build(
                        ClassDesc.ofInternalName(HOST_INTERNAL_NAME),
                        cw -> {
                            cw.withVersion(ClassFile.JAVA_21_VERSION, 0);
                            cw.withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_SUPER);
                            cw.withSuperclass(ConstantDescs.CD_Object);
                            cw.withField(
                                    name,
                                    ClassDesc.ofDescriptor(descriptor),
                                    fb -> {
                                        fb.withFlags(access);
                                        if (body != null) {
                                            body.accept(fb);
                                        }
                                    });
                        });
    }

    private static Annotation annotation(String descriptor) {
        return Annotation.of(ClassDesc.ofDescriptor(descriptor));
    }

    private static KekropComplexType type(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static KekropType prim(SimpleTypeEnum kind) {
        return new KekropSimpleTypeBuilder().withType(kind).build();
    }
}
