package org.kekrop.model.ast.module.list;

import java.util.Collections;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.collection.list.KekropList;

/**
 * List implementation for module usage declarations.
 */
public final class KekropModuleUseList extends KekropList<String>
        implements ReadOnlyKekropModuleUseList {
    private static final KekropModuleUseList EMPTY_SINGLETON =
            new KekropModuleUseList(Collections.emptyList(), true);

    @NotNull
    public static KekropModuleUseList empty() {
        return EMPTY_SINGLETON;
    }

    @NotNull
    public static KekropModuleUseList of() {
        return new KekropModuleUseList();
    }

    @NotNull
    public static KekropModuleUseList of(String @NotNull ... input) {
        return new KekropModuleUseList(input);
    }

    @NotNull
    public static KekropModuleUseList copyOf(@NotNull List<String> list) {
        return new KekropModuleUseList(list);
    }

    @NotNull
    public static KekropModuleUseList copyOf(@NotNull ReadOnlyKekropModuleUseList input) {
        return new KekropModuleUseList(input);
    }

    KekropModuleUseList() {}

    KekropModuleUseList(String @NotNull ... input) {
        super(input);
    }

    KekropModuleUseList(@NotNull List<String> input) {
        super(input);
    }

    KekropModuleUseList(@NotNull ReadOnlyKekropModuleUseList input) {
        super(input);
    }

    // Private (not protected): the class is final and external subclassing is forbidden by the
    // Strict Core Ownership rule; this constructor backs only the in-class EMPTY_SINGLETON.
    private KekropModuleUseList(List<String> list, boolean readOnly) {
        super(list, readOnly);
    }
}
