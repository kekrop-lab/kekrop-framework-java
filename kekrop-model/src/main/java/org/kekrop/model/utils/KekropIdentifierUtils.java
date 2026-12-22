package org.kekrop.model.utils;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import org.jetbrains.annotations.Nullable;

/**
 * Utility class for Java identifier validation according to JLS §3.8.
 */
public final class KekropIdentifierUtils {

    private static final Set<String> KEYWORDS;

    /**
     * Restricted identifiers that the JLS forbids specifically as <em>type</em> names while still
     * permitting them as variable/method names (JLS §3.8 / §3.9). They are therefore rejected only
     * on the qualified-type-name path ({@link #isValidQualifiedIdentifier}), never by the general
     * {@link #isValidIdentifier} check.
     */
    private static final Set<String> RESTRICTED_TYPE_IDENTIFIERS;

    static {
        Set<String> keywords = new HashSet<>();
        Collections.addAll(
                keywords,
                "abstract",
                "continue",
                "for",
                "new",
                "switch",
                "assert",
                "default",
                "if",
                "package",
                "synchronized",
                "boolean",
                "do",
                "goto",
                "private",
                "this",
                "break",
                "double",
                "implements",
                "protected",
                "throw",
                "byte",
                "else",
                "import",
                "public",
                "throws",
                "case",
                "enum",
                "instanceof",
                "return",
                "transient",
                "catch",
                "extends",
                "int",
                "short",
                "try",
                "char",
                "final",
                "interface",
                "static",
                "void",
                "class",
                "finally",
                "long",
                "strictfp",
                "volatile",
                "const",
                "float",
                "native",
                "super",
                "while",
                "_",
                "true",
                "false",
                "null");
        KEYWORDS = Collections.unmodifiableSet(keywords);

        Set<String> restrictedTypeIdentifiers = new HashSet<>();
        Collections.addAll(restrictedTypeIdentifiers, "var", "yield", "record");
        RESTRICTED_TYPE_IDENTIFIERS = Collections.unmodifiableSet(restrictedTypeIdentifiers);
    }

    private KekropIdentifierUtils() {}

    /**
     * Checks if the given string is a valid Java identifier.
     *
     * @param identifier the string to check
     * @return {@code true} if valid, {@code false} otherwise
     */
    public static boolean isValidIdentifier(@Nullable String identifier) {
        if (identifier == null || identifier.isEmpty()) {
            return false;
        }

        if (KEYWORDS.contains(identifier)) {
            return false;
        }

        if (!Character.isJavaIdentifierStart(identifier.charAt(0))) {
            return false;
        }

        for (int i = 1; i < identifier.length(); i++) {
            if (!Character.isJavaIdentifierPart(identifier.charAt(i))) {
                return false;
            }
        }

        return true;
    }

    /**
     * Checks if the given string is a valid qualified Java identifier (e.g., a.b.C).
     *
     * @param qualifiedName the string to check
     * @return {@code true} if valid, {@code false} otherwise
     */
    public static boolean isValidQualifiedIdentifier(@Nullable String qualifiedName) {
        if (qualifiedName == null || qualifiedName.isEmpty()) {
            return false;
        }

        String[] parts = qualifiedName.split("\\.", -1);
        for (String part : parts) {
            if (part.isBlank()) {
                return false;
            }
            if (!isValidIdentifier(part)) {
                return false;
            }
            // Reject restricted type identifiers (e.g. "var") that pass the general identifier
            // check but are illegal as type/package names and would yield an uncompilable name.
            if (RESTRICTED_TYPE_IDENTIFIERS.contains(part)) {
                return false;
            }
        }

        return true;
    }
}
