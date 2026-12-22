package org.kekrop.bytecode.type;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.constant.ClassDesc;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.BytecodeException;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.array.KekropArrayType;
import org.kekrop.model.ast.type.array.KekropArrayTypeBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Specification for {@link TypeMapper}: {@code KekropType} ↔ JVM type descriptor and reference
 * type ↔ JVM internal name, both directions, plus round-trip closure. Scope is primitives + {@code
 * void}, argument-free reference types, and arrays (see BYTECODE-TYPES-1).
 * Generic signatures are explicitly out of scope here.
 * <p>
 * The JDK's {@link ClassDesc} and {@link Class#descriptorString()} are used as an independent oracle for the descriptor/internal-name strings so the
 * expected values are not merely this test's own restatement of the contract.
 */
class TypeMapperTest {

    // --- helpers: real model instances only (mocking model nodes is prohibited) ---

    private static KekropSimpleType simple(SimpleTypeEnum kind) {
        return new KekropSimpleTypeBuilder().withType(kind).build();
    }

    private static KekropComplexType complex(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static KekropArrayType arrayOf(KekropType element) {
        return new KekropArrayTypeBuilder().withType(element).build();
    }

    /** The primitive/void descriptor table from BYTECODE-TYPES-1 (insertion order kept for readable failures). */
    private static Map<SimpleTypeEnum, String> primitiveDescriptors() {
        Map<SimpleTypeEnum, String> table = new LinkedHashMap<>();
        table.put(SimpleTypeEnum.BOOLEAN, "Z");
        table.put(SimpleTypeEnum.BYTE, "B");
        table.put(SimpleTypeEnum.CHAR, "C");
        table.put(SimpleTypeEnum.DOUBLE, "D");
        table.put(SimpleTypeEnum.FLOAT, "F");
        table.put(SimpleTypeEnum.INT, "I");
        table.put(SimpleTypeEnum.LONG, "J");
        table.put(SimpleTypeEnum.SHORT, "S");
        table.put(SimpleTypeEnum.VOID, "V");
        return table;
    }

    // --- toDescriptor ---

    // BYTECODE-TYPES-1
    @Test
    void toDescriptor_primitive_returnsJvmPrimitiveDescriptor() {

        primitiveDescriptors()
                .forEach((kind, expected) -> {
                    String descriptor = TypeMapper.toDescriptor(simple(kind));

                    assertThat(descriptor).as("descriptor of %s", kind).isEqualTo(expected);
                    // Oracle: ClassDesc parses the same string back to a sort with the same
                    // descriptor.
                    assertThat(ClassDesc.ofDescriptor(descriptor).descriptorString())
                            .isEqualTo(expected);
                });
    }

    // BYTECODE-TYPES-1
    @Test
    void toDescriptor_referenceType_returnsObjectDescriptor() {

        String descriptor = TypeMapper.toDescriptor(complex("java.lang.String"));

        assertThat(descriptor).isEqualTo("Ljava/lang/String;");
        assertThat(descriptor).isEqualTo(String.class.descriptorString());
    }

    // BYTECODE-TYPES-1
    @Test
    void toDescriptor_arrayOfPrimitive_prependsSingleBracket() {

        String descriptor = TypeMapper.toDescriptor(arrayOf(simple(SimpleTypeEnum.INT)));

        assertThat(descriptor).isEqualTo("[I");
        assertThat(descriptor).isEqualTo(int[].class.descriptorString());
    }

    @Test
    void toDescriptor_arrayOfReference_prependsBracketToObjectDescriptor() {

        String descriptor = TypeMapper.toDescriptor(arrayOf(complex("java.lang.String")));

        assertThat(descriptor).isEqualTo("[Ljava/lang/String;");
        assertThat(descriptor).isEqualTo(String[].class.descriptorString());
    }

    // BYTECODE-TYPES-1
    @Test
    void toDescriptor_multiDimensionalArray_prependsOneBracketPerDimension() {

        String descriptor = TypeMapper.toDescriptor(arrayOf(arrayOf(simple(SimpleTypeEnum.INT))));

        assertThat(descriptor).isEqualTo("[[I");
        assertThat(descriptor).isEqualTo(int[][].class.descriptorString());
    }

    // --- fromDescriptor ---

    // BYTECODE-TYPES-1
    @Test
    void fromDescriptor_primitiveDescriptor_returnsSimpleType() {

        primitiveDescriptors()
                .forEach((kind, descriptor) -> {
                    KekropType type = TypeMapper.fromDescriptor(descriptor);

                    assertThat(type)
                            .as("model type of descriptor %s", descriptor)
                            .isEqualTo(simple(kind));
                });
    }

    @Test
    void fromDescriptor_objectDescriptor_returnsArgumentFreeComplexType() {

        KekropType type = TypeMapper.fromDescriptor("Ljava/lang/String;");

        assertThat(type).isEqualTo(complex("java.lang.String"));
        assertThat(type)
                .isInstanceOfSatisfying(
                        KekropComplexType.class,
                        complex -> assertThat(complex.getArgumentList().isEmpty()).isTrue());
    }

    // BYTECODE-TYPES-1
    @Test
    void fromDescriptor_arrayDescriptor_returnsArrayType() {

        KekropType type = TypeMapper.fromDescriptor("[I");

        assertThat(type).isEqualTo(arrayOf(simple(SimpleTypeEnum.INT)));
    }

    @Test
    void fromDescriptor_multiDimensionalArrayDescriptor_returnsNestedArrayType() {

        KekropType type = TypeMapper.fromDescriptor("[[Ljava/lang/String;");

        assertThat(type).isEqualTo(arrayOf(arrayOf(complex("java.lang.String"))));
    }

    // --- internal name ---

    // BYTECODE-TYPES-1
    @Test
    void toInternalName_referenceType_returnsSlashSeparatedName() {

        String internalName = TypeMapper.toInternalName(complex("java.lang.String"));

        assertThat(internalName).isEqualTo("java/lang/String");
        assertThat(internalName).isEqualTo(String.class.getName().replace('.', '/'));
    }

    // BYTECODE-TYPES-1
    @Test
    void fromInternalName_internalName_returnsArgumentFreeComplexType() {

        KekropComplexType type = TypeMapper.fromInternalName("java/lang/String");

        assertThat(type).isEqualTo(complex("java.lang.String"));
        assertThat(type.getArgumentList().isEmpty()).isTrue();
    }

    // --- round trips (each node must travel both ways, per the plan) ---

    @Test
    void roundTrip_primitive_modelToDescriptorToModel() {

        primitiveDescriptors()
                .keySet()
                .forEach(kind -> {
                    KekropSimpleType original = simple(kind);

                    KekropType reconstructed =
                            TypeMapper.fromDescriptor(TypeMapper.toDescriptor(original));

                    assertThat(reconstructed).as("round-trip of %s", kind).isEqualTo(original);
                });
    }

    @Test
    void roundTrip_referenceType_modelToDescriptorToModel() {

        KekropComplexType original = complex("java.util.List");

        KekropType reconstructed = TypeMapper.fromDescriptor(TypeMapper.toDescriptor(original));

        assertThat(reconstructed).isEqualTo(original);
    }

    @Test
    void roundTrip_array_modelToDescriptorToModel() {

        KekropArrayType original = arrayOf(arrayOf(complex("java.lang.String")));

        KekropType reconstructed = TypeMapper.fromDescriptor(TypeMapper.toDescriptor(original));

        assertThat(reconstructed).isEqualTo(original);
    }

    @Test
    void roundTrip_descriptor_stringToModelToString() {

        String original = "[Ljava/lang/Object;";

        String reconstructed = TypeMapper.toDescriptor(TypeMapper.fromDescriptor(original));

        assertThat(reconstructed).isEqualTo(original);
    }

    @Test
    void roundTrip_internalName_modelToNameToModel() {

        KekropComplexType original = complex("com.example.Foo");

        KekropComplexType reconstructed =
                TypeMapper.fromInternalName(TypeMapper.toInternalName(original));

        assertThat(reconstructed).isEqualTo(original);
    }

    @Test
    void roundTrip_internalName_stringToModelToString() {

        String original = "com/example/Foo";

        String reconstructed = TypeMapper.toInternalName(TypeMapper.fromInternalName(original));

        assertThat(reconstructed).isEqualTo(original);
    }

    // --- malformed input → BytecodeException (BYTECODE-TYPES-1) ---

    // BYTECODE-TYPES-2
    @Test
    void fromDescriptor_unknownPrimitiveChar_throwsBytecodeException() {

        // 'Q' is not a JVM base type / descriptor prefix.
        assertThatThrownBy(() -> TypeMapper.fromDescriptor("Q"))
                .isInstanceOf(BytecodeException.class);
    }

    // BYTECODE-TYPES-2
    @Test
    void fromDescriptor_referenceDescriptorMissingSemicolon_throwsBytecodeException() {

        assertThatThrownBy(() -> TypeMapper.fromDescriptor("Ljava/lang/String"))
                .isInstanceOf(BytecodeException.class);
    }

    // BYTECODE-TYPES-2
    @Test
    void fromDescriptor_emptyString_throwsBytecodeException() {

        assertThatThrownBy(() -> TypeMapper.fromDescriptor(""))
                .isInstanceOf(BytecodeException.class);
    }

    // BYTECODE-TYPES-2
    @Test
    void fromInternalName_emptyString_throwsBytecodeException() {

        assertThatThrownBy(() -> TypeMapper.fromInternalName(""))
                .isInstanceOf(BytecodeException.class);
    }

    // BYTECODE-TYPES-2
    @Test
    void fromInternalName_blankString_throwsBytecodeException() {

        assertThatThrownBy(() -> TypeMapper.fromInternalName("   "))
                .isInstanceOf(BytecodeException.class);
    }
}
