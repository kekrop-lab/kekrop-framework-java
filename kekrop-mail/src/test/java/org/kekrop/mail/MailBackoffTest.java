package org.kekrop.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class MailBackoffTest {

    // Pins: MAIL-BACKOFF-1
    @Test
    void theDefaultsGiveTheDocumentedSequenceAndThenTheCapForEver() {
        long[] expected = {60, 120, 240, 480, 960, 1920, 3600, 3600, 3600};

        for (int k = 1; k <= expected.length; k++) {
            assertThat(MailBackoff.delaySeconds(k, 60, 3600))
                    .as("delay(%d)", k)
                    .isEqualTo(expected[k - 1]);
        }
    }

    // Pins: MAIL-BACKOFF-1
    @Test
    void aHugeFailureCountDoesNotOverflowAndStaysAtTheCap() {
        assertThat(MailBackoff.delaySeconds(Integer.MAX_VALUE, 60, 3600)).isEqualTo(3600);
        assertThat(
                        MailBackoff.delaySeconds(
                                Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE))
                .isEqualTo(Integer.MAX_VALUE);
    }

    // Pins: MAIL-BACKOFF-1
    @Test
    void anInitialDelayAboveTheMaximumYieldsTheMaximumFromTheFirstFailure() {
        assertThat(MailBackoff.delaySeconds(1, 5000, 3600)).isEqualTo(3600);
    }

    // Pins: MAIL-BACKOFF-1
    @Test
    void aFailureCountBelowOneIsRefusedNamingTheRule() {
        assertThatThrownBy(() -> MailBackoff.delaySeconds(0, 60, 3600))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("MAIL-BACKOFF-1");
    }
}
