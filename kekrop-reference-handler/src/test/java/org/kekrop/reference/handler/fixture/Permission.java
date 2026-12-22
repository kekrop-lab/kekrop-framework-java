package org.kekrop.reference.handler.fixture;

import org.jetbrains.annotations.NotNull;
import org.kekrop.reference.KekropReference;

/** An application-owned element interface, resolved by the handler as a classpath neighbor (never staged). */
public interface Permission extends KekropReference<String> {
    String code();

    @Override
    default @NotNull String key() {
        return code();
    }
}
