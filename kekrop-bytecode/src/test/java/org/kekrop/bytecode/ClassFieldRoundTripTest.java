package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationElement;
import java.lang.classfile.ClassFile;
import java.lang.classfile.FieldBuilder;
import java.lang.classfile.attribute.ConstantValueAttribute;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDesc;
import java.lang.constant.ConstantDescs;
import java.util.function.Consumer;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.KekropAnnotationBuilder;
import org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameter;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.array.KekropArrayTypeBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Specification for the field <em>signature</em> round-trip through the {@link BytecodeMapper}
 * facade: a {@code KekropClassField} on a plain class survives {@code read(write(model))} and a field
 * in raw bytecode is read and re-emitted valid. Scope is the structural slice of
 * BYTECODE-FIELDS-1 — name, type, modifiers, annotations — and nothing else.
 * <p>
 * <strong>The oracle is field-signature model equality.</strong> {@code KekropClassField} inherits
 * {@code KekropVariable.equals}, which compares <em>type + name + modifiers + annotations</em> and
 * pointedly <em>excludes</em> {@code initialValue}. So signature equality is the right structural
 * check for the name/type/modifiers/annotations slice this suite covers; the field's
 * {@code initialValue} / {@code ConstantValue} round-trip is a separate concern, pinned by
 * {@code ClassFieldConstantValueRoundTripTest}.
 * <p>
 * Every emitted {@code byte[]} passes the {@link BytecodeAssertions} JVM verifier ({@code AGENTS.md} Part 2 §1).
 * Fields are exercised on {@link KekropPlainClass} only — the {@code withField}-confirmed carrier
 * (BYTECODE-FIELDS-1 open-question note); other kinds are out of the slice.
 */
class ClassFieldRoundTripTest {

    private static final String HOST_QNAME = "com.example.Host";
    private static final String HOST_INTERNAL_NAME = "com/example/Host";
    private static final String ANNO_QNAME = "com.example.Anno";

    private final BytecodeMapper mapper = new BytecodeMapper();

    // --- read(write(model)): emit a hand-built model, verify the bytes, read the field back
    // ---------

    @Nested
    class EmitThenRead {

        // BYTECODE-FIELDS-1
        @Test
        void primitiveTypedField_roundTripsEqual() {

            KekropClassField count = field("count", prim(SimpleTypeEnum.INT), AccessLevel.PRIVATE);
            KekropPlainClass model = hostWith(count);

            KekropClassField result = readField(emitReadBack(model), "count");

            assertThat(result).isEqualTo(count);
            assertThat(result.getType()).isEqualTo(prim(SimpleTypeEnum.INT));
            assertThat(result.getModifierList().getAccessLevel()).isEqualTo(AccessLevel.PRIVATE);
        }

        @Test
        void referenceTypedField_roundTripsEqual() {

            KekropClassField dep =
                    field("dependency", type("com.example.Dependency"), AccessLevel.PRIVATE);
            KekropPlainClass model = hostWith(dep);

            KekropClassField result = readField(emitReadBack(model), "dependency");

            assertThat(result).isEqualTo(dep);
            assertThat(result.getType()).isEqualTo(type("com.example.Dependency"));
        }

        @Test
        void arrayTypedField_roundTripsEqual() {

            KekropType intArray = arrayOf(prim(SimpleTypeEnum.INT));
            KekropType nestedStringArray = arrayOf(arrayOf(type("java.lang.String")));
            KekropClassField data = field("data", intArray, AccessLevel.PRIVATE);
            KekropClassField grid = field("grid", nestedStringArray, AccessLevel.PROTECTED);
            KekropPlainClass model = hostWith(data, grid);

            KekropClass<?> readBack = emitReadBack(model);

            assertThat(readField(readBack, "data")).isEqualTo(data);
            assertThat(readField(readBack, "grid")).isEqualTo(grid);
        }

