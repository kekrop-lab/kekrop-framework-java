package org.kekrop.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Bucket-A contract oracle for {@link SameSite}.
 *
 * <p>Pins {@code WEB-RESPONSE-8}.
 */
@DisplayName("SameSite contract")
class SameSiteContractTest {

    @Test
    @DisplayName("has exactly the three values STRICT, LAX and NONE")
    void hasExactlyThreeValues() {
        assertThat(SameSite.values()).containsExactly(SameSite.STRICT, SameSite.LAX, SameSite.NONE);
        assertThat(SameSite.valueOf("STRICT")).isSameAs(SameSite.STRICT);
        assertThat(SameSite.valueOf("LAX")).isSameAs(SameSite.LAX);
        assertThat(SameSite.valueOf("NONE")).isSameAs(SameSite.NONE);
    }
}
