package org.kekrop.model.ast.class_.interface_;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;
import org.kekrop.model.ast.typeparam.KekropTypeParameter;
import org.kekrop.model.ast.typeparam.KekropTypeParameterBuilder;

@DisplayName("KekropInterfaceBuilder Tests")
class KekropInterfaceBuilderTest {

    private static KekropComplexType type(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    @Test
    @DisplayName("Should build a public interface")
    void shouldBuildPublicInterface() {
        KekropInterface kekropInterface =
                new KekropInterfaceBuilder("com.example.Service")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .build();

        assertThat(kekropInterface.getType().getName()).isEqualTo("com.example.Service");
    }

    @Test
    @DisplayName("Should build a public interface extending another interface")
    void shouldBuildWithSuperInterface() {
        KekropInterface kekropInterface =
                new KekropInterfaceBuilder("com.example.Service")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withInterface(type("com.example.Base"))
                        .build();

        assertThat(kekropInterface.getInterfaceList().size()).isEqualTo(1);
    }

    // Pins MODEL-MODIFIERS-1
    @Test
    @DisplayName("Should reject a non-public interface")
    void shouldRejectNonPublic() {
        assertThatThrownBy(() ->
                        new KekropInterfaceBuilder("com.example.Service")
                                .withAccessLevel(AccessLevel.PRIVATE)
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("must have PUBLIC access level");
    }

    @Test
    @DisplayName("Should reject a disallowed modifier such as FINAL")
    void shouldRejectDisallowedModifier() {
        assertThatThrownBy(() ->
                        new KekropInterfaceBuilder("com.example.Service")
                                .withAccessLevel(AccessLevel.PUBLIC)
                                .withModifier(KekropModifier.FINAL)
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("is not allowed for interface");
    }

    // Pins MODEL-MODIFIERS-2
    @Test
    @DisplayName("Should build a sealed interface with a permitted subclass")
    void shouldBuildSealedInterfaceWithPermittedSubclass() {
        KekropInterface kekropInterface =
                new KekropInterfaceBuilder("com.example.Shape")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.SEALED)
                        .withPermittedSubclass(type("com.example.Circle"))
                        .build();

        assertThat(kekropInterface.getModifierList()).contains(KekropModifier.SEALED);
        assertThat(kekropInterface.getPermittedSubclassList())
                .containsExactly(type("com.example.Circle"));
    }

    @Test
    @DisplayName("Should build a non-sealed interface")
    void shouldBuildNonSealedInterface() {
        KekropInterface kekropInterface =
                new KekropInterfaceBuilder("com.example.Extension")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.NON_SEALED)
                        .build();

        assertThat(kekropInterface.getModifierList()).contains(KekropModifier.NON_SEALED);
    }

    @Test
    @DisplayName("Should reject a sealed interface without any permitted subclass")
    void shouldRejectSealedInterfaceWithoutPermittedSubclass() {
        // The sealed/permitted coupling is owned by the base validator and must survive the
        // widening:
        // SEALED without a permits list is still rejected (mirrors `sealed` requiring `permits`).
        assertThatThrownBy(() ->
                        new KekropInterfaceBuilder("com.example.Shape")
                                .withAccessLevel(AccessLevel.PUBLIC)
                                .withModifier(KekropModifier.SEALED)
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("permitted subclass");
    }

    // --- Mutation flag: every mutator this class adds on top of KekropClassBuilder ------

    // Pins MODEL-MUTATION-7
    @Test
    @DisplayName("The copy constructor from an existing KekropInterface does not mark mutated")
    void copyConstructorDoesNotMarkMutated() throws KekropStructureException {
        KekropInterface original =
                new KekropInterfaceBuilder("com.example.Service")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .build();

        assertThat(new KekropInterfaceBuilder(original).isMutated()).isFalse();
    }

    // Pins MODEL-MUTATION-4
    @Test
    @DisplayName("withTypeParameter flips the mutation flag")
    void withTypeParameterFlipsMutationFlag() throws KekropStructureException {
        KekropInterfaceBuilder builder = new KekropInterfaceBuilder("com.example.Service");
        assertThat(builder.isMutated()).isFalse();

        KekropTypeParameter typeParameter = new KekropTypeParameterBuilder().withName("T").build();
        builder.withTypeParameter(typeParameter);

        assertThat(builder.isMutated()).isTrue();
    }

    // Pins MODEL-MUTATION-4
    @Test
    @DisplayName("withInterface flips the mutation flag")
    void withInterfaceFlipsMutationFlag() throws KekropStructureException {
        KekropInterfaceBuilder builder = new KekropInterfaceBuilder("com.example.Service");
        assertThat(builder.isMutated()).isFalse();

        builder.withInterface(type("com.example.Base"));

        assertThat(builder.isMutated()).isTrue();
    }

    // Pins MODEL-MUTATION-4
    @Test
    @DisplayName("withField flips the mutation flag")
    void withFieldFlipsMutationFlag() throws KekropStructureException {
        KekropInterfaceBuilder builder = new KekropInterfaceBuilder("com.example.Service");
        assertThat(builder.isMutated()).isFalse();

        KekropSimpleType intType =
                new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
        KekropClassField field = new KekropClassFieldBuilder("MAGIC", intType).build();
        builder.withField(field);

        assertThat(builder.isMutated()).isTrue();
    }
}
