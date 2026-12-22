package org.kekrop.model.ast.modifier;

/**
 * Represents standard Java modifiers used within the Kekrop framework model.
 * <p>
 * These modifiers correspond to Java language keywords and are used to describe
 * structural and behavioral properties of classes, methods, and fields.
 * Unlike raw bytecode flags, this enum focuses on the "business" model of the Java code.
 */
public enum KekropModifier {
    /** The element is associated with the class rather than an instance. */
    STATIC,
    /** The class cannot be instantiated, or the method must be implemented by a subclass. */
    ABSTRACT,
    /** The value of a field cannot be changed, a method cannot be overridden, or a class cannot be subclassed. */
    FINAL,
    /** Indicates that a field's value may be changed by multiple threads. */
    VOLATILE,
    /** Indicates that a field should not be serialized. */
    TRANSIENT,
    /** Ensures that only one thread can execute a method or block of code at a time. */
    SYNCHRONIZED,
    /** Indicates that a method is implemented in native code using JNI. */
    NATIVE,
    /** Ensures that floating-point calculations are consistent across different platforms (strictfp). */
    STRICTFP,
    /** Indicates that the class or interface is sealed, restricting which other classes or interfaces may extend or implement it. */
    SEALED,
    /** Indicates that a class or interface that extends or implements a sealed class or interface is not itself sealed. */
    NON_SEALED;

    /**
     * Returns the modifier name as a lower-case string suitable for use
     * in generated source or bytecode-related diagnostics.
     *
     * @return the lower-case textual representation of this modifier
     */
    public String getValueAsString() {
        return this.toString().toLowerCase();
    }
}
