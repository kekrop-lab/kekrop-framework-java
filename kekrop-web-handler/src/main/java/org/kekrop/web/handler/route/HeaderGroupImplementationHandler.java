package org.kekrop.web.handler.route;

import com.google.auto.service.AutoService;
import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.web.HeaderGroup;

/**
 * The {@code @HeaderGroup} owner of the four thin per-source group-implementation handlers —
 * see {@link PathGroupImplementationHandler}'s own class Javadoc for the shared design.
 */
@AutoService(Handler.class)
public final class HeaderGroupImplementationHandler implements Handler {

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return HeaderGroup.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        GroupImplementationGenerator.generate(ctx);
    }
}
