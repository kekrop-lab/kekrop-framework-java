package org.kekrop.bytecode.write;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.classfile.Annotation;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.FieldModel;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.KekropAnnotationBuilder;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Specification for the standalone write-leaf {@link FieldEmitter} (model → bytecode), isolated
 * from the read direction so a symmetric bug cannot hide behind a facade round-trip (the same
 * isolation rationale the {@code AnnotationTranslationTest} uses).
 * <p>
 * The emitter writes one {@code KekropClassField} into a Class-File API {@code ClassBuilder}; here it
 * emits into a minimal host class and the produced bytes are read back with the <em>raw</em> Class-File API
 * parser, recording the exact field {@code access}, {@code name}, {@code descriptor}, {@code Signature} and
 * {@code ConstantValue} plus any field annotations. That is the level at which the BYTECODE-FIELDS-1 signature mapping and
 * the {@code ConstantValue} boundary are directly observable:
 * <ul>
 *   <li>{@code descriptor} is the field type via {@code TypeMapper.toDescriptor};</li>
 *   <li>{@code access} is {@code ModifierMapper.toAccessFlags} of the field's modifiers;</li>
 *   <li>{@code signature} is always {@code null} (generics are written by a later layer);</li>
 *   <li>{@code value} is {@code null} for every field this suite emits — a {@code ConstantValue} is
 *       written only for a {@code static final} field whose {@code initialValue} is a concrete literal,
 *       and none of the fields here carries one (they use the builder's default {@code NullExpression});
 *       the positive round-trip of an actual literal lives in {@code ClassFieldConstantValueRoundTripTest}.</li>
 * </ul>
 * Every emitted {@code byte[]} passes the {@link BytecodeAssertions} JVM verifier ({@code AGENTS.md} Part 2 §1).
 */
class FieldEmitterTest {

    private static final String HOST_INTERNAL_NAME = "com/example/Host";
    private static final String ANNO_DESCRIPTOR = "Lcom/example/Anno;";
    private static final String ANNO_QNAME = "com.example.Anno";

    @Nested
    class SignatureEmission {

        // BYTECODE-FIELDS-1
        @Test
        void primitiveField_emitsDescriptorAndAccess_withNullSignatureAndNullValue() {

            KekropClassField count = field("count", prim(SimpleTypeEnum.INT), AccessLevel.PRIVATE);

            FieldRecord record = single(emitFields(count));

            assertThat(record.name).isEqualTo("count");
            assertThat(record.descriptor).isEqualTo(ConstantDescs.CD_int.descriptorString());
            assertThat(record.access & ClassFile.ACC_PRIVATE).isEqualTo(ClassFile.ACC_PRIVATE);
            assertThat(record.signature).as("no generic Signature").isNull();
            assertThat(record.value).as("no concrete literal ⇒ no ConstantValue").isNull();
        }

        @Test
        void referenceField_emitsTheReferenceDescriptor() {

            KekropClassField dep =
                    field("dep", type("com.example.Dependency"), AccessLevel.PROTECTED);

            FieldRecord record = single(emitFields(dep));

            assertThat(record.descriptor).isEqualTo("Lcom/example/Dependency;");
            assertThat(record.access & ClassFile.ACC_PROTECTED).isEqualTo(ClassFile.ACC_PROTECTED);
        }

        // BYTECODE-FIELDS-1
        @Test
        void modifiers_areOrEdIntoTheAccessBitset() {

            KekropClassField max =
                    field(
                            "MAX",
                            prim(SimpleTypeEnum.LONG),
                            AccessLevel.PUBLIC,
                            KekropModifier.STATIC,
                            KekropModifier.FINAL);

            FieldRecord record = single(emitFields(max));

            int expected = ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC | ClassFile.ACC_FINAL;
            assertThat(record.access).isEqualTo(expected);
            assertThat(record.descriptor).isEqualTo(ConstantDescs.CD_long.descriptorString());
        }

        @Test
        void volatileField_emitsTheVolatileBit() {

            KekropClassField flag =
                    field(
                            "flag",
                            prim(SimpleTypeEnum.BOOLEAN),
                            AccessLevel.PRIVATE,
                            KekropModifier.VOLATILE);

            FieldRecord record = single(emitFields(flag));

            assertThat(record.access & ClassFile.ACC_VOLATILE).isEqualTo(ClassFile.ACC_VOLATILE);
        }
    }

    @Nested
    class ConstantValueBoundary {

        @Test
        void staticFinalFieldWithoutAConcreteLiteral_getsNoConstantValue() {

            // The write-side boundary: a ConstantValue is emitted only when a static-final field
            // carries a
            // concrete literal initialValue. This field uses the builder's default NullExpression
            // (not a
            // concrete literal), so the emitter writes no ConstantValue and passes value == null.
            // The
            // positive round-trip of an actual literal lives in
            // ClassFieldConstantValueRoundTripTest.
            KekropClassField max =
                    field(
                            "MAX",
                            prim(SimpleTypeEnum.INT),
                            AccessLevel.PUBLIC,
                            KekropModifier.STATIC,
                            KekropModifier.FINAL);

            FieldRecord record = single(emitFields(max));

            assertThat(record.value).as("no concrete literal ⇒ no ConstantValue").isNull();
        }
    }

    @Nested
    class Annotations {

        // BYTECODE-FIELDS-1
        @Test
        void fieldAnnotation_isAttachedToTheFieldAndItsValuesWritten() {

            KekropAnnotation anno =
                    new KekropAnnotationBuilder(type(ANNO_QNAME))
                            .withParameter("value", prim(SimpleTypeEnum.INT), 7)
                            .build();
            KekropClassField annotated =
                    new KekropClassFieldBuilder("audited", prim(SimpleTypeEnum.LONG))
                            .withAccessLevel(AccessLevel.PRIVATE)
                            .withAnnotation(anno)
                            .build();

            FieldRecord record = single(emitFields(annotated));

            assertThat(record.annotationDescriptors).containsExactly(ANNO_DESCRIPTOR);
        }
    }

    @Nested
    class ReusedEmitter {

        @Test
        void oneEmitterInstance_writesTwoFieldsIndependently() {

            // The translator holds no state between calls: a single FieldEmitter must emit two
            // distinct
            // fields into the same class without bleed-through.
            KekropClassField a = field("alpha", prim(SimpleTypeEnum.INT), AccessLevel.PUBLIC);
            KekropClassField b = field("beta", type("java.lang.String"), AccessLevel.PRIVATE);

            List<FieldRecord> records = emitFields(a, b);

            assertThat(records).hasSize(2);
            assertThat(records.get(0).name).isEqualTo("alpha");
            assertThat(records.get(0).descriptor)
                    .isEqualTo(ConstantDescs.CD_int.descriptorString());
            assertThat(records.get(1).name).isEqualTo("beta");
            assertThat(records.get(1).descriptor).isEqualTo("Ljava/lang/String;");
        }
    }

    // === helpers
    // ====================================================================================

    /**
     * Emits every field into one minimal host class via a single {@link FieldEmitter}, verifies the
     * bytes, and reads the field records back with the raw Class-File API parser.
     */
    private static List<FieldRecord> emitFields(KekropClassField... fields) {
        byte[] bytes =
                ClassFile.of()
                        .build(
                                ClassDesc.ofInternalName(HOST_INTERNAL_NAME),
                                classBuilder -> {
                                    classBuilder.withVersion(ClassFile.JAVA_21_VERSION, 0);
                                    classBuilder.withFlags(
                                            ClassFile.ACC_PUBLIC | ClassFile.ACC_SUPER);
                                    FieldEmitter emitter = new FieldEmitter();
                                    for (KekropClassField field : fields) {
                                        emitter.emit(classBuilder, field);
                                    }
                                });
        BytecodeAssertions.assertValid(bytes);
        return readFields(bytes);
    }

    private static FieldRecord single(List<FieldRecord> records) {
        assertThat(records).as("exactly one field expected").hasSize(1);
        return records.getFirst();
    }

    private static List<FieldRecord> readFields(byte[] bytes) {
        List<FieldRecord> out = new ArrayList<>();
        for (FieldModel field : ClassFile.of().parse(bytes).fields()) {
            FieldRecord record =
                    new FieldRecord(
                            field.flags().flagsMask(),
                            field.fieldName().stringValue(),
                            field.fieldType().stringValue(),
                            field.findAttribute(Attributes.signature())
                                    .map(a -> a.signature().stringValue())
                                    .orElse(null),
                            field.findAttribute(Attributes.constantValue())
                                    .map(a -> (Object) a.constant().constantValue())
                                    .orElse(null));
            field.findAttribute(Attributes.runtimeVisibleAnnotations())
                    .ifPresent(a -> {
                        for (Annotation annotation : a.annotations()) {
                            record.annotationDescriptors.add(annotation.className().stringValue());
                        }
                    });
            field.findAttribute(Attributes.runtimeInvisibleAnnotations())
                    .ifPresent(a -> {
                        for (Annotation annotation : a.annotations()) {
                            record.annotationDescriptors.add(annotation.className().stringValue());
                        }
                    });
            out.add(record);
        }
        return out;
    }

    private static KekropClassField field(
            String name, KekropType type, AccessLevel access, KekropModifier... modifiers) {
        KekropClassFieldBuilder builder =
                new KekropClassFieldBuilder(name, type).withAccessLevel(access);
        for (KekropModifier modifier : modifiers) {
            builder.withModifier(modifier);
        }
        return builder.build();
    }

    private static KekropComplexType type(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static KekropType prim(SimpleTypeEnum kind) {
        return new KekropSimpleTypeBuilder().withType(kind).build();
    }

    /** Captures the raw field members plus the descriptors of any field annotations. */
    private static final class FieldRecord {
        private final int access;
        private final String name;
        private final String descriptor;
        private final String signature;
        private final Object value;
        private final List<String> annotationDescriptors = new ArrayList<>();

        private FieldRecord(
                int access, String name, String descriptor, String signature, Object value) {
            this.access = access;
            this.name = name;
            this.descriptor = descriptor;
            this.signature = signature;
            this.value = value;
        }
    }
}
