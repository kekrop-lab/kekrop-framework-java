package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.multipart.KekropPayloadTooLargeException;

/**
 * Oracle for {@link BodySizeLimitInputStream}: the running total of bytes
 * actually delivered must be checked after every {@code read} call, never only once at the end, and a
 * body at exactly the limit must still be readable in full.
 *
 * <p>Pins {@code WEB-CORE-BODY-3}.
 */
class BodySizeLimitInputStreamTest {

    @Test
    void aBodyAtExactlyTheLimitIsReadInFull() throws IOException {
        byte[] content = "12345".getBytes();
        BodySizeLimitInputStream stream =
                new BodySizeLimitInputStream(new ByteArrayInputStream(content), 5);

        assertThat(stream.readAllBytes()).isEqualTo(content);
    }

    @Test
    void aBodyOneByteOverTheLimitThrowsWhileReading() {
        byte[] content = "123456".getBytes();
        BodySizeLimitInputStream stream =
                new BodySizeLimitInputStream(new ByteArrayInputStream(content), 5);

        assertThatThrownBy(stream::readAllBytes)
                .isInstanceOf(KekropPayloadTooLargeException.class)
                .hasMessageContaining("5");
    }

    @Test
    void singleByteReadEnforcesTheLimitToo() throws IOException {
        byte[] content = "12".getBytes();
        BodySizeLimitInputStream stream =
                new BodySizeLimitInputStream(new ByteArrayInputStream(content), 1);

        assertThat(stream.read()).isEqualTo('1');
        assertThatThrownBy(stream::read).isInstanceOf(KekropPayloadTooLargeException.class);
    }

    @Test
    void anEmptyBodyNeverTrips() throws IOException {
        BodySizeLimitInputStream stream =
                new BodySizeLimitInputStream(new ByteArrayInputStream(new byte[0]), 1);

        assertThat(stream.readAllBytes()).isEmpty();
    }

    @Test
    void theExceptionMessageNamesTheLimitAndTheClassIsAPackagePrivateFilterStream() {
        BodySizeLimitInputStream stream =
                new BodySizeLimitInputStream(new ByteArrayInputStream("123456".getBytes()), 5);

        assertThatThrownBy(stream::readAllBytes)
                .isInstanceOf(KekropPayloadTooLargeException.class)
                .hasMessage(
                        "Request body exceeds the configured maximum request body size of 5 bytes.");
        assertThat(java.io.FilterInputStream.class)
                .isAssignableFrom(BodySizeLimitInputStream.class);
        assertThat(
                        java.lang.reflect.Modifier.isPublic(
                                BodySizeLimitInputStream.class.getModifiers()))
                .isFalse();
    }
}
