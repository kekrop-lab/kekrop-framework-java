package org.kekrop.model.ast.switch_.list;

import java.util.Collections;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.switch_.SwitchCase;
import org.kekrop.model.collection.list.KekropList;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * A specialized implementation of {@link KekropList} to manage a collection of {@link SwitchCase} objects.
 */
public final class KekropSwitchCaseList extends KekropList<SwitchCase>
        implements ReadOnlyKekropSwitchCaseList {
    private static final KekropSwitchCaseList EMPTY_SINGLETON =
            new KekropSwitchCaseList(Collections.emptyList(), true);

    @NotNull
    public static KekropSwitchCaseList empty() {
        return EMPTY_SINGLETON;
    }

    @NotNull
    public static KekropSwitchCaseList of() {
        return new KekropSwitchCaseList();
    }

    @NotNull
    public static KekropSwitchCaseList of(SwitchCase @NotNull ... input) {
        return new KekropSwitchCaseList(input);
    }

    @NotNull
    public static KekropSwitchCaseList copyOf(@NotNull List<SwitchCase> list) {
        return new KekropSwitchCaseList(list);
    }

    @NotNull
    public static KekropSwitchCaseList copyOf(@NotNull ReadOnlyKekropSwitchCaseList input) {
        return new KekropSwitchCaseList(input);
    }

    @NotNull
    public static KekropSwitchCaseList copyOf(@NotNull ReadOnlyKekropList<SwitchCase> input) {
        return new KekropSwitchCaseList(input);
    }

    KekropSwitchCaseList() {
        super();
    }

    KekropSwitchCaseList(@NotNull List<SwitchCase> list) {
        super(list);
    }

    KekropSwitchCaseList(SwitchCase @NotNull ... input) {
        super(input);
    }

    KekropSwitchCaseList(@NotNull ReadOnlyKekropSwitchCaseList input) {
        super(input);
    }

    KekropSwitchCaseList(@NotNull ReadOnlyKekropList<SwitchCase> input) {
        super(input);
    }

    // Private (not protected): the class is final and external subclassing is forbidden by the
    // Strict Core Ownership rule; this constructor backs only the in-class EMPTY_SINGLETON.
    private KekropSwitchCaseList(List<SwitchCase> list, boolean readOnly) {
        super(list, readOnly);
    }
}
