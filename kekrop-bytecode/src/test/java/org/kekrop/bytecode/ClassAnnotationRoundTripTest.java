package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationElement;
import java.lang.classfile.ClassFile;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.KekropAnnotationBuilder;
import org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameter;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Happy-path specification for wiring the annotation read/write pair into the class level
 * through the {@link BytecodeMapper} facade: a class-level annotation survives {@code read(write(...))}
 * and is re-emittable from {@code read(...)} input. The exhaustive value mapping (scalar / enum /
 * nested / array, BYTECODE-ANNOTATIONS-1/BYTECODE-ANNOTATIONS-4/BYTECODE-ANNOTATIONS-7) is pinned by {@code AnnotationTranslationTest}
 * against the standalone
 * pair; here the focus is only that {@code ClassModelVisitor}/{@code ClassEmitter} attach it.
 * <p>
 * The annotation oracle is {@code KekropAnnotation.equals} (type + values + visibility), which — unlike
 * the near-vacuous {@code KekropClass.equals} — actually covers the fields under test. Every emitted
 * {@code byte[]} passes the {@link BytecodeAssertions} JVM verifier ({@code AGENTS.md} Part 2 §1).
 */
class ClassAnnotationRoundTripTest {

    private static final String ANNO_QNAME = "com.example.Anno";

    private final BytecodeMapper mapper = new BytecodeMapper();

    @Nested
    class EmitThenRead {

        @Test
        void markerAnnotation_onPlainClass_roundTripsEqual() {

            KekropAnnotation marker = new KekropAnnotationBuilder(type(ANNO_QNAME)).build();
            KekropPlainClass model =
                    new KekropPlainClassBuilder("com.example.Host")
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withAnnotation(marker)
                            .build();

            KekropClass<?> result = emitReadBack(model);

            assertThat(result.getAnnotationMap().get(type(ANNO_QNAME))).isEqualTo(marker);
        }

        @Test
        void annotationWithScalarValue_roundTripsEqual() {

            KekropAnnotation anno =
                    new KekropAnnotationBuilder(type(ANNO_QNAME))
                            .withParameter("value", prim(SimpleTypeEnum.INT), 7)
                            .build();
            KekropPlainClass model =
                    new KekropPlainClassBuilder("com.example.Host")
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withAnnotation(anno)
                            .build();

            KekropClass<?> result = emitReadBack(model);

            assertThat(result.getAnnotationMap().get(type(ANNO_QNAME))).isEqualTo(anno);
        }

        @Test
        void invisibleAnnotation_preservesVisibilityAcrossTheClassLevel() {

            KekropAnnotation invisible =
                    new KekropAnnotationBuilder(type(ANNO_QNAME))
                            .withParameter("value", prim(SimpleTypeEnum.INT), 1)
                            .withVisible(false)
                            .build();
            KekropPlainClass model =
                    new KekropPlainClassBuilder("com.example.Host")
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withAnnotation(invisible)
                            .build();

            KekropAnnotation result = emitReadBack(model).getAnnotationMap().get(type(ANNO_QNAME));

            assertThat(result).isNotNull();
            assertThat(result).isEqualTo(invisible);
            assertThat(result.isVisible()).isFalse();
        }

        private KekropClass<?> emitReadBack(KekropClass<?> model) {
            byte[] bytes = mapper.write(model);
            BytecodeAssertions.assertValid(bytes);
            return mapper.read(bytes);
        }
    }

    @Nested
    class ReadThenEmit {

        @Test
        void classAnnotationFromRawBytecode_isReadAndReEmittedValid() {

            byte[] bytes =
                    ClassFile.of()
                            .build(
                                    ClassDesc.ofInternalName("com/example/Host"),
                                    clb -> {
                                        clb.withVersion(ClassFile.JAVA_21_VERSION, 0);
                                        clb.withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_SUPER);
                                        clb.withSuperclass(ConstantDescs.CD_Object);
                                        clb.with(
                                                RuntimeVisibleAnnotationsAttribute.of(
                                                        Annotation.of(
                                                                ClassDesc.ofDescriptor(
                                                                        "Lcom/example/Anno;"),
                                                                AnnotationElement.ofInt(
                                                                        "value", 7))));
                                    });

            KekropClass<?> model = mapper.read(bytes);

            KekropAnnotation anno = model.getAnnotationMap().get(type(ANNO_QNAME));
            assertThat(anno).isNotNull();
            KekropAnnotationParameter valueParam = anno.getValues().get("value");
            assertThat(valueParam).isNotNull();
            assertThat(valueParam.getValue()).isEqualTo(7);
            BytecodeAssertions.assertValid(mapper.write(model));
        }
    }

    private static KekropComplexType type(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static KekropType prim(SimpleTypeEnum kind) {
        return new KekropSimpleTypeBuilder().withType(kind).build();
    }
}
