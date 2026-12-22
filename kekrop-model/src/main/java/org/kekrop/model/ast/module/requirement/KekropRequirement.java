package org.kekrop.model.ast.module.requirement;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Requirement of a Java module.
 */
public final class KekropRequirement {
    private final String moduleName;
    private final boolean isStatic;
    private final boolean isTransitive;

    KekropRequirement(@NotNull String moduleName, boolean isStatic, boolean isTransitive) {
        this.moduleName = moduleName;
        this.isStatic = isStatic;
        this.isTransitive = isTransitive;
    }

    @NotNull
    public String getModuleName() {
        return moduleName;
    }

    public boolean isStatic() {
        return isStatic;
    }

    public boolean isTransitive() {
        return isTransitive;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        KekropRequirement that = (KekropRequirement) o;
        return isStatic == that.isStatic
                && isTransitive == that.isTransitive
                && Objects.equals(moduleName, that.moduleName);
    }

    @Override
    public int hashCode() {
        return Objects.hash(moduleName, isStatic, isTransitive);
    }

    @Override
    public String toString() {
        return "Requirement{"
                + "moduleName='"
                + moduleName
                + '\''
                + ", isStatic="
                + isStatic
                + ", isTransitive="
                + isTransitive
                + '}';
    }
}
