package org.kekrop.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Contract oracle for {@link PatchField}: the three states and their factories, the state accessors, the value
 * accessor, and value semantics.
 *
 * <p>Pins {@code WEB-PATCHFIELD-1}, {@code WEB-PATCHFIELD-2} and {@code WEB-PATCHFIELD-3}.
 */
@DisplayName("PatchField contract")
class PatchFieldContractTest {

    @Test
    @DisplayName("is a public final class with no public constructor")
    void isPublicFinalWithoutPublicConstructor() {
        int modifiers = PatchField.class.getModifiers();

        assertThat(Modifier.isPublic(modifiers)).isTrue();
        assertThat(Modifier.isFinal(modifiers)).isTrue();
        assertThat(PatchField.class.getConstructors()).isEmpty();
    }

    @Test
    @DisplayName("absent() reports absent and only absent")
    void absentReportsOnlyAbsent() {
        PatchField<String> field = PatchField.absent();

        assertThat(field.isAbsent()).isTrue();
        assertThat(field.isCleared()).isFalse();
        assertThat(field.hasValue()).isFalse();
    }

    @Test
    @DisplayName("cleared() reports cleared and only cleared")
    void clearedReportsOnlyCleared() {
        PatchField<String> field = PatchField.cleared();

        assertThat(field.isAbsent()).isFalse();
        assertThat(field.isCleared()).isTrue();
        assertThat(field.hasValue()).isFalse();
    }

    @Test
    @DisplayName("of(value) reports a value and only a value")
    void ofReportsOnlyValue() {
        PatchField<String> field = PatchField.of("x");

        assertThat(field.isAbsent()).isFalse();
        assertThat(field.isCleared()).isFalse();
        assertThat(field.hasValue()).isTrue();
    }

    @Test
    @DisplayName("value() returns the value given to of(value)")
    void valueReturnsTheGivenValue() {
        assertThat(PatchField.of("x").value()).isEqualTo("x");
    }

    @Test
    @DisplayName("value() on absent() is an IllegalStateException")
    void valueOnAbsentIsRefused() {
        PatchField<String> field = PatchField.absent();

        assertThatThrownBy(field::value).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("value() on cleared() is an IllegalStateException")
    void valueOnClearedIsRefused() {
        PatchField<String> field = PatchField.cleared();

        assertThatThrownBy(field::value).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("of(null) is refused")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    void ofNullIsRefused() {
        assertThatThrownBy(() -> PatchField.of(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("two of() fields with equal values are equal and share a hash code")
    void ofFieldsWithEqualValuesAreEqual() {
        record Tag(int id) {}
        Tag firstValue = new Tag(7);
        Tag secondValue = new Tag(7);
        PatchField<Tag> first = PatchField.of(firstValue);
        PatchField<Tag> second = PatchField.of(secondValue);

        assertThat(firstValue).isNotSameAs(secondValue);
        assertThat(first).isEqualTo(second);
        assertThat(first.hashCode()).isEqualTo(second.hashCode());
    }

    @Test
    @DisplayName("two of() fields with different values are not equal")
    void ofFieldsWithDifferentValuesAreNotEqual() {
        assertThat(PatchField.of("x")).isNotEqualTo(PatchField.of("y"));
    }

    @Test
    @DisplayName("of() equality follows the value's own equals, for a collection value too")
    void ofEqualityFollowsValueEquals() {
        PatchField<List<Integer>> first = PatchField.of(new ArrayList<>(List.of(1, 2)));
        PatchField<List<Integer>> second = PatchField.of(List.of(1, 2));

        assertThat(first).isEqualTo(second);
        assertThat(first.hashCode()).isEqualTo(second.hashCode());
    }

    @Test
    @DisplayName("absent() and cleared() are each equal to every other of their own state")
    void absentAndClearedAreEqualToTheirOwnState() {
        assertThat(PatchField.absent()).isEqualTo(PatchField.absent());
        assertThat(PatchField.absent().hashCode()).isEqualTo(PatchField.absent().hashCode());
        assertThat(PatchField.cleared()).isEqualTo(PatchField.cleared());
        assertThat(PatchField.cleared().hashCode()).isEqualTo(PatchField.cleared().hashCode());
    }

    @Test
    @DisplayName("no two different states are equal, and none equals null or a foreign object")
    void differentStatesAreNeverEqual() {
        PatchField<String> absent = PatchField.absent();
        PatchField<String> cleared = PatchField.cleared();
        PatchField<String> value = PatchField.of("x");

        assertThat(absent).isNotEqualTo(cleared);
        assertThat(cleared).isNotEqualTo(absent);
        assertThat(absent).isNotEqualTo(value);
        assertThat(value).isNotEqualTo(absent);
        assertThat(cleared).isNotEqualTo(value);
        assertThat(value).isNotEqualTo(cleared);
        assertThat(value).isNotEqualTo("x");
        assertThat(value).isNotEqualTo(null);
    }

    @Test
    @DisplayName("toString names the state, and for a value the value")
    void toStringNamesTheState() {
        assertThat(PatchField.absent().toString()).containsIgnoringCase("absent");
        assertThat(PatchField.cleared().toString()).containsIgnoringCase("cleared");
        assertThat(PatchField.of("some-value").toString()).contains("some-value");
        assertThat(PatchField.absent().toString()).isNotEqualTo(PatchField.cleared().toString());
    }

    @Test
    @DisplayName("every instance field is final, so a field never changes after creation")
    void instanceFieldsAreFinal() {
        for (var field : PatchField.class.getDeclaredFields()) {
            if (!Modifier.isStatic(field.getModifiers())) {
                assertThat(Modifier.isFinal(field.getModifiers()))
                        .as("field %s", field.getName())
                        .isTrue();
            }
        }
    }
}
