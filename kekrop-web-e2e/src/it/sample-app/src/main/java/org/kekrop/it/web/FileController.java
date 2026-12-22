package org.kekrop.it.web;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Body;
import org.kekrop.web.DownloadFile;
import org.kekrop.web.DownloadType;
import org.kekrop.web.Get;
import org.kekrop.web.Post;
import org.kekrop.web.Route;

/**
 * Multipart upload and file download: proves a {@code multipart/form-data} {@code @Body}
 * (a plain-{@link String} field plus an {@code UploadedFile} field — the shape that makes {@code
 * kekrop-web-handler} treat the whole body as multipart), the automatic {@code 415} for a mismatched
 * content type, and a {@link DownloadFile} response (content type, {@code Content-Disposition}, and the
 * automatic {@code HEAD} reporting the true length with no body).
 */
@Route("/files")
public final class FileController {

    private static final @NotNull String DOWNLOAD_CONTENT = "the downloaded file's own content";
    private static final @NotNull String PHOTO_CONTENT = "not really a photo";

    private FileController() {
    }

    /**
     * {@code POST /files/upload}: binds a {@code multipart/form-data} body — a plain field and an
     * uploaded file — into {@link UploadRequest}.
     */
    @Post("/upload")
    public static @NotNull UploadSummary upload(@NotNull @Body UploadRequest request) {
        try {
            byte[] content = request.file.content().readAllBytes();
            return new UploadSummary(request.title, request.file.fileName(), content.length);
        } catch (IOException e) {
            throw new UncheckedIOException("failed to read the uploaded file's content.", e);
        }
    }

    /**
     * {@code GET /files/download}: a {@link DownloadFile} response, streamed back with its own content
     * type and {@code Content-Disposition}.
     */
    @Get("/download")
    public static @NotNull DownloadFile download() {
        byte[] bytes = DOWNLOAD_CONTENT.getBytes(StandardCharsets.UTF_8);
        return DownloadFile.of("greeting.txt", "text/plain; charset=UTF-8", bytes.length,
                new ByteArrayInputStream(bytes));
    }

    /**
     * {@code GET /files/photo}: a {@link DownloadFile} response whose media types the OpenAPI document names
     * through {@link DownloadType}; what is sent on the wire still comes from the returned value.
     */
    @Get("/photo")
    @DownloadType({"image/jpeg", "image/png"})
    public static @NotNull DownloadFile photo() {
        byte[] bytes = PHOTO_CONTENT.getBytes(StandardCharsets.UTF_8);
        return DownloadFile.of("photo.png", "image/png", bytes.length, new ByteArrayInputStream(bytes));
    }
}
