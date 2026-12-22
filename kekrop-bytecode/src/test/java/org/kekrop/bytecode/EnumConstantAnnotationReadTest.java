package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationElement;
import java.lang.classfile.ClassBuilder;
import java.lang.classfile.ClassFile;
import java.lang.classfile.attribute.RuntimeInvisibleAnnotationsAttribute;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.lang.constant.ClassDesc;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameter;
import org.kekrop.model.ast.class_.enum_.KekropEnum;
import org.kekrop.model.ast.class_.enum_.KekropEnumConstant;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;

/**
 * The enum read recovers each constant's own field annotations, runtime-visible and runtime-invisible, with
 * their element values, into {@link KekropEnumConstant#getAnnotationMap()} (BYTECODE-ENUMS-9). The enum is
 * built as a javac-shaped class file through the Class-File API, so the read is isolated from our own
 * writer (which refuses enum constants, BYTECODE-ENUMS-6).
 */
class EnumConstantAnnotationReadTest {

    private static final String ENUM_INTERNAL_NAME = "com/example/Skill";
    private static final String ENUM_DESCRIPTOR = "Lcom/example/Skill;";
    private static final String CODE_DESCRIPTOR = "Lcom/example/Code;";
    private static final String CODE_QNAME = "com.example.Code";
    private static final String TAG_DESCRIPTOR = "Lcom/example/Tag;";
    private static final String TAG_QNAME = "com.example.Tag";

    private final BytecodeMapper mapper = new BytecodeMapper();

    // BYTECODE-ENUMS-9
    @Test
    void runtimeRetainedAnnotationWithStringElement_isReadOntoItsConstantWithTheExactValue() {

        byte[] bytes =
                skillEnum(cw -> {
                    constant(
                            cw,
                            "ATHLETICS",
                            fb ->
                                    fb.with(
                                            RuntimeVisibleAnnotationsAttribute.of(
                                                    Annotation.of(
                                                            ClassDesc.ofDescriptor(CODE_DESCRIPTOR),
                                                            AnnotationElement.ofString(
                                                                    "value", "skill.athletics")))));
                    values(cw);
                });

        KekropEnum model = (KekropEnum) mapper.read(bytes);

        KekropEnumConstant athletics = constants(model).getFirst();
        KekropAnnotation code = athletics.getAnnotationMap().get(type(CODE_QNAME));
        assertThat(code).as("the @Code annotation on the constant").isNotNull();
        assertThat(code.isVisible()).isTrue();
        KekropAnnotationParameter value = code.getValues().get("value");
        assertThat(value).isNotNull();
        assertThat(value.getValue()).isEqualTo("skill.athletics");
    }

    // BYTECODE-ENUMS-9
    @Test
    void classRetainedAnnotation_isReadOntoItsConstantWithItsValueAndInvisibleFlag() {

        byte[] bytes =
                skillEnum(cw -> {
                    constant(
                            cw,
                            "STEALTH",
                            fb ->
                                    fb.with(
                                            RuntimeInvisibleAnnotationsAttribute.of(
                                                    Annotation.of(
                                                            ClassDesc.ofDescriptor(TAG_DESCRIPTOR),
                                                            AnnotationElement.ofString(
                                                                    "value", "skill.stealth")))));
                    values(cw);
                });

        KekropEnum model = (KekropEnum) mapper.read(bytes);

        KekropAnnotation tag = constants(model).getFirst().getAnnotationMap().get(type(TAG_QNAME));
        assertThat(tag).as("the class-retention annotation on the constant").isNotNull();
        assertThat(tag.isVisible()).isFalse();
        KekropAnnotationParameter value = tag.getValues().get("value");
        assertThat(value).isNotNull();
        assertThat(value.getValue()).isEqualTo("skill.stealth");
    }

    // BYTECODE-ENUMS-9
    @Test
    void annotationsStayWithTheirOwnConstant_andAnUnannotatedConstantReadsAnEmptyMap() {

        byte[] bytes =
                skillEnum(cw -> {
                    constant(
                            cw,
                            "ATHLETICS",
                            fb ->
                                    fb.with(
                                            RuntimeVisibleAnnotationsAttribute.of(
                                                    Annotation.of(
                                                            ClassDesc.ofDescriptor(CODE_DESCRIPTOR),
                                                            AnnotationElement.ofString(
                                                                    "value", "skill.athletics")))));
                    constant(cw, "PLAIN", fb -> {});
                    constant(
                            cw,
                            "STEALTH",
                            fb ->
                                    fb.with(
                                            RuntimeInvisibleAnnotationsAttribute.of(
                                                    Annotation.of(
                                                            ClassDesc.ofDescriptor(TAG_DESCRIPTOR),
                                                            AnnotationElement.ofString(
                                                                    "value", "skill.stealth")))));
                    values(cw);
                });

        KekropEnum model = (KekropEnum) mapper.read(bytes);

        List<KekropEnumConstant> constants = constants(model);
        assertThat(names(model)).containsExactly("ATHLETICS", "PLAIN", "STEALTH");
        assertThat(constants.get(0).getAnnotationMap().get(type(CODE_QNAME))).isNotNull();
        assertThat(constants.get(0).getAnnotationMap().get(type(TAG_QNAME))).isNull();
        assertThat(constants.get(1).getAnnotationMap().isEmpty())
                .as("an unannotated constant carries an empty annotation map")
                .isTrue();
        assertThat(constants.get(2).getAnnotationMap().get(type(TAG_QNAME))).isNotNull();
        assertThat(constants.get(2).getAnnotationMap().get(type(CODE_QNAME))).isNull();
    }

