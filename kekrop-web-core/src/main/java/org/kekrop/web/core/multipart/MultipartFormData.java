package org.kekrop.web.core.multipart;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.web.UploadedFile;

/**
 * The parsed result of {@link MultipartParser#parse(String, java.io.InputStream,
 * org.kekrop.web.core.config.KekropWebConfig)} ({@code WEB-CORE-MULTIPART-4}): every
 * ordinary form field and every uploaded file part, keyed by the part's own {@code name}, in the order
 * they arrived.
 *
 * <p><b>Two lookup shapes per kind, matching this module's own established convention</b> ({@link
 * org.kekrop.web.core.server.KekropWebRequest#queryParam(String)}/{@code queryParams(String)}, {@link
 * org.kekrop.web.core.server.KekropWebRequest#header(String)}/{@code headers(String)}): a singular
 * accessor for the common one-value case, a plural one for the repeated case (several parts sharing one
 * {@code name}, e.g. several files bound to a {@code List<UploadedFile>}).
 *
 * <p><b>A generated dispatcher's own binding layer, not this class, decides how a {@code name} maps
 * onto a {@code @Body}-annotated DTO's fields</b> ({@code kekrop-web-handler}'s {@code
 * DispatcherGenerator}) — this class only exposes what the wire actually carried, the same
 * "pure parsing, binding is a separate concern" split {@link org.kekrop.web.core.route.RouteTable}'s own
 * Javadoc draws for routing.
 */
public final class MultipartFormData {

    private final @NotNull Map<String, List<String>> fields;
    private final @NotNull Map<String, List<UploadedFile>> files;

    MultipartFormData(
            @NotNull Map<String, List<String>> fields,
            @NotNull Map<String, List<UploadedFile>> files) {
        this.fields = Objects.requireNonNull(fields, "fields must not be null");
        this.files = Objects.requireNonNull(files, "files must not be null");
    }

    /**
     * The first value of the (possibly repeated) ordinary form field {@code name}, or {@code null} if no
     * part carried that name as an ordinary field.
     *
     * @param name the field name, never {@code null}
     * @return the first value, or {@code null} if absent
     * @throws NullPointerException if {@code name} is {@code null}
     */
    public @Nullable String field(@NotNull String name) {
        List<String> values = fields.get(Objects.requireNonNull(name, "name must not be null"));
        return (values == null || values.isEmpty()) ? null : values.getFirst();
    }

    /**
     * Every value of the (possibly repeated) ordinary form field {@code name}, in the order the parts
     * arrived.
     *
     * @param name the field name, never {@code null}
     * @return an immutable, possibly empty list, never {@code null}
     * @throws NullPointerException if {@code name} is {@code null}
     */
    public @NotNull List<String> fields(@NotNull String name) {
        return fields.getOrDefault(
                Objects.requireNonNull(name, "name must not be null"), List.of());
    }

    /**
     * The first uploaded file carried under the (possibly repeated) part name {@code name}, or
     * {@code null} if no part carried that name as a file.
     *
     * @param name the part name, never {@code null}
     * @return the first uploaded file, or {@code null} if absent
     * @throws NullPointerException if {@code name} is {@code null}
     */
    public @Nullable UploadedFile file(@NotNull String name) {
        List<UploadedFile> values =
                files.get(Objects.requireNonNull(name, "name must not be null"));
        return (values == null || values.isEmpty()) ? null : values.getFirst();
    }

    /**
     * Every uploaded file carried under the (possibly repeated) part name {@code name}, in the order the
     * parts arrived.
     *
     * @param name the part name, never {@code null}
     * @return an immutable, possibly empty list, never {@code null}
     * @throws NullPointerException if {@code name} is {@code null}
     */
    public @NotNull List<UploadedFile> files(@NotNull String name) {
        return files.getOrDefault(Objects.requireNonNull(name, "name must not be null"), List.of());
    }
}
