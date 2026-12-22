package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.classfile.ClassFile;
import java.lang.classfile.attribute.ConstantValueAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDesc;
import java.lang.constant.ConstantDescs;
import java.lang.reflect.Field;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.literal.boolean_.BooleanLiteralExpression;
import org.kekrop.model.ast.expression.literal.boolean_.BooleanLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.char_.CharLiteralExpression;
import org.kekrop.model.ast.expression.literal.char_.CharLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.double_.DoubleLiteralExpression;
import org.kekrop.model.ast.expression.literal.double_.DoubleLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.float_.FloatLiteralExpression;
import org.kekrop.model.ast.expression.literal.float_.FloatLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpression;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.long_.LongLiteralExpression;
import org.kekrop.model.ast.expression.literal.long_.LongLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.null_.NullExpression;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpression;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpressionBuilder;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Round-trip specification for the field {@code ConstantValue} attribute through the
 * {@link BytecodeMapper} facade: a compile-time constant on a {@code static final}
 * field — carried in the class file by the {@code ConstantValue} attribute (JVMS §4.7.2) — must survive
 * {@code read → write}. The model already carries {@code KekropClassField.initialValue}
 * ({@code KekropExpression}); this suite pins the symmetric wiring of that field to and from the Class-File API
 * field's {@code ConstantValue} attribute.
 * <p>
 * <strong>Two oracles, applied together.</strong> (1) <em>Model equality of the initial value</em> —
 * {@code KekropVariable.equals} pointedly <em>excludes</em> {@code initialValue}, so field-level
 * {@code isEqualTo} would be a vacuous check here; every assertion drills into
 * {@link KekropClassField#getInitialValue()} directly. (2) <em>Execution</em> — the re-emitted bytes are
 * verified with the {@link BytecodeAssertions} JVM verifier, loaded with a throwaway {@link BytesClassLoader}, and the
 * {@code static final} field's value is read reflectively, proving the constant is not merely present in
 * the model but genuinely materialized in the class file.
 * <p>
 * <strong>The mapping.</strong>
 * <ul>
 *   <li>A {@code ConstantValue} is written <em>only</em> when the field is {@code static} <em>and</em>
 *       {@code final} <em>and</em> its {@code initialValue} is a concrete literal. Non-static, non-final,
 *       or non-literal fields never receive one ({@link ConstantValueBoundary}).</li>
 *   <li>There are no {@code Byte}/{@code Short} literal expression types in the model: a
 *       {@code static final byte}/{@code short} constant maps to an {@link IntLiteralExpression}
 *       (the byte-/short-ness is carried by the field descriptor, not the literal).</li>
 *   <li>{@code char} maps to {@link CharLiteralExpression} and {@code boolean} to
 *       {@link BooleanLiteralExpression}; the Class-File API {@code ConstantValue} for all int-shaped constants
 *       ({@code B S C Z I}) is an {@code Integer}, decoded back by the field descriptor.</li>
 *   <li>A general (non-constant) initializer (an instance field {@code = compute()}) is out of scope —
 *       it lives in {@code <init>}/{@code <clinit>} (an opaque body) and a read-in field's
 *       {@code initialValue} stays {@link NullExpression} ({@link ConstantValueBoundary}).</li>
 * </ul>
 * <p>
 * <strong>Execution oracle.</strong> The symmetric mapping
 * carries the constant across the round-trip: {@code ClassModelVisitor} decodes the field's
 * {@code ConstantValue} attribute (BYTECODE-FIELDS-2) into {@code initialValue} on read, and {@code FieldEmitter} lowers a static-final
 * literal back to a {@code ConstantValue} on write. Each positive test proves the constant survives both
 * in the model (the recovered {@code initialValue} equals the literal) and in the loaded class (the
 * reflected {@code static final} field exposes the value). The {@link ConstantValueBoundary} guards pin
 * the negative side — no {@code ConstantValue} is emitted for a non-static, non-final, or non-literal
 * field, and a read-in field carrying none keeps a {@link NullExpression} initial value.
 */
class ClassFieldConstantValueRoundTripTest {

    private static final String HOST_QNAME = "com.example.Host";
    private static final String HOST_INTERNAL_NAME = "com/example/Host";
    private static final String STRING_QNAME = "java.lang.String";
    private static final String STRING_DESCRIPTOR = "Ljava/lang/String;";

    private final BytecodeMapper mapper = new BytecodeMapper();

    // --- read(write(model)): emit a static-final literal field, verify, read the constant back
    // ----------
    //
    // The model carries a concrete literal initialValue on a static final field; write must lower
    // it to a
    // ConstantValue, so the read-back model recovers the literal AND the loaded class exposes the
    // value.

    @Nested
    class EmitThenRead {

        @Test
        void intConstant_survivesTheRoundTrip() throws Exception {
            KekropExpression literal = intLiteral(42);
            KekropClassField result =
                    emitReadBackField(
                            hostWith(constant("MAX", prim(SimpleTypeEnum.INT), literal)), "MAX");

            assertThat(result.getInitialValue()).isEqualTo(literal);
            assertThat(
                            loadStaticFieldValue(
                                    HOST_QNAME,
                                    "MAX",
                                    mapper.write(
                                            hostWith(
                                                    constant(
                                                            "MAX",
                                                            prim(SimpleTypeEnum.INT),
                                                            literal)))))
                    .isEqualTo(42);
        }

        @Test
        void longConstant_survivesTheRoundTrip() throws Exception {
            KekropExpression literal = longLiteral(9_000_000_000L);
            KekropPlainClass model = hostWith(constant("SPAN", prim(SimpleTypeEnum.LONG), literal));

            assertThat(emitReadBackField(model, "SPAN").getInitialValue()).isEqualTo(literal);
            assertThat(loadStaticFieldValue(HOST_QNAME, "SPAN", mapper.write(model)))
                    .isEqualTo(9_000_000_000L);
        }

        @Test
        void floatConstant_survivesTheRoundTrip() throws Exception {
            KekropExpression literal = floatLiteral(3.5f);
            KekropPlainClass model =
                    hostWith(constant("RATE", prim(SimpleTypeEnum.FLOAT), literal));

            assertThat(emitReadBackField(model, "RATE").getInitialValue()).isEqualTo(literal);
            assertThat(loadStaticFieldValue(HOST_QNAME, "RATE", mapper.write(model)))
                    .isEqualTo(3.5f);
        }

        @Test
        void doubleConstant_survivesTheRoundTrip() throws Exception {
            KekropExpression literal = doubleLiteral(2.718281828);
            KekropPlainClass model = hostWith(constant("E", prim(SimpleTypeEnum.DOUBLE), literal));

            assertThat(emitReadBackField(model, "E").getInitialValue()).isEqualTo(literal);
            assertThat(loadStaticFieldValue(HOST_QNAME, "E", mapper.write(model)))
                    .isEqualTo(2.718281828);
        }

        @Test
        void stringConstant_survivesTheRoundTrip() throws Exception {
            KekropExpression literal = stringLiteral("kekrop");
            KekropPlainClass model = hostWith(constant("TAG", type(STRING_QNAME), literal));

            assertThat(emitReadBackField(model, "TAG").getInitialValue()).isEqualTo(literal);
            assertThat(loadStaticFieldValue(HOST_QNAME, "TAG", mapper.write(model)))
                    .isEqualTo("kekrop");
        }

        // BYTECODE-FIELDS-3
        @Test
        void booleanConstant_survivesTheRoundTrip() throws Exception {
            KekropExpression literal = booleanLiteral(true);
            KekropPlainClass model =
                    hostWith(constant("ENABLED", prim(SimpleTypeEnum.BOOLEAN), literal));

            assertThat(emitReadBackField(model, "ENABLED").getInitialValue()).isEqualTo(literal);
            assertThat(loadStaticFieldValue(HOST_QNAME, "ENABLED", mapper.write(model)))
                    .isEqualTo(true);
        }

        // BYTECODE-FIELDS-3
        @Test
        void charConstant_survivesTheRoundTrip() throws Exception {
            KekropExpression literal = charLiteral('K');
            KekropPlainClass model =
                    hostWith(constant("INITIAL", prim(SimpleTypeEnum.CHAR), literal));

            assertThat(emitReadBackField(model, "INITIAL").getInitialValue()).isEqualTo(literal);
            assertThat(loadStaticFieldValue(HOST_QNAME, "INITIAL", mapper.write(model)))
                    .isEqualTo('K');
        }

        // BYTECODE-FIELDS-5
        @Test
        void byteConstant_survivesTheRoundTripAsAnIntLiteral() throws Exception {
            // No Byte literal type in the model: a static final byte constant maps to an
            // IntLiteral; the
            // byte-ness lives in the descriptor. The loaded field still reflects as a Byte.
            KekropExpression literal = intLiteral(7);
            KekropPlainClass model =
                    hostWith(constant("FLAGS", prim(SimpleTypeEnum.BYTE), literal));

            assertThat(emitReadBackField(model, "FLAGS").getInitialValue()).isEqualTo(literal);
            assertThat(loadStaticFieldValue(HOST_QNAME, "FLAGS", mapper.write(model)))
                    .isEqualTo((byte) 7);
        }

        // BYTECODE-FIELDS-5
        @Test
        void shortConstant_survivesTheRoundTripAsAnIntLiteral() throws Exception {
            // As with byte: short maps to IntLiteral; the descriptor carries the short-ness.
            KekropExpression literal = intLiteral(1234);
            KekropPlainClass model =
                    hostWith(constant("PORT", prim(SimpleTypeEnum.SHORT), literal));

            assertThat(emitReadBackField(model, "PORT").getInitialValue()).isEqualTo(literal);
            assertThat(loadStaticFieldValue(HOST_QNAME, "PORT", mapper.write(model)))
                    .isEqualTo((short) 1234);
        }

        private KekropClassField emitReadBackField(KekropClass<?> model, String name) {
            byte[] bytes = mapper.write(model);
            BytecodeAssertions.assertValid(bytes);
            return readField(mapper.read(bytes), name);
        }
    }

    // --- write(read(bytes)): read a javac-shaped constant, verify the model, re-emit and reflect
    // ---------
    //
    // The canonical bug oracle: a class carrying a real ConstantValue is read into the
    // model, written back through the pipeline, verified, loaded, and the constant is read
    // reflectively.

    @Nested
    class ReadThenEmit {

        // BYTECODE-FIELDS-2
        @Test
        void intConstant_fromRawBytecode_isReadAndReEmitted() throws Exception {
            byte[] input = rawConstant("MAX", "I", 42);

            KekropClassField field = readField(mapper.read(input), "MAX");
            assertThat(field.getInitialValue()).isEqualTo(intLiteral(42));

            byte[] reEmitted = writeBack(input);
            assertThat(loadStaticFieldValue(HOST_QNAME, "MAX", reEmitted)).isEqualTo(42);
        }

        // BYTECODE-FIELDS-2
        @Test
        void longConstant_fromRawBytecode_isReadAndReEmitted() throws Exception {
            byte[] input = rawConstant("SPAN", "J", 9_000_000_000L);

            assertThat(readField(mapper.read(input), "SPAN").getInitialValue())
                    .isEqualTo(longLiteral(9_000_000_000L));
            assertThat(loadStaticFieldValue(HOST_QNAME, "SPAN", writeBack(input)))
                    .isEqualTo(9_000_000_000L);
        }

        // BYTECODE-FIELDS-2
        @Test
        void floatConstant_fromRawBytecode_isReadAndReEmitted() throws Exception {
            byte[] input = rawConstant("RATE", "F", 3.5f);

            assertThat(readField(mapper.read(input), "RATE").getInitialValue())
                    .isEqualTo(floatLiteral(3.5f));
            assertThat(loadStaticFieldValue(HOST_QNAME, "RATE", writeBack(input))).isEqualTo(3.5f);
        }

        // BYTECODE-FIELDS-2
        @Test
        void doubleConstant_fromRawBytecode_isReadAndReEmitted() throws Exception {
            byte[] input = rawConstant("E", "D", 2.718281828);

            assertThat(readField(mapper.read(input), "E").getInitialValue())
                    .isEqualTo(doubleLiteral(2.718281828));
            assertThat(loadStaticFieldValue(HOST_QNAME, "E", writeBack(input)))
                    .isEqualTo(2.718281828);
        }

        // BYTECODE-FIELDS-2
        @Test
        void stringConstant_fromRawBytecode_isReadAndReEmitted() throws Exception {
            byte[] input = rawConstant("TAG", STRING_DESCRIPTOR, "kekrop");

            assertThat(readField(mapper.read(input), "TAG").getInitialValue())
                    .isEqualTo(stringLiteral("kekrop"));
            assertThat(loadStaticFieldValue(HOST_QNAME, "TAG", writeBack(input)))
                    .isEqualTo("kekrop");
        }

        // BYTECODE-FIELDS-2
        @Test
        void booleanConstant_fromRawBytecode_isReadAsABooleanLiteral() throws Exception {
            // A boolean ConstantValue is stored as Integer 1; the read side must decode it, via the
            // 'Z'
            // descriptor, into a BooleanLiteral (not an IntLiteral).
            byte[] input = rawConstant("ENABLED", "Z", 1);

            assertThat(readField(mapper.read(input), "ENABLED").getInitialValue())
                    .isEqualTo(booleanLiteral(true));
            assertThat(loadStaticFieldValue(HOST_QNAME, "ENABLED", writeBack(input)))
                    .isEqualTo(true);
        }

        // BYTECODE-FIELDS-2
        @Test
        void charConstant_fromRawBytecode_isReadAsACharLiteral() throws Exception {
            // A char ConstantValue is stored as Integer 75 ('K'); the 'C' descriptor selects a
            // CharLiteral.
            byte[] input = rawConstant("INITIAL", "C", (int) 'K');

            assertThat(readField(mapper.read(input), "INITIAL").getInitialValue())
                    .isEqualTo(charLiteral('K'));
            assertThat(loadStaticFieldValue(HOST_QNAME, "INITIAL", writeBack(input)))
                    .isEqualTo('K');
        }

        // BYTECODE-FIELDS-2, BYTECODE-FIELDS-5
        @Test
        void byteConstant_fromRawBytecode_isReadAsAnIntLiteral() throws Exception {
            // A byte ConstantValue is stored as Integer 7; with no Byte literal type, the 'B'
            // descriptor
            // yields an IntLiteral. The re-emitted field still reflects as a Byte.
            byte[] input = rawConstant("FLAGS", "B", 7);

            assertThat(readField(mapper.read(input), "FLAGS").getInitialValue())
                    .isEqualTo(intLiteral(7));
            assertThat(loadStaticFieldValue(HOST_QNAME, "FLAGS", writeBack(input)))
                    .isEqualTo((byte) 7);
        }

        // BYTECODE-FIELDS-2, BYTECODE-FIELDS-5
        @Test
        void shortConstant_fromRawBytecode_isReadAsAnIntLiteral() throws Exception {
            byte[] input = rawConstant("PORT", "S", 1234);

            assertThat(readField(mapper.read(input), "PORT").getInitialValue())
                    .isEqualTo(intLiteral(1234));
            assertThat(loadStaticFieldValue(HOST_QNAME, "PORT", writeBack(input)))
                    .isEqualTo((short) 1234);
        }

        private byte[] writeBack(byte[] input) {
            byte[] reEmitted = mapper.write(mapper.read(input));
            BytecodeAssertions.assertValid(reEmitted);
            return reEmitted;
        }
    }

    // --- boundaries (framing #1 and #3): a ConstantValue is emitted ONLY for a static-final
    // literal ------
    //
    // These guards pin the negative side of the mapping. They hold with or without ConstantValue
    // emission for static-final literals and
    // MUST keep holding: a ConstantValue must not leak onto a non-static, non-final, or
    // non-literal field, and a read-in field with no ConstantValue keeps a NullExpression initial
    // value.

    @Nested
    class ConstantValueBoundary {

        // BYTECODE-FIELDS-3
        @Test
        void staticFinalFieldWithoutAConcreteLiteral_getsNoConstantValue() {
            // initialValue defaults to NullExpression (not a concrete literal) — nothing to lower.
            KekropClassField field =
                    new KekropClassFieldBuilder("NOTHING", prim(SimpleTypeEnum.INT))
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withModifier(KekropModifier.STATIC)
                            .withModifier(KekropModifier.FINAL)
                            .build();
            byte[] bytes = mapper.write(hostWith(field));

            BytecodeAssertions.assertValid(bytes);
            assertThat(constantValueOf(bytes, "NOTHING"))
                    .as("no concrete literal ⇒ no ConstantValue")
                    .isNull();
        }

        // BYTECODE-FIELDS-3
        @Test
        void nonStaticFinalFieldWithALiteral_getsNoConstantValue() {
            // A ConstantValue is legal only on a static field; a non-static (instance) final field
            // with a
            // literal must NOT receive one.
            KekropClassField field =
                    new KekropClassFieldBuilder("instanceConst", prim(SimpleTypeEnum.INT))
                            .withAccessLevel(AccessLevel.PRIVATE)
                            .withModifier(KekropModifier.FINAL)
                            .withInitialValue(intLiteral(5))
                            .build();
            byte[] bytes = mapper.write(hostWith(field));

            BytecodeAssertions.assertValid(bytes);
            assertThat(constantValueOf(bytes, "instanceConst"))
                    .as("non-static ⇒ no ConstantValue")
                    .isNull();
        }

        // BYTECODE-FIELDS-3
        @Test
        void staticNonFinalFieldWithALiteral_getsNoConstantValue() {
            KekropClassField field =
                    new KekropClassFieldBuilder("mutable", prim(SimpleTypeEnum.INT))
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withModifier(KekropModifier.STATIC)
                            .withInitialValue(intLiteral(5))
                            .build();
            byte[] bytes = mapper.write(hostWith(field));

            BytecodeAssertions.assertValid(bytes);
            assertThat(constantValueOf(bytes, "mutable"))
                    .as("non-final ⇒ no ConstantValue")
                    .isNull();
        }

        // BYTECODE-FIELDS-6
        @Test
        void plainInstanceFieldFromRawBytecode_keepsANullInitialValue() {
            // Framing #3: a general (non-constant) initializer lives in <init>/<clinit> (an opaque
            // body);
            // a read-in field carrying no ConstantValue keeps initialValue == NullExpression, never
            // a
            // recovered initializer.
            byte[] input = rawField(ClassFile.ACC_PRIVATE, "counter", "I", null);

            KekropExpression initialValue =
                    readField(mapper.read(input), "counter").getInitialValue();

            assertThat(initialValue).isInstanceOf(NullExpression.class);
        }
    }

    // === helpers: model builders
    // ======================================================================

    private static KekropClassField constant(
            String name, KekropType type, KekropExpression literal) {
        return new KekropClassFieldBuilder(name, type)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.STATIC)
                .withModifier(KekropModifier.FINAL)
                .withInitialValue(literal)
                .build();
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

    private static KekropType prim(SimpleTypeEnum kind) {
        return new KekropSimpleTypeBuilder().withType(kind).build();
    }

    private static KekropType type(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static IntLiteralExpression intLiteral(int value) {
        return new IntLiteralExpressionBuilder().withValue(value).build();
    }

    private static LongLiteralExpression longLiteral(long value) {
        return new LongLiteralExpressionBuilder().withValue(value).build();
    }

    private static FloatLiteralExpression floatLiteral(float value) {
        return new FloatLiteralExpressionBuilder().withValue(value).build();
    }

    private static DoubleLiteralExpression doubleLiteral(double value) {
        return new DoubleLiteralExpressionBuilder().withValue(value).build();
    }

    private static StringLiteralExpression stringLiteral(String value) {
        return new StringLiteralExpressionBuilder().withValue(value).build();
    }

    private static BooleanLiteralExpression booleanLiteral(boolean value) {
        return new BooleanLiteralExpressionBuilder().withValue(value).build();
    }

    private static CharLiteralExpression charLiteral(char value) {
        return new CharLiteralExpressionBuilder().withValue(value).build();
    }

    // === helpers: raw, javac-shaped bytecode (independent of our own emitter)
    // ==========================

    /** A host class declaring one {@code public static final} field with the given ConstantValue. */
    private static byte[] rawConstant(String name, String descriptor, Object value) {
        return rawField(
                ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC | ClassFile.ACC_FINAL,
                name,
                descriptor,
                value);
    }

    /** A host class declaring exactly one raw field with the given access, descriptor and value. */
    private static byte[] rawField(int access, String name, String descriptor, Object value) {
        return ClassFile.of()
                .build(
                        ClassDesc.ofInternalName(HOST_INTERNAL_NAME),
                        clb -> {
                            clb.withVersion(ClassFile.JAVA_21_VERSION, 0);
                            clb.withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_SUPER);
                            clb.withSuperclass(ConstantDescs.CD_Object);
                            clb.withField(
                                    name,
                                    ClassDesc.ofDescriptor(descriptor),
                                    fb -> {
                                        fb.withFlags(access);
                                        if (value != null) {
                                            fb.with(
                                                    ConstantValueAttribute.of(
                                                            (ConstantDesc) value));
                                        }
                                    });
                        });
    }

    // === helpers: oracles
    // =============================================================================

    /** Loads the class and reads the named {@code static} field reflectively (the execution oracle). */
    private static Object loadStaticFieldValue(String binaryName, String fieldName, byte[] bytes)
            throws Exception {
        BytecodeAssertions.assertValid(bytes);
        Class<?> loaded = new BytesClassLoader().define(binaryName, bytes);
        Field field = loaded.getDeclaredField(fieldName);
        field.setAccessible(true);
        return field.get(null);
    }

    /** Reads back the {@code ConstantValue} of the named field, or {@code null} when it has none. */
    private static Object constantValueOf(byte[] bytes, String fieldName) {
        return ClassFile.of().parse(bytes).fields().stream()
                .filter(field -> field.fieldName().equalsString(fieldName))
                .findFirst()
                .flatMap(field ->
                        field.findAttribute(java.lang.classfile.Attributes.constantValue()))
                .map(attribute -> (Object) attribute.constant().constantValue())
                .orElse(null);
    }

    /** A minimal class loader that defines a class from a byte array. */
    private static final class BytesClassLoader extends ClassLoader {
        Class<?> define(String binaryName, byte[] bytes) {
            return defineClass(binaryName, bytes, 0, bytes.length);
        }
    }
}
