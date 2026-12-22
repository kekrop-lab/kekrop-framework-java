package org.kekrop.model.ast.class_.enum_;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.method.constructor.KekropConstructor;
import org.kekrop.model.ast.method.constructor.KekropConstructorBuilder;
import org.kekrop.model.ast.method.instanceinit.KekropInstanceInitializer;
import org.kekrop.model.ast.method.instanceinit.KekropInstanceInitializerBuilder;
import org.kekrop.model.ast.method.staticinit.KekropStaticInitializer;
import org.kekrop.model.ast.method.staticinit.KekropStaticInitializerBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

@DisplayName("KekropEnumBuilder Tests")
class KekropEnumBuilderTest {

    @Test
    @DisplayName("Should build an enum with a valid qualified name")
    void shouldBuildSimpleEnum() {
        KekropEnum kekropEnum = new KekropEnumBuilder("com.example.Color").build();

        assertThat(kekropEnum.getType().getName()).isEqualTo("com.example.Color");
    }

    @Test
    @DisplayName("Should throw when the qualified name is never set")
    void shouldRejectMissingQName() {
        assertThatThrownBy(() -> new KekropEnumBuilder().build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("Enum must have a qname");
    }

    // Pins MODEL-MODIFIERS-1
    @Test
    @DisplayName("Should reject an ABSTRACT enum")
    void shouldRejectAbstract() {
        assertThatThrownBy(() ->
                        new KekropEnumBuilder("com.example.Color")
                                .withModifier(KekropModifier.ABSTRACT)
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("is not allowed for enum");
    }

    @Test
    @DisplayName("Should reject a FINAL enum")
    void shouldRejectFinal() {
        assertThatThrownBy(() ->
                        new KekropEnumBuilder("com.example.Color")
                                .withModifier(KekropModifier.FINAL)
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("is not allowed for enum");
    }

    @Test
    @DisplayName("Should reject a non-private constructor")
    void shouldRejectNonPrivateConstructor() {
        KekropClass<?> owner = new KekropPlainClassBuilder().withQName("com.example.Color").build();
        KekropConstructor publicConstructor =
                new KekropConstructorBuilder()
                        .withOwnClass(owner)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .build();

        assertThatThrownBy(() ->
                        new KekropEnumBuilder("com.example.Color")
                                .withConstructor(publicConstructor)
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("must be private");
    }

    // --- Mutation flag: every mutator this class adds on top of KekropClassBuilder ------

    // Pins MODEL-MUTATION-7
    @Test
    @DisplayName("The copy constructor from an existing KekropEnum does not mark mutated")
    void copyConstructorDoesNotMarkMutated() throws KekropStructureException {
        KekropEnum original = new KekropEnumBuilder("com.example.Color").build();

        assertThat(new KekropEnumBuilder(original).isMutated()).isFalse();
    }

    // Pins MODEL-MUTATION-4
    @Test
    @DisplayName("withField flips the mutation flag")
    void withFieldFlipsMutationFlag() throws KekropStructureException {
        KekropEnumBuilder builder = new KekropEnumBuilder("com.example.Color");
        assertThat(builder.isMutated()).isFalse();

        KekropSimpleType intType =
                new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
        KekropClassField field = new KekropClassFieldBuilder("count", intType).build();
        builder.withField(field);

        assertThat(builder.isMutated()).isTrue();
    }

    // Pins MODEL-MUTATION-4
    @Test
    @DisplayName("withConstructor flips the mutation flag")
    void withConstructorFlipsMutationFlag() throws KekropStructureException {
        KekropEnumBuilder builder = new KekropEnumBuilder("com.example.Color");
        assertThat(builder.isMutated()).isFalse();

        KekropClass<?> owner = new KekropPlainClassBuilder().withQName("com.example.Color").build();
        KekropConstructor privateConstructor =
                new KekropConstructorBuilder()
                        .withOwnClass(owner)
                        .withAccessLevel(AccessLevel.PRIVATE)
                        .build();
        builder.withConstructor(privateConstructor);

        assertThat(builder.isMutated()).isTrue();
    }

    // Pins MODEL-MUTATION-4
    @Test
    @DisplayName("withEnumConstant flips the mutation flag")
    void withEnumConstantFlipsMutationFlag() throws KekropStructureException {
        KekropEnumBuilder builder = new KekropEnumBuilder("com.example.Color");
        assertThat(builder.isMutated()).isFalse();

        KekropEnumConstant constant = new KekropEnumConstantBuilder().withName("RED").build();
        builder.withEnumConstant(constant);

        assertThat(builder.isMutated()).isTrue();
    }

    // Pins MODEL-MUTATION-4
    @Test
    @DisplayName("withInterface flips the mutation flag")
    void withInterfaceFlipsMutationFlag() throws KekropStructureException {
        KekropEnumBuilder builder = new KekropEnumBuilder("com.example.Color");
        assertThat(builder.isMutated()).isFalse();

        KekropComplexType interfaceType =
                new KekropComplexTypeBuilder().withQName("com.example.Marker").build();
        builder.withInterface(interfaceType);

        assertThat(builder.isMutated()).isTrue();
    }

    // Pins MODEL-MUTATION-4
    @Test
    @DisplayName("withStaticInitializer flips the mutation flag")
    void withStaticInitializerFlipsMutationFlag() throws KekropStructureException {
        KekropEnumBuilder builder = new KekropEnumBuilder("com.example.Color");
        assertThat(builder.isMutated()).isFalse();

        KekropClass<?> owner = new KekropPlainClassBuilder().withQName("com.example.Color").build();
        KekropStaticInitializer initializer =
                new KekropStaticInitializerBuilder()
                        .withOwnClass(owner)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .build();
        builder.withStaticInitializer(initializer);

        assertThat(builder.isMutated()).isTrue();
    }

    // Pins MODEL-MUTATION-4
    @Test
    @DisplayName("withInstanceInitializer flips the mutation flag")
    void withInstanceInitializerFlipsMutationFlag() throws KekropStructureException {
        KekropEnumBuilder builder = new KekropEnumBuilder("com.example.Color");
        assertThat(builder.isMutated()).isFalse();

        KekropClass<?> owner = new KekropPlainClassBuilder().withQName("com.example.Color").build();
        KekropInstanceInitializer initializer =
                new KekropInstanceInitializerBuilder().withOwnClass(owner).build();
        builder.withInstanceInitializer(initializer);

        assertThat(builder.isMutated()).isTrue();
    }
}
