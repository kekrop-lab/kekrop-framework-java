package org.kekrop.it.web;

import org.jetbrains.annotations.NotNull;

/**
 * The response body of {@code POST /files/upload}: summarizes what the multipart upload
 * actually carried, proving both the plain-{@link String} field and the uploaded-file field were bound.
 */
public record UploadSummary(@NotNull String title, @NotNull String fileName, long size) {
}
