package org.kekrop.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MailHeadersTest {

    // Pins: MAIL-OUTBOX-8
    @Test
    void theColumnIsOneBase64LinePerHeaderJoinedByLineFeedAndNullWithoutHeaders() {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("X-A", "1");
        headers.put("X-B", "é");

        // "X-A" -> WC1B, "1" -> MQ==, "X-B" -> WC1C, "é" -> w6k= (UTF-8 bytes, standard Base64).
        assertThat(MailHeaders.encode(headers)).isEqualTo("WC1B MQ==\nWC1C w6k=");
        assertThat(MailHeaders.encode(Map.of())).isNull();
        assertThat(MailHeaders.decode("WC1B MQ==\nWC1C w6k=").keySet())
                .containsExactly("X-A", "X-B");
    }

    @Test
    void noHeadersEncodeToNullAndDecodeBackToAnEmptyMap() {
        assertThat(MailHeaders.encode(Map.of())).isNull();
        assertThat(MailHeaders.decode(null)).isEmpty();
        assertThat(MailHeaders.decode("")).isEmpty();
    }

    @Test
    void roundTripsNamesAndValuesWithAnyCharacterInOrder() {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("X-First", "value with spaces and : colons");
        headers.put("X-Unicode", "значение é €");
        headers.put("X-Empty", "");

        String column = MailHeaders.encode(headers);

        assertThat(column).isNotNull().doesNotContain("value with spaces");
        assertThat(MailHeaders.decode(column)).containsExactlyEntriesOf(headers);
    }

    @Test
    void aLineWithoutASeparatorIsRefused() {
        assertThatThrownBy(() -> MailHeaders.decode("bm9zZXBhcmF0b3I="))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
