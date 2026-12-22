package org.kekrop.web;

import java.io.InputStream;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A file served back to the client as a download, returned directly from a route handler method
 * ({@code WEB-BODY-7}).
 *
 * <p><b>Why this exists at all, rather than delegating to a static file server.</b> A private file's
 * access check lives in application code — the decision of whether this caller may have this file
 * cannot be delegated to a reverse proxy such as nginx, which has no notion of the application's own
 * authorization rules. Returning a {@code DownloadFile} keeps that decision inside the controller
 * method while still avoiding the "whole file in memory" promise a {@code byte[]} return type would
 * make.
 *
 * <p><b>Stream-based, never {@code byte[]}</b> — for the identical reason {@link UploadedFile} is:
 * see its own class-level documentation.
 *
 * <p><b>Consumer-constructed.</b> Unlike {@link UploadedFile} (which the framework hands to the
 * consumer), a {@code DownloadFile} is built by the consumer's own controller method, from whatever
 * stream their own storage layer produces, and returned like any other body.
 */
public final class DownloadFile {

    private final @NotNull String fileName;
    private final @NotNull String contentType;
    private final long size;
    private final @NotNull InputStream content;

    private DownloadFile(
            @NotNull String fileName,
            @NotNull String contentType,
            long size,
            @NotNull InputStream content) {
        this.fileName = fileName;
        this.contentType = contentType;
        this.size = size;
        this.content = content;
    }

    /**
     * Creates a download file with the given name, content type, size and content stream.
     *
     * @param fileName    the file name sent in the response's {@code Content-Disposition}, never
     *                    {@code null}
     * @param contentType the response's own {@code Content-Type}, never {@code null}
     * @param size        the file size in bytes, or a negative value if genuinely unknown (a
     *                    {@code Content-Length} is then not sent)
     * @param content     a stream over the file's content, never {@code null}
     * @return the new download file
     * @throws NullPointerException if {@code fileName}, {@code contentType} or {@code content} is
     *                              {@code null}
     */
    public static @NotNull DownloadFile of(
            @NotNull String fileName,
            @NotNull String contentType,
            long size,
            @NotNull InputStream content) {
        Objects.requireNonNull(fileName, "fileName must not be null");
        Objects.requireNonNull(contentType, "contentType must not be null");
        Objects.requireNonNull(content, "content must not be null");
        return new DownloadFile(fileName, contentType, size, content);
    }

    /**
     * The file name sent in the response's {@code Content-Disposition}.
     *
     * @return the file name
     */
    public @NotNull String fileName() {
        return fileName;
    }

    /**
     * The response's own {@code Content-Type}.
     *
     * @return the content type
     */
    public @NotNull String contentType() {
        return contentType;
    }

    /**
     * The file size in bytes, or a negative value if genuinely unknown.
     *
     * @return the file size in bytes, or a negative value if unknown
     */
    public long size() {
        return size;
    }

    /**
     * A stream over this file's content. Deliberately not a {@code byte[]} accessor — see the
     * class-level documentation.
     *
     * @return a stream over the file's content
     */
    public @NotNull InputStream content() {
        return content;
    }
}
