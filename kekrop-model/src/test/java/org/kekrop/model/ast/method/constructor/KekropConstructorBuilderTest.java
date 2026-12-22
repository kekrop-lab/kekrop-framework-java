package org.kekrop.model.ast.method.constructor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.field.list.KekropFieldList;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

@DisplayName("KekropConstructorBuilder Tests")
class KekropConstructorBuilderTest {

    private static KekropClass<?> owner() {
        return new KekropPlainClassBuilder().withQName("com.example.Owner").build();
    }

    private static KekropMethodParameter parameter() throws KekropStructureException {
        return parameter("value");
    }

    private static KekropMethodParameter parameter(String name) throws KekropStructureException {
        KekropSimpleType type =
                new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
        return new KekropMethodParameterBuilder(name, type).build();
    }

    @Test
    @DisplayName("Should build a constructor with a parameter")
    void shouldBuildWithParameter() throws KekropStructureException {
        KekropConstructor constructor =
                new KekropConstructorBuilder()
                        .withOwnClass(owner())
                        .withParameter(parameter())
                        .build();

        assertThat(constructor.getParameterList().size()).isEqualTo(1);
    }

    @Test
    @DisplayName("Should throw when the owning class is missing")
    void shouldRejectMissingOwnClass() {
        assertThatThrownBy(() -> new KekropConstructorBuilder().build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("ownClass is not set");
    }

    @Test
    @DisplayName("Should reject a STATIC constructor")
    void shouldRejectStatic() {
        assertThatThrownBy(() ->
                        new KekropConstructorBuilder()
                                .withOwnClass(owner())
                                .withModifier(KekropModifier.STATIC)
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("Constructor cannot be STATIC");
    }

    @Test
    @DisplayName("Should reject an ABSTRACT constructor")
    void shouldRejectAbstract() {
        assertThatThrownBy(() ->
                        new KekropConstructorBuilder()
                                .withOwnClass(owner())
                                .withModifier(KekropModifier.ABSTRACT)
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("Constructor cannot be ABSTRACT");
    }

    @Test
    @DisplayName("Should reject a FINAL constructor")
    void shouldRejectFinal() {
        assertThatThrownBy(() ->
                        new KekropConstructorBuilder()
                                .withOwnClass(owner())
                                .withModifier(KekropModifier.FINAL)
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("Constructor cannot be FINAL");
    }

    @Test
    @DisplayName("Should seal the parameter list against a downcast-and-mutate")
    void shouldSealParameters() throws KekropStructureException {
        KekropConstructor constructor =
                new KekropConstructorBuilder()
                        .withOwnClass(owner())
                        .withParameter(parameter())
                        .build();

        KekropFieldList<KekropMethodParameter> parameters =
                (KekropFieldList<KekropMethodParameter>) constructor.getParameterList();

        assertThat(parameters.isReadOnly()).isTrue();
        // Use a distinct name so the list's duplicate-name guard does not mask the seal check.
        assertThatThrownBy(() -> parameters.add(parameter("other")))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("immutable");
    }
}
