package org.kekrop.scheduler.handler;

import com.google.auto.service.AutoService;
import java.lang.annotation.Annotation;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.EngineException;
import org.kekrop.engine.Handler;
import org.kekrop.engine.MethodTrigger;
import org.kekrop.scheduler.Every;

/**
 * Build-time half of the scheduled-jobs feature: checks every {@link Every @Every} method and generates the
 * job registrar the {@code kekrop-scheduler} runtime discovers (SCHEDULER-HANDLER-DISCOVERY-1,
 * SCHEDULER-HANDLER-VALIDATION-1, SCHEDULER-HANDLER-REGISTRAR-1).
 *
 * <p>The engine fires this handler for a class carrying {@code @Every} on a method and hands over the
 * annotated methods through {@link Context#triggeringMethods()}. All of them are validated before anything
 * is generated, so a class with one invalid method gets no registrar at all, and the first violation in
 * declaration order is the one reported (the practice of the sibling handlers: one fail-fast error per
 * class). A class without {@code @Every} never reaches this handler and is left alone
 * (SCHEDULER-HANDLER-REGISTRAR-6). The handler declares no ordering constraint ({@link #after()} stays empty).
 *
 * <p>Methods declared in a record are treated like those of a class. A concrete {@code @Every} method of an
 * interface, an enum or an annotation type never reaches this handler: the model does not represent those
 * members, so the engine does not offer them to any handler and the build fails there instead
 * (SCHEDULER-HANDLER-VALIDATION-13); nothing is validated or generated for them.
 */
@AutoService(Handler.class)
public final class EveryHandler implements Handler {

    /**
     * Declares the annotation this handler owns.
     *
     * @return {@link Every}, never {@code null}
     */
    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return Every.class;
    }

    /**
     * Validates the {@code @Every} methods of the current class and generates its registrar and one job class
     * per method (SCHEDULER-HANDLER-REGISTRAR-1). Generates nothing when no method is offered.
     *
     * @param ctx the run's mediator; its current class declares the annotated methods
     * @throws EngineException if a method breaks a rule (the message names the class, the method and the
     *                         rule), or if a class with the registrar's name already exists
     */
    @Override
    public void handle(@NotNull Context ctx) {
        String declaringQName = ctx.currentClass().getQName();
        List<MethodTrigger> triggers = ctx.triggeringMethods();
        if (triggers.isEmpty()) {
            // Reached only when the annotation sits somewhere other than on a method, which its
            // @Target
            // forbids; nothing to generate.
            return;
        }
        List<JobSpec> jobs = JobSpec.allOf(declaringQName, triggers);
        JobRegistrarGenerator.generate(ctx, declaringQName, jobs);
        ctx.log()
                .info(
                        "kekrop-scheduler: generated "
                                + JobRegistrarGenerator.registrarQName(declaringQName)
                                + " for "
                                + jobs.size()
                                + " job(s)");
    }
}
