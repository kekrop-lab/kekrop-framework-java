package org.kekrop.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.lang.reflect.Modifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Bucket-A contract oracle for {@link DownloadFile}: a consumer-constructed, stream-based (never
 * {@code byte[]}) value carrier.
 *
 * <p>Pins {@code WEB-BODY-7}.
 */
@DisplayName("DownloadFile contract")
class DownloadFileContractTest {

    @Test
    @DisplayName("is final (non-extensible)")
    void isFinal() {
        assertThat(Modifier.isFinal(DownloadFile.class.getModifiers())).isTrue();
    }

    @Test
    @DisplayName("of(...) round-trips fileName/contentType/size/content")
    void ofRoundTrips() throws Exception {
        byte[] bytes = "hello".getBytes();
        try (InputStream stream = new ByteArrayInputStream(bytes)) {
            DownloadFile file =
                    DownloadFile.of("report.pdf", "application/pdf", bytes.length, stream);

            assertThat(file.fileName()).isEqualTo("report.pdf");
            assertThat(file.contentType()).isEqualTo("application/pdf");
            assertThat(file.size()).isEqualTo(5L);
            // file.content() exposes the SAME stream already owned by the outer try block above;
            // wrapping this read too costs nothing (ByteArrayInputStream#close is a documented
            // no-op,
            // idempotent per the Closeable contract) and keeps every InputStream read here
            // consistent.
            try (InputStream content = file.content()) {
                assertThat(content.readAllBytes()).isEqualTo(bytes);
            }
        }
    }

    @Test
    @DisplayName("of(...) rejects a null fileName, contentType or content")
    @SuppressWarnings(
            "DataFlowIssue") // intentional null to a @NotNull parameter, asserting fail-fast
    // rejection
    void ofRejectsNulls() {
        InputStream stream = new ByteArrayInputStream(new byte[0]);

        assertThatThrownBy(() -> DownloadFile.of(null, "application/pdf", 0, stream))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> DownloadFile.of("f", null, 0, stream))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> DownloadFile.of("f", "application/pdf", 0, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("a negative size means genuinely unknown, and is accepted as-is")
    void negativeSizeIsAccepted() {
        DownloadFile file =
                DownloadFile.of(
                        "f", "application/octet-stream", -1, new ByteArrayInputStream(new byte[0]));

        assertThat(file.size()).isNegative();
    }

    @Test
    @DisplayName("has no public constructor, so it is created only through of(...)")
    void hasNoPublicConstructor() {
        assertThat(DownloadFile.class.getConstructors()).isEmpty();
    }
}
