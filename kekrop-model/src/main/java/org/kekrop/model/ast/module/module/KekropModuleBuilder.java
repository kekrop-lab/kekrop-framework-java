package org.kekrop.model.ast.module.module;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.map.KekropAnnotationMap;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.module.descriptor.KekropModuleDescriptor;

/**
 * Builder for {@link KekropModule}.
 */
public final class KekropModuleBuilder {
    private String name;
    private KekropModuleDescriptor descriptor;
    private KekropAnnotationMap annotationMap = KekropAnnotationMap.empty();

    public KekropModuleBuilder() {}

    public KekropModuleBuilder(@NotNull KekropModule module) {
        this.name = module.getName();
        this.descriptor = module.getDescriptor();
        this.annotationMap =
                module.getAnnotationMap().isEmpty()
                        ? KekropAnnotationMap.empty()
                        : KekropAnnotationMap.copyOf(module.getAnnotationMap());
    }

    public KekropModuleBuilder withName(@NotNull String name) {
        this.name = name;
        return this;
    }

    public KekropModuleBuilder withDescriptor(@NotNull KekropModuleDescriptor descriptor) {
        this.descriptor = descriptor;
        return this;
    }

    public ReadOnlyKekropAnnotationMap getAnnotationMap() {
        return KekropAnnotationMap.copyOf(annotationMap);
    }

    public KekropModuleBuilder withAnnotation(@NotNull KekropAnnotation annotation) {
        if (this.annotationMap.isReadOnly()) {
            this.annotationMap = KekropAnnotationMap.of();
        }
        this.annotationMap.put(annotation.getType(), annotation);
        return this;
    }

    /**
     * Builds and returns a {@code KekropModule} instance.
     *
     * @return the constructed module
     * @throws KekropStructureException if the builder state is invalid
     */
    @NotNull
    public KekropModule build() throws KekropStructureException {
        validate();

        KekropAnnotationMap sealedAnnotations = KekropAnnotationMap.copyOf(annotationMap);
        sealedAnnotations.seal();
        return new KekropModule(name, descriptor, sealedAnnotations);
    }

    private void validate() throws KekropStructureException {
        if (name == null) {
            throw new KekropStructureException("Module name is not set");
        }
        if (descriptor == null) {
            throw new KekropStructureException("Module descriptor is not set");
        }
    }
}
