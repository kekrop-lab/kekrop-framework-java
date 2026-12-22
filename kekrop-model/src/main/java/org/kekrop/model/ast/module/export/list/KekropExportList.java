package org.kekrop.model.ast.module.export.list;

import java.util.Collections;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.module.export.KekropExport;
import org.kekrop.model.collection.list.KekropList;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * Implementation of {@link ReadOnlyKekropExportList}.
 */
public final class KekropExportList extends KekropList<KekropExport>
        implements ReadOnlyKekropExportList {
    private static final KekropExportList EMPTY_SINGLETON =
            new KekropExportList(Collections.emptyList(), true);

    @NotNull
    public static KekropExportList empty() {
        return EMPTY_SINGLETON;
    }

    @NotNull
    public static KekropExportList of() {
        return new KekropExportList();
    }

    @NotNull
    public static KekropExportList of(KekropExport @NotNull ... input) {
        return new KekropExportList(input);
    }

    @NotNull
    public static KekropExportList copyOf(@NotNull List<KekropExport> list) {
        return new KekropExportList(list);
    }

    @NotNull
    public static KekropExportList copyOf(@NotNull ReadOnlyKekropExportList input) {
        return new KekropExportList(input);
    }

    KekropExportList() {
        super();
    }

    KekropExportList(KekropExport @NotNull ... input) {
        super(input);
    }

    KekropExportList(@NotNull List<KekropExport> input) {
        super(input);
    }

    KekropExportList(@NotNull ReadOnlyKekropList<KekropExport> input) {
        super(input);
    }

    @Override
    public void add(@NotNull KekropExport element) {
        super.add(element);
    }

    // Private (not protected): the class is final and external subclassing is forbidden by the
    // Strict Core Ownership rule; this constructor backs only the in-class EMPTY_SINGLETON.
    private KekropExportList(List<KekropExport> list, boolean readOnly) {
        super(list, readOnly);
    }
}
