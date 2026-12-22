package org.kekrop.model.ast.type.variable;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.typeparam.KekropTypeParameter;

/**
 * Represents a reference to a type parameter (e.g., the use of "T" in a method signature).
 */
public final class KekropTypeVariable extends KekropType {

    @NotNull private final KekropTypeParameter parameter;

    KekropTypeVariable(
            @NotNull KekropTypeParameter parameter,
            @NotNull ReadOnlyKekropAnnotationMap annotationMap) {
        super(parameter.getName(), annotationMap);
        this.parameter = parameter;
    }

    @NotNull
    public KekropTypeParameter getParameter() {
        return parameter;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        if (!super.equals(o)) return false;
        KekropTypeVariable that = (KekropTypeVariable) o;
        return Objects.equals(parameter, that.parameter);
    }

    @Override
    public int hashCode() {
        return Objects.hash(super.hashCode(), parameter);
    }
}
