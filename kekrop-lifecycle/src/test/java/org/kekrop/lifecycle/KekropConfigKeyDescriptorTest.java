package org.kekrop.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/**
 * Oracle for {@link KekropConfigKeyDescriptor}: the value type one config key's
 * type/default/description/secret round-trips through, plus its own fail-fast constructor checks — the
 * same checks {@link KekropConfigDescriptorReader} relies on as a second layer of defense (its own
 * malformed-descriptor tests exercise the reader's own checks; these pin the record's own).
 */
class KekropConfigKeyDescriptorTest {

    @Test
    // Pins LIFECYCLE-DESCRIPTOR-16.
    void roundTripsEveryField() {
        KekropConfigKeyDescriptor descriptor =
                new KekropConfigKeyDescriptor(
                        "web.port", "int", "8080", "The HTTP port to listen on.", false);

        assertThat(descriptor.key()).isEqualTo("web.port");
        assertThat(descriptor.type()).isEqualTo("int");
        assertThat(descriptor.defaultValue()).isEqualTo("8080");
        assertThat(descriptor.description()).isEqualTo("The HTTP port to listen on.");
        assertThat(descriptor.secret()).isFalse();
    }

    @Test
    // Pins LIFECYCLE-DESCRIPTOR-16.
    void aBlankDefaultValueIsALegitimateDefault() {
        KekropConfigKeyDescriptor descriptor =
                new KekropConfigKeyDescriptor(
                        "web.context-path", "String", "", "The servlet context path.", false);

        assertThat(descriptor.defaultValue()).isEmpty();
    }

    @Test
    // Pins LIFECYCLE-DESCRIPTOR-15.
    void rejectsABlankKey() {
        assertThatThrownBy(() -> new KekropConfigKeyDescriptor(" ", "int", "0", "desc", false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("key");
    }

    @Test
    // Pins LIFECYCLE-DESCRIPTOR-15.
    void rejectsAKeyWithNoModulePrefix() {
        assertThatThrownBy(() -> new KekropConfigKeyDescriptor("port", "int", "0", "desc", false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("port")
                .hasMessageContaining("prefix");
    }

    @Test
    // Pins LIFECYCLE-DESCRIPTOR-15.
    void rejectsAKeyThatIsOnlyADot() {
        assertThatThrownBy(() -> new KekropConfigKeyDescriptor(".", "int", "0", "desc", false))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    // Pins LIFECYCLE-DESCRIPTOR-15.
    void rejectsABlankType() {
        assertThatThrownBy(() -> new KekropConfigKeyDescriptor("web.port", " ", "0", "desc", false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("type");
    }

    @Test
    // Pins LIFECYCLE-DESCRIPTOR-15.
    void rejectsABlankDescription() {
        assertThatThrownBy(() -> new KekropConfigKeyDescriptor("web.port", "int", "0", " ", false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("description");
    }

    @Test
    void rejectsAKeyWithNothingBeforeItsFirstDot() {
        // Pins LIFECYCLE-DESCRIPTOR-15.
        assertThatThrownBy(() -> new KekropConfigKeyDescriptor(".port", "int", "0", "desc", false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("prefix");
    }

    @Test
    void rejectsAKeyEndingInItsFirstDotLikeOneWithNoPrefix() {
        // Pins LIFECYCLE-DESCRIPTOR-17.
        assertThatThrownBy(() -> new KekropConfigKeyDescriptor("web.", "int", "0", "desc", false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("prefix");
    }

    @Test
    @SuppressWarnings(
            "DataFlowIssue") // intentional nulls to @NotNull components, asserting fail-fast
    // rejection
    void rejectsANullComponent() {
        // Pins LIFECYCLE-DESCRIPTOR-17.
        assertThatThrownBy(() -> new KekropConfigKeyDescriptor(null, "int", "0", "desc", false))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(
                        () -> new KekropConfigKeyDescriptor("web.port", null, "0", "desc", false))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(
                        () -> new KekropConfigKeyDescriptor("web.port", "int", null, "desc", false))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new KekropConfigKeyDescriptor("web.port", "int", "0", null, false))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void theTypeIsInformationalAndAnyNonBlankWordIsAccepted() {
        // Pins LIFECYCLE-DESCRIPTOR-17: the type is never validated against a fixed vocabulary.
        KekropConfigKeyDescriptor descriptor =
                new KekropConfigKeyDescriptor("web.port", "quantum", "0", "desc", false);

        assertThat(descriptor.type()).isEqualTo("quantum");
    }
}
