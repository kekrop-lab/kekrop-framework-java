package org.kekrop.it.web;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.PatchField;

/** Names the state of a {@link PatchField} the way the PATCH oracle's route echoes it. */
final class PatchStates {

    private PatchStates() {
    }

    /** {@code absent}, {@code cleared}, or the value itself. */
    static @NotNull String of(@NotNull PatchField<?> field) {
        if (field.isAbsent()) {
            return "absent";
        }
        return field.isCleared() ? "cleared" : String.valueOf(field.value());
    }
}
