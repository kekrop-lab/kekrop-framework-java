package org.kekrop.model.ast.module.export.list;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.module.export.KekropExport;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * A read-only list of {@link KekropExport} elements.
 */
public interface ReadOnlyKekropExportList extends ReadOnlyKekropList<KekropExport> {
    /**
     * Returns an unmodifiable empty {@link ReadOnlyKekropExportList}.
     *
     * @return an empty read-only export list
     */
    @NotNull
    static ReadOnlyKekropExportList empty() {
        return KekropExportList.empty();
    }
}
