package org.kekrop.web.core.multipart;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.web.UploadedFile;

/**
 * The one implementation of {@link UploadedFile} this framework ships ({@code WEB-CORE-MULTIPART-5}) — backed
 * by an in-memory {@code byte[]} the parser has already
 * checked against {@link org.kekrop.web.core.config.KekropWebConfig#maxUploadSizePerFileBytes()} before
 * this instance is ever constructed, so holding the whole array here is exactly the bounded amount of
 * memory the hard limit already accounts for.
 *
 * <p><b>Package-private, deliberately.</b> A consumer only ever sees this class through the {@link
 * UploadedFile} interface {@link MultipartFormData} hands back — never through this concrete type,
 * the identical "the runtime's own concrete shape is not the published contract" discipline the module
 * already applies elsewhere (e.g. {@link org.kekrop.web.core.server.KekropSocketConnection}'s own
 * package-private construction).
 *
 * <p><b>{@link #content()} never throws {@code IOException}</b>, though the interface declares it may:
 * a fresh {@link ByteArrayInputStream} over an already-resident array cannot fail to read. Narrowing a
 * declared checked exception in an override is legal Java and costs a caller nothing (a caller coded
 * against the interface still compiles and runs unchanged).
 */
final class KekropUploadedFile implements UploadedFile {

    private final @NotNull String fileName;
    private final @NotNull String contentType;
    private final byte @NotNull [] content;

    KekropUploadedFile(
            @NotNull String fileName, @NotNull String contentType, byte @NotNull [] content) {
        this.fileName = Objects.requireNonNull(fileName, "fileName must not be null");
        this.contentType = Objects.requireNonNull(contentType, "contentType must not be null");
        this.content = Objects.requireNonNull(content, "content must not be null");
    }

    @Override
    public @NotNull String fileName() {
        return fileName;
    }

    @Override
    public @NotNull String contentType() {
        return contentType;
    }

    @Override
    public long size() {
        return content.length;
    }

    @Override
    public @NotNull InputStream content() {
        return new ByteArrayInputStream(content);
    }
}
