package org.kekrop.model.ast.module.provision;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.collection.list.KekropGenericList;
import org.kekrop.model.collection.list.KekropList;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * Provision of a service by a Java module.
 */
public final class KekropProvision {
    private final String serviceName;
    private final KekropList<String> implementations;

    KekropProvision(@NotNull String serviceName, @NotNull KekropList<String> implementations) {
        this.serviceName = serviceName;
        // Seal the internal defensive copy so a downcast of the published ReadOnly view cannot
        // mutate this immutable model.
        KekropGenericList<String> sealedImplementations = KekropGenericList.copyOf(implementations);
        sealedImplementations.seal();
        this.implementations = sealedImplementations;
    }

    @NotNull
    public String getServiceName() {
        return serviceName;
    }

    @NotNull
    public ReadOnlyKekropList<String> getImplementations() {
        return implementations;
    }

    /**
     * Equality and {@link #hashCode()} delegate to the content-only equality of the underlying
     * {@code Kekrop*} collection(s), which intentionally ignores each collection's concrete kind
     * (see {@code KekropList}/{@code KekropMap}). Two otherwise-identical nodes whose collections
     * differ only in <em>kind</em>, not contents, can therefore collide; avoid relying on
     * cross-kind distinctness when using this node as a {@code Set} element or {@code Map} key.
     */
    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        KekropProvision kekropProvision = (KekropProvision) o;
        return Objects.equals(serviceName, kekropProvision.serviceName)
                && Objects.equals(implementations, kekropProvision.implementations);
    }

    @Override
    public int hashCode() {
        return Objects.hash(serviceName, implementations);
    }

    @Override
    public String toString() {
        return "Provision{"
                + "serviceName='"
                + serviceName
                + '\''
                + ", implementations="
                + implementations
                + '}';
    }
}
