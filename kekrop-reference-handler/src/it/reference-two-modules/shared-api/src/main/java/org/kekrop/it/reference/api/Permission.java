package org.kekrop.it.reference.api;

import org.jetbrains.annotations.NotNull;
import org.kekrop.reference.KekropReference;

/** The application's element interface: identifies the one collection every module's enum joins. */
public interface Permission extends KekropReference<String> {

    String code();

    @Override
    default @NotNull String key() {
        return code();
    }
}
