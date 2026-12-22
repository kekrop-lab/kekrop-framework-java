package org.kekrop.model.ast.modifier;

/**
 * Describes access levels for fields, methods, and classes in the Kekrop model.
 */
public enum AccessLevel {
    PUBLIC,
    PRIVATE,
    PROTECTED,
    PACKAGE_PRIVATE;

    /**
     * Returns the default access level used by the framework.
     *
     * @return the default access level
     */
    // Constant by definition: the framework default access level is always PACKAGE_PRIVATE.
    @SuppressWarnings("SameReturnValue")
    public static AccessLevel getDefaultValue() {
        return PACKAGE_PRIVATE;
    }

    /**
     * Returns the access level name as a lower-case string suitable for use
     * in generated source or diagnostics.
     *
     * @return the lower-case textual representation of this access level
     */
    public String getValueAsString() {
        return this.toString().toLowerCase();
    }
}
