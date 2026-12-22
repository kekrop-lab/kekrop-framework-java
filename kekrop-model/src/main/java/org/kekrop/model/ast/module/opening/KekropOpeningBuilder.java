package org.kekrop.model.ast.module.opening;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.collection.list.KekropGenericList;
import org.kekrop.model.collection.list.KekropList;

/**
 * Builder for {@link KekropOpening}.
 */
public final class KekropOpeningBuilder {
    private String packageName;
    private KekropList<String> toModules = (KekropList<String>) KekropGenericList.<String>empty();

    public KekropOpeningBuilder() {}

    @NotNull
    public KekropOpeningBuilder withPackageName(@NotNull String packageName) {
        this.packageName = packageName;
        return this;
    }

    @NotNull
    public KekropOpeningBuilder withToModule(@NotNull String moduleName) {
        if (this.toModules.isReadOnly()) {
            this.toModules = KekropGenericList.copyOf(this.toModules);
        }
        this.toModules.add(moduleName);
        return this;
    }

    /**
     * Builds and returns an {@code Opening} instance.
     *
     * @return the constructed opening
     * @throws KekropStructureException if the builder state is invalid
     */
    @NotNull
    public KekropOpening build() throws KekropStructureException {
        validate();
        return new KekropOpening(packageName, toModules);
    }

    private void validate() throws KekropStructureException {
        if (packageName == null) {
            throw new KekropStructureException("packageName must not be null");
        }
    }
}
