package org.kekrop.web;

import java.io.IOException;
import java.io.InputStream;
import org.jetbrains.annotations.NotNull;

/**
 * One file uploaded as part of a {@code multipart/form-data} request body ({@code WEB-BODY-4}) —
 * bound to a {@link Body @Body}-annotated parameter
 * whose type declares a field of this type, which is precisely what makes {@code kekrop-web-handler}
 * treat the whole body as multipart rather than JSON.
 *
 * <p><b>Stream-based, never {@code byte[]}.</b> A {@code byte[]} accessor would publicly promise "the
 * whole file already sits in memory", which this contract deliberately never promises — the
 * implementation ({@code kekrop-web-core}) is free to back {@link #content()} directly onto the
 * request's own incoming bytes. Storage is in memory behind a hard size limit, per file and per
 * request, but that is a runtime concern, not a fact this contract type commits to.
 *
 * <p><b>Contract only.</b> This module carries no implementation: {@code kekrop-web-core} constructs
 * the instance handed to a controller for an actual request.
 */
public interface UploadedFile {

    /**
     * The uploaded file's own name, exactly as the client's {@code Content-Disposition} part named it.
     *
     * @return the uploaded file's own name
     */
    @NotNull
    String fileName();

    /**
     * The uploaded file part's declared MIME content type.
     *
     * @return the declared content type
     */
    @NotNull
    String contentType();

    /**
     * The uploaded file's size in bytes.
     *
     * @return the file size in bytes
     */
    long size();

    /**
     * Opens this file's content as a stream. Deliberately not a {@code byte[]} accessor — see the
     * class-level documentation.
     *
     * @return a stream over the uploaded file's content
     * @throws IOException if the content cannot be read
     */
    // The declared IOException is a forward-looking public-contract choice, not dead weight: this
    // module's own single implementation (kekrop-web-core's KekropUploadedFile) narrows it away
    // because reading an already-resident byte array cannot fail, but the interface is published
    // API
    // a different implementor could back with a genuinely fallible stream (disk/network).
    @SuppressWarnings("RedundantThrows")
    @NotNull
    InputStream content() throws IOException;
}
