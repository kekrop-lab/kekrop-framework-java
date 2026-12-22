package org.kekrop.model.ast.field.recordcomponent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.class_.record.KekropRecord;
import org.kekrop.model.ast.class_.record.KekropRecordBuilder;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.modifier.list.KekropModifierList;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;

@DisplayName("KekropRecordComponentBuilder Tests")
class KekropRecordComponentBuilderTest {

    private static KekropType intType() {
        return new KekropComplexTypeBuilder().withQName("java.lang.Integer").build();
    }

    @Test
    @DisplayName("Should build a record component with the given name and type")
    void shouldBuildComponent() throws KekropStructureException {
        KekropRecordComponent component = new KekropRecordComponentBuilder("x", intType()).build();

        assertThat(component.getName()).isEqualTo("x");
        assertThat(component.getType().getName()).isEqualTo("java.lang.Integer");
    }

    @Test
    @DisplayName("Should apply the implicit private final modifier set")
    void shouldApplyImplicitModifiers() throws KekropStructureException {
        KekropRecordComponent component = new KekropRecordComponentBuilder("x", intType()).build();

        assertThat(component.getModifierList().getAccessLevel()).isEqualTo(AccessLevel.PRIVATE);
        assertThat(component.getModifierList().contains(KekropModifier.FINAL)).isTrue();
    }

    @Test
    @DisplayName("Should construct a record end-to-end with a record component")
    void shouldBuildRecordWithComponent() throws KekropStructureException {
        KekropRecordComponent component =
                new KekropRecordComponentBuilder("value", intType()).build();
        KekropRecord record =
                new KekropRecordBuilder("com.example.Box").withRecordComponent(component).build();

        assertThat(record.getRecordComponents().size()).isEqualTo(1);
        assertThat(record.getRecordComponents().get(0).getName()).isEqualTo("value");
    }

    @Test
    @DisplayName("Should reject modifier mutation: record components have a fixed modifier set")
    void shouldRejectModifierMutation() {
        assertThatThrownBy(() ->
                        new KekropRecordComponentBuilder("x", intType())
                                .withModifier(KekropModifier.STATIC))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("Should seal the shared default modifier list against a downcast-and-mutate")
    void shouldSealDefaultModifierList() throws KekropStructureException {
        KekropRecordComponent component = new KekropRecordComponentBuilder("x", intType()).build();

        // The getter is typed as a ReadOnly view but the runtime object is the mutable subclass;
        // the shared static must be sealed so a downcast cannot corrupt every record component.
        KekropModifierList modifiers = (KekropModifierList) component.getModifierList();

        assertThat(modifiers.isReadOnly()).isTrue();
        assertThatThrownBy(() -> modifiers.add(KekropModifier.STATIC))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("immutable");
    }
}
