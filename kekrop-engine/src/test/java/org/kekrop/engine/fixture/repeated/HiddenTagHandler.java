package org.kekrop.engine.fixture.repeated;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;

/** Owns the element annotation and edits nothing. */
public final class HiddenTagHandler implements Handler {

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return HiddenTag.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {}
}
