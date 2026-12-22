package org.kekrop.model.ast.expression.staticclassref;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.type.complex.KekropComplexType;

/**
 * A builder for {@link StaticClassReference}.
 */
public final class StaticClassReferenceBuilder {
    /**
     * Constructs a new {@code StaticClassReferenceBuilder}.
     */
    public StaticClassReferenceBuilder() {}

    private KekropComplexType type;

    @NotNull
    public StaticClassReferenceBuilder withType(@NotNull KekropComplexType type) {
        this.type = type;
        return this;
    }

    @NotNull
    public StaticClassReference build() {
        if (type == null) {
            throw new KekropStructureException("type must be set");
        }
        return new StaticClassReference(type);
    }
}
