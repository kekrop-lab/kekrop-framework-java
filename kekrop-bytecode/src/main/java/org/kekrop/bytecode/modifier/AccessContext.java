package org.kekrop.bytecode.modifier;

/**
 * The bytecode location whose {@code access} bitset is being decoded, supplied to
 * {@link ModifierMapper#fromAccessFlags(int, AccessContext)}.
 * <p>
 * A context is required because three JVM access bits are overloaded by location, so the same bit
 * decodes to different modifiers (or to a dropped flag) depending on where it sits — see
 * BYTECODE-MODIFIERS-2:
 * <ul>
 *   <li>{@code 0x0020} — {@code ACC_SUPER} on a {@link #TYPE} (dropped) vs {@code ACC_SYNCHRONIZED}
 *       on a {@link #METHOD};</li>
 *   <li>{@code 0x0040} — {@code ACC_VOLATILE} on a {@link #FIELD} vs {@code ACC_BRIDGE} on a
 *       {@link #METHOD} (dropped);</li>
 *   <li>{@code 0x0080} — {@code ACC_TRANSIENT} on a {@link #FIELD} vs {@code ACC_VARARGS} on a
 *       {@link #METHOD} (dropped).</li>
 * </ul>
 * Every other modelled bit decodes identically in all three contexts.
 */
public enum AccessContext {

    /** A class-file header (class, interface, enum, annotation, or record). */
    TYPE,

    /** A field declaration. */
    FIELD,

    /** A method declaration (including {@code <init>} / {@code <clinit>}). */
    METHOD
}
