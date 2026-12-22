package org.kekrop.model.ast.module.requirement;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.exception.KekropStructureException;

/**
 * Builder for {@link KekropRequirement}.
 */
public final class KekropRequirementBuilder {
    private String moduleName;
    private boolean isStatic;
    private boolean isTransitive;

    public KekropRequirementBuilder() {}

    @NotNull
    public KekropRequirementBuilder withModuleName(@NotNull String moduleName) {
        this.moduleName = moduleName;
        return this;
    }

    @NotNull
    public KekropRequirementBuilder withStatic(boolean isStatic) {
        this.isStatic = isStatic;
        return this;
    }

    @NotNull
    public KekropRequirementBuilder withTransitive(boolean isTransitive) {
        this.isTransitive = isTransitive;
        return this;
    }

    @NotNull
    public KekropRequirement build() {
        if (moduleName == null) {
            throw new KekropStructureException("moduleName must not be null");
        }
        return new KekropRequirement(moduleName, isStatic, isTransitive);
    }
}
