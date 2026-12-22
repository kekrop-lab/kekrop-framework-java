package org.kekrop.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The message builder and every rejection of {@code build()}. The module is marked started with a small body
 * limit, since the limit is read from the started module's settings.
 */
class KekropMailMessageTest {

    private static final int MAX_BODY = 100;

    @BeforeEach
    void startModule() {
        KekropMailState.start(MailTestSettings.of("default", MAX_BODY));
    }

    @AfterEach
    void stopModule() {
        KekropMailState.stop();
    }

    private static KekropMailMessage.Builder valid() {
        return KekropMailMessage.builder().to("user@example.org").subject("Hello").text("Body");
    }

    // Pins: MAIL-MESSAGE-1
    @Test
    void buildsAnImmutableMessageFromEveryField() {
        Instant expiry = Instant.parse("2030-01-01T00:00:00Z");
        KekropMailMessage.Builder builder =
                valid().html("<p>Body</p>").header("X-Token-Id", "abc").expiresAt(expiry);

        KekropMailMessage message = builder.build();
        builder.header("X-Later", "added after build").subject("Changed");

        assertThat(message.recipient()).isEqualTo("user@example.org");
        assertThat(message.subject()).isEqualTo("Hello");
        assertThat(message.text()).isEqualTo("Body");
        assertThat(message.html()).isEqualTo("<p>Body</p>");
        assertThat(message.headers()).containsExactly(Map.entry("X-Token-Id", "abc"));
        assertThat(message.expiresAt()).isEqualTo(expiry);
        assertThatThrownBy(() -> message.headers().put("X", "y"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    // Pins: MAIL-MESSAGE-1, MAIL-MESSAGE-7
    @Test
    void aMessageWithoutExpiresAtNeverExpires() {
        assertThat(valid().build().expiresAt()).isNull();
    }

    // Pins: MAIL-MESSAGE-2
    @Test
    void acceptsTextOnlyHtmlOnlyAndBoth() {
        KekropMailMessage textOnly =
                KekropMailMessage.builder().to("a@example.org").subject("s").text("t").build();
        KekropMailMessage htmlOnly =
                KekropMailMessage.builder()
                        .to("a@example.org")
                        .subject("s")
                        .html("<b>h</b>")
                        .build();
        KekropMailMessage both =
                KekropMailMessage.builder()
                        .to("a@example.org")
                        .subject("s")
                        .text("t")
                        .html("<b>h</b>")
                        .build();

        assertThat(textOnly.text()).isEqualTo("t");
        assertThat(textOnly.html()).isNull();
        assertThat(htmlOnly.text()).isNull();
        assertThat(htmlOnly.html()).isEqualTo("<b>h</b>");
        assertThat(both.text()).isEqualTo("t");
        assertThat(both.html()).isEqualTo("<b>h</b>");
    }

    // Pins: MAIL-MESSAGE-2
    @Test
    void rejectsAMessageWithNeitherTextNorHtmlAndTreatsBlankAsAbsent() {
        assertThatThrownBy(
                        () -> KekropMailMessage.builder().to("a@example.org").subject("s").build())
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() ->
                        KekropMailMessage.builder()
                                .to("a@example.org")
                                .subject("s")
                                .text("   ")
                                .html("")
                                .build())
                .isInstanceOf(IllegalArgumentException.class);
    }

    // Pins: MAIL-MESSAGE-3
    @Test
    void rejectsAMissingOrMalformedOrMultipleRecipientWithoutRepeatingIt() {
        assertThatThrownBy(() -> valid().to(null).build())
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> valid().to("   ").build())
                .isInstanceOf(IllegalArgumentException.class);
        for (String bad :
                new String[] {
                    "not-an-address", "user@", "@example.org", "two@example.org, three@example.org"
                }) {
            assertThatThrownBy(() -> valid().to(bad).build())
                    .as(bad)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("recipient")
                    .hasMessageNotContaining(bad);
        }
    }

    // Pins: MAIL-MESSAGE-3
    @Test
    void acceptsAPlainAndANamedAddress() {
        assertThat(valid().to("user@example.org").build().recipient())
                .isEqualTo("user@example.org");
        assertThat(valid().to("Some One <user@example.org>").build().recipient())
                .isEqualTo("Some One <user@example.org>");
    }

    // Pins: MAIL-MESSAGE-4
    @Test
    void rejectsANullOrEmptySubjectAndOneOverNineHundredNinetyEightCharacters() {
        assertThatThrownBy(() -> valid().subject(null).build())
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> valid().subject("").build())
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> valid().subject("x".repeat(999)).build())
                .isInstanceOf(IllegalArgumentException.class);
    }

    // Pins: MAIL-MESSAGE-4
    @Test
    void aSubjectOfExactlyNineHundredNinetyEightCharactersIsAccepted() {
        assertThat(valid().subject("x".repeat(998)).build().subject()).hasSize(998);
    }

    // Pins: MAIL-MESSAGE-5
    @Test
    void rejectsACrOrLfInTheSubjectAHeaderNameOrAHeaderValue() {
        assertThatThrownBy(() -> valid().subject("a\r\nBcc: x@example.org").build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("subject");
        assertThatThrownBy(() -> valid().subject("a\nb").build())
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> valid().header("X-A\r\nB", "v").build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("header name");
        assertThatThrownBy(() -> valid().header("X-A", "v\r\nBcc: x@example.org").build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("X-A");
        assertThatThrownBy(() -> valid().header("X-A", "v\nw").build())
                .isInstanceOf(IllegalArgumentException.class);
    }

    // Pins: MAIL-MESSAGE-5
    @Test
    void rejectsABlankHeaderNameAndANullHeaderValue() {
        assertThatThrownBy(() -> valid().header(" ", "v").build())
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> valid().header(null, "v").build())
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> valid().header("X-A", null).build())
                .isInstanceOf(IllegalArgumentException.class);
    }

    // Pins: MAIL-MESSAGE-5
    @Test
    void rejectsAHeaderNameWithAColonASpaceOrANonPrintableAsciiCharacterNamingIt() {
        for (String name : new String[] {"X-A: b", "X A", "X-é", "X-	", "X-"}) {
            assertThatThrownBy(() -> valid().header(name, "v").build())
                    .as(name)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("header");
        }
        assertThat(valid().header("X-Custom_1.a~", "v").build().headers())
                .containsKey("X-Custom_1.a~");
    }

    // Pins: MAIL-MESSAGE-1
    @Test
    void aSecondHeaderWithTheSameNameIgnoringCaseReplacesTheFirst() {
        KekropMailMessage message =
                valid().header("X-A", "1").header("X-B", "b").header("x-a", "2").build();

        assertThat(message.headers()).containsExactly(Map.entry("X-B", "b"), Map.entry("x-a", "2"));
    }

    // Pins: MAIL-MESSAGE-6
    @Test
    void rejectsEveryStructuralHeaderInAnyCaseAndNamesIt() {
        for (String name :
                new String[] {
                    "From",
                    "to",
                    "CC",
                    "Bcc",
                    "subject",
                    "Date",
                    "Message-ID",
                    "mime-version",
                    "Content-Type",
                    "content-transfer-encoding"
                }) {
            assertThatThrownBy(() -> valid().header(name, "v").build())
                    .as(name)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining(name);
        }
    }

    // Pins: MAIL-MESSAGE-6
    @Test
    void acceptsAProviderSpecificHeader() {
        assertThat(valid().header("Resend-Idempotency-Key", "k-1").build().headers())
                .containsEntry("Resend-Idempotency-Key", "k-1");
    }

    // Pins: MAIL-MESSAGE-8
    @Test
    void countsTextAndHtmlTogetherInUtf8BytesAndAcceptsExactlyTheLimit() {
        // "é" is two bytes in UTF-8: 25 of them are 50 bytes, with 50 more in the HTML the total is
        // 100.
        KekropMailMessage exact = valid().text("é".repeat(25)).html("h".repeat(50)).build();
        assertThat(exact.text()).hasSize(25);

        assertThatThrownBy(() -> valid().text("é".repeat(25)).html("h".repeat(51)).build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("mail.max-body-size");
        assertThatThrownBy(() -> valid().text("t".repeat(101)).build())
                .isInstanceOf(IllegalArgumentException.class);
    }

    // Pins: MAIL-MESSAGE-8, MAIL-ENQUEUE-3
    @Test
    void buildFailsFastWithAnIllegalStateExceptionWhileTheModuleIsNotStarted() {
        KekropMailState.stop();

        assertThatThrownBy(() -> valid().build()).isInstanceOf(IllegalStateException.class);
    }

    // Pins: MAIL-MESSAGE-9
    @Test
    void theBuilderHasNoSecondRecipientCopyOrAttachmentMethod() {
        assertThat(KekropMailMessage.Builder.class.getMethods())
                .extracting(java.lang.reflect.Method::getName)
                .doesNotContain("cc", "bcc", "attach", "attachment", "addTo");
    }
}
