package org.kekrop.model.ast.module.provision;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.collection.list.KekropGenericList;
import org.kekrop.model.collection.list.KekropList;

/**
 * Builder for {@link KekropProvision}.
 */
public final class KekropProvisionBuilder {
    private String serviceName;
    private KekropList<String> implementations =
            (KekropList<String>) KekropGenericList.<String>empty();

    public KekropProvisionBuilder() {}

    @NotNull
    public KekropProvisionBuilder withServiceName(@NotNull String serviceName) {
        this.serviceName = serviceName;
        return this;
    }

    @NotNull
    public KekropProvisionBuilder withImplementation(@NotNull String implementation) {
        if (this.implementations.isReadOnly()) {
            this.implementations = KekropGenericList.copyOf(this.implementations);
        }
        this.implementations.add(implementation);
        return this;
    }

    /**
     * Builds and returns a {@code Provision} instance.
     *
     * @return the constructed provision
     * @throws KekropStructureException if the builder state is invalid
     */
    @NotNull
    public KekropProvision build() throws KekropStructureException {
        validate();
        return new KekropProvision(serviceName, implementations);
    }

    private void validate() throws KekropStructureException {
        if (serviceName == null) {
            throw new KekropStructureException("serviceName must not be null");
        }
    }
}
