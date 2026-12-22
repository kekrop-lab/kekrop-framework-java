package org.kekrop.web.handler.route;

import com.google.auto.service.AutoService;
import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.web.Options;

/**
 * The {@code @Options} owner of the seven thin per-verb dispatcher-generation handlers —
 * see {@link GetDispatcherHandler}'s own class Javadoc for the shared design. A consumer's own explicit
 * {@code @Options} handler is generated exactly like any other verb; the AUTOMATIC {@code OPTIONS}
 * response (from the whole route table, when no explicit handler was registered) is a runtime concern
 * {@code RouteTable} resolves, never a build-time one this handler produces.
 */
@AutoService(Handler.class)
public final class OptionsDispatcherHandler implements Handler {

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return Options.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        DispatcherGenerator.generate(ctx, HttpVerb.OPTIONS);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.OPTIONS);
    }

    /**
     * Hands the run-end work to {@code RunRoutes#complete}: the engine calls {@code runComplete} on all
     * seven verb handlers once per run, and only the first call does anything (the cross-controller
     * duplicate check and the route-table print), the other six return at once. Done here, not in
     * {@link #handle(Context)}, because only at run end is every controller's route known.
     *
     * @param ctx the run's shared mediator, never {@code null}
     * @throws RouteTableException if two routes of the run share a verb and a path
     */
    @Override
    public void runComplete(@NotNull Context ctx) {
        // Whole-module work (cross-controller duplicate check, route table print); see RunRoutes.
        RunRoutes.complete(ctx);
    }
}
