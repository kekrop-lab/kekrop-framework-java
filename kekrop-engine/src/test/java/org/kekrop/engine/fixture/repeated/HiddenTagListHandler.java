package org.kekrop.engine.fixture.repeated;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;

/** Owns the container annotation and edits nothing. */
public final class HiddenTagListHandler implements Handler {

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return HiddenTagList.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {}
}
