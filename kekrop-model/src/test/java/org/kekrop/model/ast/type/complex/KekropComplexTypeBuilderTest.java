package org.kekrop.model.ast.type.complex;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.typearg.KekropTypeArgument;
import org.kekrop.model.ast.typearg.KekropTypeArgumentBuilder;
import org.kekrop.model.ast.typearg.list.KekropTypeArgumentList;

/**
 * Contract tests for {@link KekropComplexTypeBuilder} and {@link KekropComplexType}.
 * <p>
 * Covers review items 1 ({@code equals}/{@code hashCode} must account for {@code argumentList})
 * and 2 (fail-fast qualified-name validation) of the model package review.
 */
@DisplayName("KekropComplexTypeBuilder / KekropComplexType Tests")
class KekropComplexTypeBuilderTest {

    private static KekropComplexType complexType(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static KekropTypeArgumentList argumentsOf(String... typeNames) {
        KekropTypeArgument[] arguments = new KekropTypeArgument[typeNames.length];
        for (int i = 0; i < typeNames.length; i++) {
            // The KekropTypeArgument constructor is package-private; assemble through its builder.
            arguments[i] = new KekropTypeArgumentBuilder(complexType(typeNames[i])).build();
        }
        return KekropTypeArgumentList.of(arguments);
    }

    // --- Item 2: fail-fast validation ---

    @Test
    @DisplayName("Should build complex type with a valid qualified name")
    void shouldBuildWithValidQualifiedName() {
        KekropComplexType type = complexType("java.util.List");

        assertThat(type.getName()).isEqualTo("java.util.List");
        assertThat(type.getArgumentList()).isEmpty();
    }

    @Test
    @DisplayName("Should throw NullPointerException when qualified name is never set")
    void shouldThrowWhenQNameIsNull() {
        assertThatThrownBy(() -> new KekropComplexTypeBuilder().build())
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("Qualified name must not be null");
    }

    @Test
    @DisplayName("Should throw KekropStructureException when qualified name is blank")
    void shouldThrowWhenQNameIsBlank() {
        // A blank name is now reported uniformly through the framework exception (review item 4):
        // isValidQualifiedIdentifier rejects it on the same path as any other malformed name.
        assertThatThrownBy(() -> complexType("   "))
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("Invalid qualified name");
    }

    @Test
    @DisplayName("Should reject a qualified name whose segment starts with a digit")
    void shouldRejectQNameStartingWithDigit() {
        assertThatThrownBy(() -> complexType("com.example.1Bad"))
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("Invalid qualified name");
    }

    @Test
    @DisplayName("Should reject a qualified name containing an illegal character")
    void shouldRejectQNameWithIllegalCharacter() {
        assertThatThrownBy(() -> complexType("com.example.Bad-Name"))
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("Invalid qualified name");
    }

    @Test
    @DisplayName("Should reject a qualified name that is a reserved Java keyword")
    void shouldRejectQNameThatIsKeyword() {
        assertThatThrownBy(() -> complexType("com.example.int"))
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("Invalid qualified name");
    }

    // --- Item 1: equals/hashCode must include argumentList ---

    @Test
    @DisplayName("Should treat distinct generic instantiations as unequal")
    void shouldDistinguishDistinctGenericInstantiations() {
        KekropComplexType listOfString =
                new KekropComplexTypeBuilder()
                        .withQName("java.util.List")
                        .withArgumentList(argumentsOf("java.lang.String"))
                        .build();
        KekropComplexType listOfInteger =
                new KekropComplexTypeBuilder()
                        .withQName("java.util.List")
                        .withArgumentList(argumentsOf("java.lang.Integer"))
                        .build();

        assertThat(listOfString).isNotEqualTo(listOfInteger);
        assertThat(listOfString.hashCode()).isNotEqualTo(listOfInteger.hashCode());
    }

    @Test
    @DisplayName("Should treat identical generic instantiations as equal")
    void shouldTreatIdenticalGenericInstantiationsAsEqual() {
        KekropComplexType first =
                new KekropComplexTypeBuilder()
                        .withQName("java.util.List")
                        .withArgumentList(argumentsOf("java.lang.String"))
                        .build();
        KekropComplexType second =
                new KekropComplexTypeBuilder()
                        .withQName("java.util.List")
                        .withArgumentList(argumentsOf("java.lang.String"))
                        .build();

        assertThat(first).isEqualTo(second).hasSameHashCodeAs(second);
    }

    @Test
    @DisplayName("Should distinguish a raw type from its parameterized instantiation")
    void shouldDistinguishRawFromParameterized() {
        KekropComplexType raw = complexType("java.util.List");
        KekropComplexType parameterized =
                new KekropComplexTypeBuilder()
                        .withQName("java.util.List")
                        .withArgumentList(argumentsOf("java.lang.String"))
                        .build();

        assertThat(raw).isNotEqualTo(parameterized);
    }

    @Test
    @DisplayName("Should not be equal to null or to a foreign type")
    void shouldNotEqualNullOrForeignType() {
        KekropComplexType type = complexType("java.util.List");

        assertThat(type).isNotEqualTo(null);
        assertThat(type).isNotEqualTo("java.util.List");
    }
}
