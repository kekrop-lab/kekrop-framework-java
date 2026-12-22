package org.kekrop.model.ast.module.module;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.module.descriptor.KekropModuleDescriptor;

/**
 * Represents a Java module (Project Jigsaw).
 */
public final class KekropModule {
    @NotNull private final String name;
    @NotNull private final KekropModuleDescriptor descriptor;
    @NotNull private final ReadOnlyKekropAnnotationMap annotationMap;

    KekropModule(
            @NotNull String name,
            @NotNull KekropModuleDescriptor descriptor,
            @NotNull ReadOnlyKekropAnnotationMap annotationMap) {
        this.name = name;
        this.descriptor = descriptor;
        this.annotationMap = annotationMap;
    }

    @NotNull
    public String getName() {
        return name;
    }

    @NotNull
    public KekropModuleDescriptor getDescriptor() {
        return descriptor;
    }

    @NotNull
    public ReadOnlyKekropAnnotationMap getAnnotationMap() {
        return annotationMap;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        KekropModule that = (KekropModule) o;
        return Objects.equals(name, that.name) && Objects.equals(descriptor, that.descriptor);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, descriptor);
    }
}
