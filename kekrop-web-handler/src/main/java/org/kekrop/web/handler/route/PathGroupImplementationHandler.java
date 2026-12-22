package org.kekrop.web.handler.route;

import com.google.auto.service.AutoService;
import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.web.PathGroup;

/**
 * The {@code @PathGroup} owner of the four thin per-source group-implementation handlers
 * (WEB-HANDLER-GROUPWIRING-1). Each of the four owns exactly one group-marker
 * annotation — the engine's "one annotation, one handler" rule is left untouched, mirroring the
 * seven-verb-handlers precedent ({@link GetDispatcherHandler}) — and delegates the actual work to
 * the one shared {@link GroupImplementationGenerator}, triggered exactly once per group interface: no
 * collision with a second verb or controller sharing the same group, no state shared between handlers.
 */
@AutoService(Handler.class)
public final class PathGroupImplementationHandler implements Handler {

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return PathGroup.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        GroupImplementationGenerator.generate(ctx);
    }
}
