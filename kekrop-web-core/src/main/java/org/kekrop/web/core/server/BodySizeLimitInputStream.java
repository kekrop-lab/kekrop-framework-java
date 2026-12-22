package org.kekrop.web.core.server;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import org.jetbrains.annotations.NotNull;
import org.kekrop.web.core.multipart.KekropPayloadTooLargeException;

/**
 * Enforces the non-multipart request-body size cap WHILE the body is being
 * read, never after buffering it — the identical "fail while streaming" discipline
 * {@code MultipartParser} already applies to a multipart upload, extended here to every OTHER request
 * body. The running total of bytes actually delivered is checked after every {@link #read()}/
 * {@link #read(byte[], int, int)} call, and {@link KekropPayloadTooLargeException} is thrown the
 * instant it crosses {@code limitBytes}, so a client sending a body with no declared (or an
 * under-declared) {@code Content-Length} — a chunked request — can never force more than
 * {@code limitBytes} bytes into whatever reads this stream. A request whose {@code Content-Length}
 * already declares more than the limit is refused earlier still, before this stream is even
 * constructed — see {@code RequestDispatchHandler.boundedBody}.
 *
 * <p>Package-private: {@link RequestDispatchHandler} is this class's only caller, exactly the same
 * "implementation detail of the Jetty adapter" scoping this package's other non-public server-side
 * helpers already have.
 */
final class BodySizeLimitInputStream extends FilterInputStream {

    private final long limitBytes;
    private long readSoFar;

    BodySizeLimitInputStream(@NotNull InputStream delegate, long limitBytes) {
        super(delegate);
        this.limitBytes = limitBytes;
    }

    /**
     * Reads one byte and counts it against the limit.
     *
     * @throws KekropPayloadTooLargeException if the running total crosses the limit
     */
    @Override
    public int read() throws IOException {
        int b = super.read();
        if (b >= 0) {
            countAndCheck(1);
        }
        return b;
    }

    /**
     * Reads up to {@code len} bytes and counts those read against the limit.
     *
     * @throws KekropPayloadTooLargeException if the running total crosses the limit
     */
    @Override
    public int read(byte @NotNull [] b, int off, int len) throws IOException {
        int n = super.read(b, off, len);
        if (n > 0) {
            countAndCheck(n);
        }
        return n;
    }

    private void countAndCheck(int justRead) {
        readSoFar += justRead;
        if (readSoFar > limitBytes) {
            throw new KekropPayloadTooLargeException(
                    "Request body exceeds the configured maximum request body size of "
                            + limitBytes
                            + " bytes.");
        }
    }
}
