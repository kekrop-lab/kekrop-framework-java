package org.kekrop.web.handler.route;

import com.google.auto.service.AutoService;
import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.web.Socket;

/**
 * The {@code @Socket} owner — the socket half's ONLY {@code Handler}, deliberately unlike the HTTP
 * half's seven thin per-verb handlers
 * ({@code GetDispatcherHandler}, ..., {@code HeadDispatcherHandler}). {@code @Socket} is a
 * single class-level trigger (it carries {@code @KekropTrigger} itself, {@link Socket}'s own javadoc),
 * so exactly one handler owning it is invoked on every socket class — there is no per-verb split to
 * mirror here, since HTTP's seven-thin-handler shape exists only because HTTP has seven independent
 * verb-trigger annotations, a fact that does not hold for the socket half at all.
 *
 * <p><b>Two independent generators, one dispatch.</b> The engine's "one annotation, one
 * handler" rule (architecture invariant) means the AsyncAPI documentation generator ({@link
 * SocketAsyncApiGenerator}) cannot own a second {@code Handler} of its own the way the HTTP half's
 * {@code GetOpenApiHandler}/{@code GetDispatcherHandler} pair does — HTTP has seven independent
 * verb-trigger annotations to split codegen from documentation across, {@code @Socket} has exactly one.
 * This method therefore calls both generators directly, dispatcher first: {@link
 * SocketDispatcherGenerator} is the generator {@code @Socket} was originally wired for and
 * stays untouched, its own build-time checks (static callbacks, unique recipients, path
 * template consistency, ...) run unchanged and first, so {@link SocketAsyncApiGenerator} only ever
 * documents a class that has already passed them.
 */
@AutoService(Handler.class)
public final class SocketDispatcherHandler implements Handler {

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return Socket.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        SocketDispatcherGenerator.generate(ctx);
        SocketAsyncApiGenerator.generate(ctx);
    }
}
