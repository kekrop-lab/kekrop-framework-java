package org.kekrop.model.ast.module.export;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.collection.list.KekropGenericList;
import org.kekrop.model.collection.list.KekropList;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * Export of a Java module.
 */
public final class KekropExport {
    private final String packageName;
    private final KekropList<String> toModules;

    KekropExport(@NotNull String packageName, @NotNull KekropList<String> toModules) {
        this.packageName = packageName;
        // Seal the internal defensive copy so a downcast of the published ReadOnly view cannot
        // mutate this immutable model.
        KekropGenericList<String> sealedToModules = KekropGenericList.copyOf(toModules);
        sealedToModules.seal();
        this.toModules = sealedToModules;
    }

    @NotNull
    public String getPackageName() {
        return packageName;
    }

    @NotNull
    public ReadOnlyKekropList<String> getToModules() {
        return toModules;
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
        KekropExport kekropExport = (KekropExport) o;
        return Objects.equals(packageName, kekropExport.packageName)
                && Objects.equals(toModules, kekropExport.toModules);
    }

    @Override
    public int hashCode() {
        return Objects.hash(packageName, toModules);
    }

    @Override
    public String toString() {
        return "Export{" + "packageName='" + packageName + '\'' + ", toModules=" + toModules + '}';
    }
}
