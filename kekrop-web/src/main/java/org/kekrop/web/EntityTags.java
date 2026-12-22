package org.kekrop.web;

import java.util.Objects;
import java.util.function.BiPredicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Entity-tag helpers for conditional GET ({@code WEB-RESPONSE-18}).
 *
 * <p>{@link #matches(String, String)} serves the {@code If-None-Match} header: it compares the field
 * value with the route's current entity tag by the weak comparison of RFC 9110 section 8.8.3.2, so a
 * {@code W/} prefix never decides the outcome. The {@code If-Match} header calls for the strong
 * comparison of RFC 9110 section 13.1.1, which is a separate helper ({@code WEB-RESPONSE-20}); the two
 * comparisons are not interchangeable.
 *
 * <p>Not instantiable; every member is static and stateless, so the helpers are safe to call from any
 * thread.
 */
public final class EntityTags {

    private EntityTags() {}

    /**
     * Tells whether the {@code If-None-Match} field value matches the current tag by weak comparison:
     * the value is a comma-separated list of entity-tags with optional whitespace around members, the
     * {@code W/} prefix is ignored on both sides and {@code *} matches any current tag. A malformed
     * member never matches and never throws; a valid member beside it still can match.
     *
     * @param ifNoneMatch the field value, or {@code null} when the header is absent
     * @param currentTag  the route's current entity tag in wire form, strong or weak
     * @return {@code true} if the field value matches {@code currentTag}; {@code false} for a
     *         {@code null} or blank value
     * @throws NullPointerException     if {@code currentTag} is {@code null}, even when {@code ifNoneMatch}
     *                                  is {@code null} too
     * @throws IllegalArgumentException if {@code currentTag} is not a valid entity-tag, whatever
     *                                  {@code ifNoneMatch} is: the route's own tag is checked first, so a
     *                                  defect there is never hidden by an absent header
     */
    public static boolean matches(@Nullable String ifNoneMatch, @NotNull String currentTag) {
        return anyMemberMatches(ifNoneMatch, currentTag, EntityTags::weakMatch);
    }

    /**
     * Tells whether the {@code If-Match} field value matches the current tag by strong comparison of
     * RFC 9110 section 13.1.1 ({@code WEB-RESPONSE-20}): the value is {@code *} or a comma-separated
     * list of entity-tags with optional whitespace around members, parsed exactly like
     * {@link #matches(String, String)}. {@code *} matches any valid current tag, weak included; a
     * member matches only when neither it nor {@code currentTag} carries the {@code W/} prefix and the
     * opaque-tags are identical octet for octet, so a weak current tag matches nothing but {@code *}.
     * A malformed member never matches and never throws; a valid member beside it still can match.
     *
     * @param ifMatch    the field value, or {@code null} when the header is absent
     * @param currentTag the route's current entity tag in wire form, strong or weak
     * @return {@code true} if the field value matches {@code currentTag}; {@code false} for a
     *         {@code null} or blank value (the caller decides what an absent header means)
     * @throws NullPointerException     if {@code currentTag} is {@code null}, even when {@code ifMatch}
     *                                  is {@code null} too
     * @throws IllegalArgumentException if {@code currentTag} is not a valid entity-tag, whatever
     *                                  {@code ifMatch} is: the route's own tag is checked first, so a
     *                                  defect there is never hidden by an absent header
     */
    public static boolean matchesStrong(@Nullable String ifMatch, @NotNull String currentTag) {
        return anyMemberMatches(ifMatch, currentTag, EntityTags::strongMatch);
    }

    /** Weak comparison (RFC 9110 section 8.8.3.2): the {@code W/} prefix is ignored on both sides. */
    private static boolean weakMatch(@NotNull String member, @NotNull String current) {
        return opaque(member).equals(opaque(current));
    }

    /** Strong comparison (RFC 9110 section 8.8.3.2): neither tag is weak and the opaque-tags are equal. */
    private static boolean strongMatch(@NotNull String member, @NotNull String current) {
        return !member.startsWith("W/") && !current.startsWith("W/") && member.equals(current);
    }

    /**
     * The list walk shared by both helpers: validates {@code currentTag}, then reports whether
     * {@code *} or any valid member satisfies {@code comparison}; a malformed member is skipped.
     */
    private static boolean anyMemberMatches(
            @Nullable String fieldValue,
            @NotNull String currentTag,
            @NotNull BiPredicate<String, String> comparison) {
        requireEntityTag(currentTag);
        if (fieldValue == null || fieldValue.isBlank()) {
            return false;
        }
        int length = fieldValue.length();
        int pos = 0;
        while (pos < length) {
            pos = skipWhitespace(fieldValue, pos);
            if (pos >= length) {
                break;
            }
            if (fieldValue.charAt(pos) == '*') {
                int after = skipWhitespace(fieldValue, pos + 1);
                if (after >= length || fieldValue.charAt(after) == ',') {
                    return true;
                }
            } else {
                int end = tagEnd(fieldValue, pos);
                if (end > 0) {
                    int after = skipWhitespace(fieldValue, end);
                    if (after >= length || fieldValue.charAt(after) == ',') {
                        if (comparison.test(fieldValue.substring(pos, end), currentTag)) {
                            return true;
                        }
                        pos = after + 1;
                        continue;
                    }
                }
            }
            // Malformed member: resume after the next comma. A comma inside a valid quoted tag is
            // never reached here because valid tags are consumed whole above.
            int comma = fieldValue.indexOf(',', pos);
            if (comma < 0) {
                break;
            }
            pos = comma + 1;
        }
        return false;
    }

    /**
     * Refuses anything but the full wire form of an RFC 9110 section 8.8.3 entity-tag.
     *
     * @param entityTag the value to check
     * @throws NullPointerException     if {@code entityTag} is {@code null}
     * @throws IllegalArgumentException naming the value when it is not a strong or weak entity-tag
     */
    static void requireEntityTag(@NotNull String entityTag) {
        Objects.requireNonNull(entityTag, "entityTag must not be null");
        if (tagEnd(entityTag, 0) != entityTag.length()) {
            throw new IllegalArgumentException(
                    "entityTag must be an RFC 9110 section 8.8.3 entity-tag,"
                            + " strong (\"x\") or weak (W/\"x\"), but was: "
                            + entityTag);
        }
    }

    /** The opaque-tag part (quotes included) of a valid entity-tag, without the {@code W/} prefix. */
    private static @NotNull String opaque(@NotNull String tag) {
        return tag.startsWith("W/") ? tag.substring(2) : tag;
    }

    private static int skipWhitespace(@NotNull String s, int pos) {
        int result = pos;
        while (result < s.length() && (s.charAt(result) == ' ' || s.charAt(result) == '\t')) {
            result++;
        }
        return result;
    }

    /**
     * Returns the index just after the entity-tag starting at {@code start}, or {@code -1} when none
     * starts there. etagc is %x21 / %x23-7E / obs-text, so a comma is legal inside a tag.
     */
    private static int tagEnd(@NotNull String s, int start) {
        int pos = start;
        if (s.startsWith("W/", pos)) {
            pos += 2;
        }
        if (pos >= s.length() || s.charAt(pos) != '"') {
            return -1;
        }
        pos++;
        while (pos < s.length()) {
            char c = s.charAt(pos);
            if (c == '"') {
                return pos + 1;
            }
            boolean etagc = c == 0x21 || (c >= 0x23 && c <= 0x7E) || (c >= 0x80 && c <= 0xFF);
            if (!etagc) {
                return -1;
            }
            pos++;
        }
        return -1;
    }
}