    // BYTECODE-ENUMS-9
    @Test
    void constantCarryingBothRetentions_readsBothAnnotations() {

        byte[] bytes =
                skillEnum(cw -> {
                    constant(
                            cw,
                            "BOTH",
                            fb -> {
                                fb.with(
                                        RuntimeVisibleAnnotationsAttribute.of(
                                                Annotation.of(
                                                        ClassDesc.ofDescriptor(CODE_DESCRIPTOR),
                                                        AnnotationElement.ofString(
                                                                "value", "skill.both"))));
                                fb.with(
                                        RuntimeInvisibleAnnotationsAttribute.of(
                                                Annotation.of(
                                                        ClassDesc.ofDescriptor(TAG_DESCRIPTOR),
                                                        AnnotationElement.ofString("value", "t"))));
                            });
                    values(cw);
                });

        KekropEnum model = (KekropEnum) mapper.read(bytes);

        KekropEnumConstant both = constants(model).getFirst();
        assertThat(both.getAnnotationMap().get(type(CODE_QNAME))).isNotNull();
        assertThat(both.getAnnotationMap().get(type(TAG_QNAME))).isNotNull();
    }

    // BYTECODE-ENUMS-9, BYTECODE-ENUMS-4
    @Test
    void annotationOnTheSyntheticBackingArray_isNeverReadAsAConstantAnnotation() {

        byte[] bytes =
                skillEnum(cw -> {
                    constant(cw, "PLAIN", fb -> {});
                    cw.withField(
                            "$VALUES",
                            ClassDesc.ofDescriptor("[" + ENUM_DESCRIPTOR),
                            fb -> {
                                fb.withFlags(
                                        ClassFile.ACC_PRIVATE
                                                | ClassFile.ACC_STATIC
                                                | ClassFile.ACC_FINAL
                                                | ClassFile.ACC_SYNTHETIC);
                                fb.with(
                                        RuntimeVisibleAnnotationsAttribute.of(
                                                Annotation.of(
                                                        ClassDesc.ofDescriptor(CODE_DESCRIPTOR),
                                                        AnnotationElement.ofString(
                                                                "value", "leak"))));
                            });
                });

        KekropEnum model = (KekropEnum) mapper.read(bytes);

        assertThat(names(model)).containsExactly("PLAIN");
        assertThat(constants(model).getFirst().getAnnotationMap().isEmpty()).isTrue();
    }

    // BYTECODE-ENUMS-6
    @Test
    void writingAnEnumModelWhoseConstantsCarryAnnotations_stillFailsFast() {

        byte[] bytes =
                skillEnum(cw -> {
                    constant(
                            cw,
                            "ATHLETICS",
                            fb ->
                                    fb.with(
                                            RuntimeVisibleAnnotationsAttribute.of(
                                                    Annotation.of(
                                                            ClassDesc.ofDescriptor(CODE_DESCRIPTOR),
                                                            AnnotationElement.ofString(
                                                                    "value", "skill.athletics")))));
                    values(cw);
                });
        KekropEnum model = (KekropEnum) mapper.read(bytes);

        assertThatThrownBy(() -> mapper.write(model))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining("com.example.Skill")
                .hasMessageContaining("1 enum constant(s)");
    }

    // === helpers
    // ====================================================================================

    private static List<KekropEnumConstant> constants(KekropEnum model) {
        List<KekropEnumConstant> all = new ArrayList<>();
        model.getEnumConstantList().forEach(all::add);
        return all;
    }

    private static List<String> names(KekropEnum model) {
        List<String> names = new ArrayList<>();
        for (KekropEnumConstant constant : model.getEnumConstantList()) {
            names.add(constant.getName());
        }
        return names;
    }

    private static KekropComplexType type(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static void constant(
            ClassBuilder cw, String name, Consumer<java.lang.classfile.FieldBuilder> attributes) {
        cw.withField(
                name,
                ClassDesc.ofDescriptor(ENUM_DESCRIPTOR),
                fb -> {
                    fb.withFlags(
                            ClassFile.ACC_PUBLIC
                                    | ClassFile.ACC_STATIC
                                    | ClassFile.ACC_FINAL
                                    | ClassFile.ACC_ENUM);
                    attributes.accept(fb);
                });
    }

    private static void values(ClassBuilder cw) {
        cw.withField(
                "$VALUES",
                ClassDesc.ofDescriptor("[" + ENUM_DESCRIPTOR),
                fb ->
                        fb.withFlags(
                                ClassFile.ACC_PRIVATE
                                        | ClassFile.ACC_STATIC
                                        | ClassFile.ACC_FINAL
                                        | ClassFile.ACC_SYNTHETIC));
    }

    private static byte[] skillEnum(Consumer<ClassBuilder> body) {
        return ClassFile.of()
                .build(
                        ClassDesc.ofInternalName(ENUM_INTERNAL_NAME),
                        cw -> {
                            cw.withVersion(ClassFile.JAVA_21_VERSION, 0);
                            cw.withFlags(
                                    ClassFile.ACC_PUBLIC
                                            | ClassFile.ACC_FINAL
                                            | ClassFile.ACC_ENUM
                                            | ClassFile.ACC_SUPER);
                            cw.withSuperclass(ClassDesc.ofInternalName("java/lang/Enum"));
                            body.accept(cw);
                        });
    }
}