        // BYTECODE-FIELDS-1
        @Test
        void privateStaticFinalField_keepsModifiersAndAccessLevel() {

            // Order matches KekropModifier declaration order (STATIC before FINAL), which is the
            // order
            // the reader re-emits them in — so the signature-equality oracle holds (order is not
            // contracted, but the fixture is built to match for a clean isEqualTo;
            // BYTECODE-MODIFIERS-2).
            KekropClassField max =
                    field(
                            "MAX",
                            prim(SimpleTypeEnum.INT),
                            AccessLevel.PRIVATE,
                            KekropModifier.STATIC,
                            KekropModifier.FINAL);
            KekropPlainClass model = hostWith(max);

            KekropClassField result = readField(emitReadBack(model), "MAX");

            assertThat(result).isEqualTo(max);
            assertThat(result.getModifierList().getAccessLevel()).isEqualTo(AccessLevel.PRIVATE);
            assertThat(result.getModifierList())
                    .containsExactlyInAnyOrder(KekropModifier.STATIC, KekropModifier.FINAL);
        }

        @Test
        void volatileField_survives_pinningFieldAccessContextOnBothDirections() {

            // VOLATILE is the overloaded 0x0040 bit decoded ONLY under AccessContext.FIELD (it is
            // ACC_BRIDGE → dropped under METHOD, and n/a under TYPE; BYTECODE-MODIFIERS-2). If the
            // wiring used
            // the wrong context the modifier would vanish on the round-trip.
            KekropClassField flag =
                    field(
                            "flag",
                            prim(SimpleTypeEnum.BOOLEAN),
                            AccessLevel.PRIVATE,
                            KekropModifier.VOLATILE);
            KekropPlainClass model = hostWith(flag);

            KekropClassField result = readField(emitReadBack(model), "flag");

            assertThat(result).isEqualTo(flag);
            assertThat(result.getModifierList()).containsExactly(KekropModifier.VOLATILE);
        }

        @Test
        void transientField_survives_pinningFieldAccessContext() {

            // TRANSIENT is the 0x0080 bit, modelled only under AccessContext.FIELD (ACC_VARARGS →
            // dropped under METHOD; BYTECODE-MODIFIERS-2).
            KekropClassField cache =
                    field(
                            "cache",
                            type("java.lang.Object"),
                            AccessLevel.PRIVATE,
                            KekropModifier.TRANSIENT);
            KekropPlainClass model = hostWith(cache);

            KekropClassField result = readField(emitReadBack(model), "cache");

            assertThat(result).isEqualTo(cache);
            assertThat(result.getModifierList()).containsExactly(KekropModifier.TRANSIENT);
        }

        // BYTECODE-FIELDS-1
        @Test
        void annotatedField_carriesItsAnnotationAcrossTheRoundTrip() {

            // The field annotation reuses the read/write pair through a RuntimeVisibleAnnotations
            // attribute on the field.
            KekropAnnotation anno =
                    new KekropAnnotationBuilder(type(ANNO_QNAME))
                            .withParameter("value", prim(SimpleTypeEnum.INT), 7)
                            .build();
            KekropClassField annotated =
                    new KekropClassFieldBuilder("audited", prim(SimpleTypeEnum.LONG))
                            .withAccessLevel(AccessLevel.PRIVATE)
                            .withAnnotation(anno)
                            .build();
            KekropPlainClass model = hostWith(annotated);

            KekropClassField result = readField(emitReadBack(model), "audited");

            assertThat(result).isEqualTo(annotated);
            assertThat(result.getAnnotationMap().get(type(ANNO_QNAME))).isEqualTo(anno);
        }

        @Test
        void multipleFields_areAllPreservedWithTheirSignatures() {

            KekropClassField a = field("a", prim(SimpleTypeEnum.INT), AccessLevel.PUBLIC);
            KekropClassField b = field("b", type("java.lang.String"), AccessLevel.PROTECTED);
            KekropClassField c = field("c", prim(SimpleTypeEnum.DOUBLE), AccessLevel.PRIVATE);
            KekropPlainClass model = hostWith(a, b, c);

            KekropClass<?> readBack = emitReadBack(model);

            assertThat(((KekropPlainClass) readBack).getFieldMap().size()).isEqualTo(3);
            assertThat(readField(readBack, "a")).isEqualTo(a);
            assertThat(readField(readBack, "b")).isEqualTo(b);
            assertThat(readField(readBack, "c")).isEqualTo(c);
        }

