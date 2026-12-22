package org.kekrop.web.core.json;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.web.Variant;
import org.kekrop.web.Variants;

/**
 * A variant record that declares a member named like the discriminator is refused on write instead of emitting
 * the key twice.
 *
 * <p>Pins {@code WEB-CORE-JSON-17}.
 */
@DisplayName("KekropJson @Variants write guard")
class KekropJsonVariantsWriteGuardTest {

    @Variants(by = "type")
    public sealed interface Shape permits Clashing {}

    @Variant("clashing")
    public record Clashing(String type, int value) implements Shape {}

    @Test
    @DisplayName(
            "writing a variant record with a member named like the discriminator fails naming both")
    void memberNamedLikeDiscriminatorIsRefused() {
        Shape value = new Clashing("x", 1);

        assertThatThrownBy(() -> KekropJson.writeValueAsString(value))
                .isInstanceOf(KekropJsonWriteException.class)
                .hasMessageContaining(Clashing.class.getName())
                .hasMessageContaining("'type'");
    }
}
