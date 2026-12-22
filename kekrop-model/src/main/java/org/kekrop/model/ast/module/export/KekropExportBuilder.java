package org.kekrop.model.ast.module.export;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.collection.list.KekropGenericList;
import org.kekrop.model.collection.list.KekropList;

/**
 * Builder for {@link KekropExport}.
 */
public final class KekropExportBuilder {
    private String packageName;
    private KekropList<String> toModules = (KekropList<String>) KekropGenericList.<String>empty();

    public KekropExportBuilder() {}

    @NotNull
    public KekropExportBuilder withPackageName(@NotNull String packageName) {
        this.packageName = packageName;
        return this;
    }

    @NotNull
    public KekropExportBuilder withToModule(@NotNull String moduleName) {
        if (this.toModules.isReadOnly()) {
            this.toModules = KekropGenericList.copyOf(this.toModules);
        }
        this.toModules.add(moduleName);
        return this;
    }

    /**
     * Builds and returns an {@code Export} instance.
     *
     * @return the constructed export
     * @throws KekropStructureException if the builder state is invalid
     */
    @NotNull
    public KekropExport build() throws KekropStructureException {
        validate();
        return new KekropExport(packageName, toModules);
    }

    private void validate() throws KekropStructureException {
        if (packageName == null) {
            throw new KekropStructureException("packageName must not be null");
        }
    }
}