        @Test
        void everyVisibilityLevel_roundTripsOnItsOwnField() {

            KekropClassField pub = field("pub", prim(SimpleTypeEnum.INT), AccessLevel.PUBLIC);
            KekropClassField prot = field("prot", prim(SimpleTypeEnum.INT), AccessLevel.PROTECTED);
            KekropClassField pkg =
                    field("pkg", prim(SimpleTypeEnum.INT), AccessLevel.PACKAGE_PRIVATE);
            KekropClassField priv = field("priv", prim(SimpleTypeEnum.INT), AccessLevel.PRIVATE);
            KekropPlainClass model = hostWith(pub, prot, pkg, priv);

            KekropClass<?> readBack = emitReadBack(model);

            assertThat(readField(readBack, "pub").getModifierList().getAccessLevel())
                    .isEqualTo(AccessLevel.PUBLIC);
            assertThat(readField(readBack, "prot").getModifierList().getAccessLevel())
                    .isEqualTo(AccessLevel.PROTECTED);
            assertThat(readField(readBack, "pkg").getModifierList().getAccessLevel())
                    .isEqualTo(AccessLevel.PACKAGE_PRIVATE);
            assertThat(readField(readBack, "priv").getModifierList().getAccessLevel())
                    .isEqualTo(AccessLevel.PRIVATE);
        }

        private KekropClass<?> emitReadBack(KekropClass<?> model) {
            byte[] bytes = mapper.write(model);
            BytecodeAssertions.assertValid(bytes);
            return mapper.read(bytes);
        }
    }

    // --- write(read(bytes)): read javac-shaped field bytes, verify the model and the re-emitted
    // bytes ---

    @Nested
    class ReadThenEmit {

