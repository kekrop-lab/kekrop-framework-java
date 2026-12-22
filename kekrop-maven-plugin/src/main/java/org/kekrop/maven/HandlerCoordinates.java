package org.kekrop.maven;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Immutable Maven coordinates ({@code groupId:artifactId:version}) of a build-time handler artifact,
 * parsed from a feature's handler descriptor ({@code META-INF/kekrop/handler.properties}, key
 * {@code handler}).
 * <p>
 * <b>Why a typed value object.</b> It owns the GAV-parsing contract in one small immutable type, so the
 * scanner and the resolver never handle a raw coordinate string. Being a value object with structural {@code equals}/{@code hashCode} (a record)
 * is what lets the scanner de-duplicate two dependencies that reference the same handler. The Mojo
 * resolves these coordinates into the plugin's build-time realm.
 *
 * @param groupId    the handler artifact's Maven groupId, never {@code null} or blank
 * @param artifactId the handler artifact's Maven artifactId, never {@code null} or blank
 * @param version    the handler artifact's version, never {@code null} or blank
 */
public record HandlerCoordinates(
        @NotNull String groupId, @NotNull String artifactId, @NotNull String version) {

    /** The number of {@code :}-separated segments a valid GAV string carries. */
    private static final int GAV_SEGMENTS = 3;

    /**
     * Enforces the components' documented "never {@code null} or blank" contract on the <b>type</b>.
     * <p>
     * The canonical constructor of a public record is itself public, so it is reachable without going
     * through {@link #parse(String)} — where the non-blank rule is enforced for descriptor values. This
     * guard is therefore a second, independent line: {@code parse(...)} rejects a blank segment earlier
     * and as a {@link HandlerDescriptorException} (a broken descriptor — a data condition), while a blank
     * argument handed straight to this constructor is a programming error and fails as an
     * {@link IllegalArgumentException}.
     *
     * @throws NullPointerException     if any component is {@code null}
     * @throws IllegalArgumentException if any component is blank
     */
    public HandlerCoordinates {
        requireNonBlank(groupId, "groupId");
        requireNonBlank(artifactId, "artifactId");
        requireNonBlank(version, "version");
    }

    /**
     * Rejects a {@code null} component with {@link NullPointerException} and a blank one with
     * {@link IllegalArgumentException} — null and blank are distinct conditions and keep distinct
     * exception types.
     *
     * @param value the component value to validate, may be {@code null}
     * @param name  the component's name, used to name the offending component in the failure message
     */
    private static void requireNonBlank(@Nullable String value, @NotNull String name) {
        Objects.requireNonNull(value, name);
        // isBlank() also catches whitespace-only values, which an isEmpty() check would let
        // through.
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }

    /**
     * Parses a {@code groupId:artifactId:version} descriptor value into typed coordinates.
     * <p>
     * <b>Fail-fast contract.</b> The value MUST be exactly three non-blank, {@code :}-separated
     * segments. Anything else — too few/too many segments or a blank segment — is a broken feature
     * contract and throws {@link HandlerDescriptorException} rather than producing a half-formed GAV.
     * The split keeps trailing empty segments (limit {@code -1}) so a value like {@code a:b:} or
     * {@code a::c} is correctly rejected instead of being silently trimmed. A whitespace-only segment
     * (e.g. {@code org.kekrop: :1.0}) is likewise rejected via {@link String#isBlank()}, upholding the
     * record's "never blank" field contract; each accepted segment is {@link String#strip() stripped}
     * so no leading/trailing whitespace survives into the constructed coordinates.
     *
     * @param gav the raw descriptor value, never {@code null}
     * @return the parsed coordinates, never {@code null}
     * @throws HandlerDescriptorException if {@code gav} is not exactly three non-blank segments
     * @throws NullPointerException        if {@code gav} is {@code null}
     */
    @NotNull
    public static HandlerCoordinates parse(@NotNull String gav) {
        Objects.requireNonNull(gav, "gav");
        // limit -1 preserves trailing empty fields so "org.kekrop::1.0" and "org.kekrop:x:" are
        // caught.
        String[] segments = gav.split(":", -1);
        if (segments.length != GAV_SEGMENTS) {
            throw new HandlerDescriptorException(
                    "Malformed handler GAV '"
                            + gav
                            + "': expected exactly three "
                            + "colon-separated segments (groupId:artifactId:version), but found "
                            + segments.length);
        }
        for (String segment : segments) {
            // isBlank() also catches whitespace-only segments (e.g. "org.kekrop: :1.0"), which an
            // isEmpty() check would let through and turn into a blank artifactId.
            if (segment.isBlank()) {
                throw new HandlerDescriptorException(
                        "Malformed handler GAV '"
                                + gav
                                + "': contains a blank segment; each of "
                                + "groupId, artifactId and version must be non-blank");
            }
        }
        // Strip so no leading/trailing whitespace survives into the record's fields.
        return new HandlerCoordinates(
                segments[0].strip(), segments[1].strip(), segments[2].strip());
    }
}
