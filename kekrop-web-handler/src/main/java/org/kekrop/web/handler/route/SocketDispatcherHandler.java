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
 * <p><b>Two generators, one dispatch.</b> The engine's "one annotation, one handler" rule
 * (architecture invariant) gives {@code @Socket} one {@code Handler}, so this class calls both
 * generators, {@link SocketDispatcherGenerator} first: its build-time checks refuse a bad class
 * before anything documents it, and the groups it resolved are handed to {@link
 * SocketAsyncApiGenerator} ({@code WEB-HANDLER-ASYNCAPI-1}).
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
        SocketAsyncApiGenerator.generate(ctx, SocketDispatcherGenerator.generate(ctx));
    }
}