        @Test
        void plainField_fromRawBytecode_isReadIntoTheModel() {

            byte[] bytes = hostWithRawField(ClassFile.ACC_PRIVATE, "count", "I", null, null);

            KekropPlainClass model = (KekropPlainClass) mapper.read(bytes);

            KekropClassField field = model.getFieldMap().get("count");
            assertThat(field).isNotNull();
            assertThat(field.getName()).isEqualTo("count");
            assertThat(field.getType()).isEqualTo(prim(SimpleTypeEnum.INT));
            assertThat(field.getModifierList().getAccessLevel()).isEqualTo(AccessLevel.PRIVATE);
            assertThat(field.getModifierList()).isEmpty();
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        @Test
        void volatileFlag_fromRawBytecode_decodesUnderTheFieldContext() {

            // A genuine javac-shaped volatile field: the 0x0040 bit MUST decode as VOLATILE here
            // (FIELD
            // context), not be dropped as the method-level ACC_BRIDGE (BYTECODE-MODIFIERS-2). This
            // pins that the
            // read wiring passes AccessContext.FIELD, not TYPE/METHOD.
            byte[] bytes =
                    hostWithRawField(
                            ClassFile.ACC_PRIVATE | ClassFile.ACC_VOLATILE,
                            "flag",
                            "Z",
                            null,
                            null);

            KekropPlainClass model = (KekropPlainClass) mapper.read(bytes);

            KekropClassField flag = model.getFieldMap().get("flag");
            assertThat(flag).isNotNull();
            assertThat(flag.getModifierList()).containsExactly(KekropModifier.VOLATILE);
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        @Test
        void referenceTypedField_fromRawBytecode_mapsTheDescriptorToADottedType() {

            byte[] bytes =
                    hostWithRawField(
                            ClassFile.ACC_PROTECTED, "dep", "Lcom/example/Dependency;", null, null);

            KekropPlainClass model = (KekropPlainClass) mapper.read(bytes);

            KekropClassField dep = model.getFieldMap().get("dep");
            assertThat(dep).isNotNull();
            assertThat(dep.getType()).isEqualTo(type("com.example.Dependency"));
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        @Test
        void fieldAnnotation_fromRawBytecode_isReadOntoTheField() {

            byte[] bytes =
                    hostWithRawField(
                            ClassFile.ACC_PRIVATE,
                            "dep",
                            "Lcom/example/Dependency;",
                            null,
                            fb ->
                                    fb.with(
                                            RuntimeVisibleAnnotationsAttribute.of(
                                                    Annotation.of(
                                                            ClassDesc.ofDescriptor(
                                                                    "Lcom/example/Anno;"),
                                                            AnnotationElement.ofInt("value", 7)))));

            KekropPlainClass model = (KekropPlainClass) mapper.read(bytes);

            KekropClassField dep = model.getFieldMap().get("dep");
            assertThat(dep).isNotNull();
            KekropAnnotation anno = dep.getAnnotationMap().get(type(ANNO_QNAME));
            assertThat(anno).isNotNull();
            KekropAnnotationParameter valueParam = anno.getValues().get("value");
            assertThat(valueParam).isNotNull();
            assertThat(valueParam.getValue()).isEqualTo(7);
            BytecodeAssertions.assertValid(mapper.write(model));
        }
    }

    // --- the translator holds no state between calls (cross-cutting contract)
    // ------------------------

    @Nested
    class Statelessness {

        @Test
        void sameInstance_readsTwoClassesWithDifferentFieldsIndependently() {

            byte[] firstBytes =
                    rawClass("com/example/First", fb -> {}, ClassFile.ACC_PRIVATE, "alpha", "I");
            byte[] secondBytes =
                    rawClass(
                            "com/example/Second",
                            fb -> {},
                            ClassFile.ACC_PUBLIC,
                            "beta",
                            "Ljava/lang/String;");

            KekropPlainClass first = (KekropPlainClass) mapper.read(firstBytes);
            KekropPlainClass second = (KekropPlainClass) mapper.read(secondBytes);

            // No bleed-through: each class carries only its own single field.
            assertThat(first.getFieldMap().size()).isEqualTo(1);
            assertThat(first.getFieldMap().get("alpha")).isNotNull();
            assertThat(first.getFieldMap().get("beta")).isNull();
            assertThat(second.getFieldMap().size()).isEqualTo(1);
            assertThat(second.getFieldMap().get("beta")).isNotNull();
            assertThat(second.getFieldMap().get("alpha")).isNull();
        }
    }

    // === helpers
    // ====================================================================================

    private static KekropClassField field(
            String name, KekropType type, AccessLevel access, KekropModifier... modifiers) {
        KekropClassFieldBuilder builder =
                new KekropClassFieldBuilder(name, type).withAccessLevel(access);
        for (KekropModifier modifier : modifiers) {
            builder.withModifier(modifier);
        }
        return builder.build();
    }

    private static KekropPlainClass hostWith(KekropClassField... fields) {
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder(HOST_QNAME).withAccessLevel(AccessLevel.PUBLIC);
        for (KekropClassField field : fields) {
            builder.withField(field);
        }
        return builder.build();
    }

    private static KekropClassField readField(KekropClass<?> clazz, String name) {
        return ((KekropPlainClass) clazz).getFieldMap().get(name);
    }

    /** A minimal host class declaring exactly one raw field (independent of our own emitter). */
    private static byte[] hostWithRawField(
            int access, String name, String descriptor, Object value, Consumer<FieldBuilder> body) {
        return rawClass(
                HOST_INTERNAL_NAME,
                fb -> {
                    if (value != null) {
                        fb.with(ConstantValueAttribute.of((ConstantDesc) value));
                    }
                    if (body != null) {
                        body.accept(fb);
                    }
                },
                access,
                name,
                descriptor);
    }

    /** A named host class declaring one raw field, used to prove read-calls do not share state. */
    private static byte[] rawClass(
            String internalName,
            Consumer<FieldBuilder> body,
            int access,
            String fieldName,
            String descriptor) {
        return ClassFile.of()
                .build(
                        ClassDesc.ofInternalName(internalName),
                        clb -> {
                            clb.withVersion(ClassFile.JAVA_21_VERSION, 0);
                            clb.withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_SUPER);
                            clb.withSuperclass(ConstantDescs.CD_Object);
                            clb.withField(
                                    fieldName,
                                    ClassDesc.ofDescriptor(descriptor),
                                    fb -> {
                                        fb.withFlags(access);
                                        body.accept(fb);
                                    });
                        });
    }

    private static KekropComplexType type(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static KekropType prim(SimpleTypeEnum kind) {
        return new KekropSimpleTypeBuilder().withType(kind).build();
    }

    private static KekropType arrayOf(KekropType element) {
        return new KekropArrayTypeBuilder().withType(element).build();
    }
}
