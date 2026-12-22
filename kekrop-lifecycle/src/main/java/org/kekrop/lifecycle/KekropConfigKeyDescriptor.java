package org.kekrop.lifecycle;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * One config key a module declares in its own {@link KekropConfigDescriptorReader#RESOURCE_NAME}
 * descriptor: its full {@code prefix.key} name, its type, its compiled-in default, a one-line human
 * description, and whether its value is a secret.
 * <p>
 * The environment-variable name and the owning module are derived from {@link #key()}, never stored
 * (LIFECYCLE-DESCRIPTOR-8, LIFECYCLE-DESCRIPTOR-9).
 * <p>
 * Construction throws a {@link NullPointerException} for a {@code null} component and an
 * {@link IllegalArgumentException} for a blank {@code key}, {@code type} or {@code description}, or a
 * {@code key} without a module prefix.
 *
 * @param key          the full {@code prefix.key} name (e.g. {@code "web.port"}), never {@code null} or
 *                     blank, and containing a {@code .} that is neither its first nor its last character,
 *                     separating the module prefix from the rest
 * @param type         a one-word type name (e.g. {@code "int"}, {@code "boolean"}, {@code "String"}) —
 *                     informational only (LIFECYCLE-DESCRIPTOR-17), never {@code null} or blank
 * @param defaultValue this key's compiled-in default, as text — the value {@link KekropConfigSource}
 *                     falls back to when neither the environment nor the file supplies one; never
 *                     {@code null}, but may be blank (an empty string is a legitimate default)
 * @param description  a one-line, human-readable description of what this key controls, never
 *                     {@code null} or blank
 * @param secret       whether this key's value must be masked wherever it is displayed (the startup log,
 *                     the generated example file) rather than shown in the clear
 */
public record KekropConfigKeyDescriptor(
        @NotNull String key,
        @NotNull String type,
        @NotNull String defaultValue,
        @NotNull String description,
        boolean secret) {

    /**
     * Validates the components; the exceptions are those listed on the record.
     *
     * @throws NullPointerException     if {@code key}, {@code type}, {@code defaultValue} or
     *                                  {@code description} is {@code null}
     * @throws IllegalArgumentException if {@code key}, {@code type} or {@code description} is blank, or
     *                                  if {@code key} has no module prefix (no {@code .} after at least one
     *                                  character and before its last character)
     */
    public KekropConfigKeyDescriptor {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(defaultValue, "defaultValue");
        Objects.requireNonNull(description, "description");
        if (key.isBlank()) {
            throw new IllegalArgumentException("key must not be blank.");
        }
        if (type.isBlank()) {
            throw new IllegalArgumentException("type must not be blank.");
        }
        if (description.isBlank()) {
            throw new IllegalArgumentException("description must not be blank.");
        }
        int dot = key.indexOf('.');
        if (dot <= 0 || dot == key.length() - 1) {
            throw new IllegalArgumentException(
                    "key '" + key + "' must have a module prefix (expected 'prefix.key').");
        }
    }
}
