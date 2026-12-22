package org.kekrop.model.ast.type.simple;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.type.KekropType;

/**
 * Represents a simple primitive type in the system, extending the capabilities of
 * {@link KekropType}. It provides functionality to handle and compare primitive types
 * and convert object-based values to primitive representations.
 */
public final class KekropSimpleType extends KekropType {

    /**
     * Represents the specific primitive type associated with this instance of
     * {@link KekropSimpleType}. The type is defined using the {@link SimpleTypeEnum} enumeration,
     * which includes all supported primitive types (e.g., int, boolean, etc.).
     * <p>
     * This field is immutable and is used to define and differentiate between different
     * primitive types in the system.
     */
    @NotNull private final SimpleTypeEnum type;

    KekropSimpleType(
            @NotNull SimpleTypeEnum type, @NotNull ReadOnlyKekropAnnotationMap annotationMap) {
        super(type.getName(), annotationMap);
        this.type = type;
    }

    /**
     * Compares the current instance's primitive type with the provided one.
     *
     * @param simpleTypeEnum the primitive type to compare against, represented by {@link SimpleTypeEnum}
     * @return true if the current instance's primitive type matches the provided one, false otherwise
     */
    public boolean is(@NotNull SimpleTypeEnum simpleTypeEnum) {
        return type == simpleTypeEnum;
    }

    /**
     * Enumeration representing the basic primitive types in Java, as well as the "void" type.
     * Provides a string representation for each primitive type.
     */
    public enum SimpleTypeEnum {
        BOOLEAN("boolean"),
        BYTE("byte"),
        CHAR("char"),
        DOUBLE("double"),
        FLOAT("float"),
        INT("int"),
        LONG("long"),
        SHORT("short"),
        VOID("void");

        private final String name;

        SimpleTypeEnum(@NotNull String name) {
            this.name = name;
        }

        @NotNull
        public String getName() {
            return name;
        }
    }
}
