package org.kekrop.engine;

import java.lang.annotation.Annotation;
import java.util.Collections;
import java.util.Set;
import org.jetbrains.annotations.NotNull;

/**
 * The build-time contract a feature author implements to react to a single annotation.
 * <p>
 * A handler declares which annotation it owns, which annotations it must run after, and the logic
 * itself. Ownership is exclusive: <b>one annotation maps to exactly one handler</b>. Two handlers
 * returning the same {@link #handles()} type are a misconfiguration and are rejected before the run
 * starts (architecture invariant: one annotation &harr; one handler).
 * <p>
 * The engine only ever reads the <i>name</i> off the {@link Class} objects returned here (ENGINE-SPI-1);
 * the annotation class itself is the handler's own build-time dependency, so referencing it as a
 * {@code Class} is compiler-checked.
 */
public interface Handler {

    /**
     * Returns the annotation type this handler owns and reacts to.
     * <p>
     * This is exclusive: no other handler may return the same type. The engine matches an annotated
     * class to its handler by this type's name.
     *
     * @return the owned annotation type, never {@code null}
     */
    @NotNull
    Class<? extends Annotation> handles();

    /**
     * Returns the annotation types whose handlers must run before this one.
     * <p>
     * This expresses <i>relative ordering only</i>, not a presence requirement: if an entry is owned
     * by no loaded handler, the constraint is vacuously satisfied (the ordering step drops it and
     * warns; it does not fail). The default is an empty set, i.e. no ordering constraint.
     * <p>
     * {@link java.util.Set} is intentional here: the no-{@code java.util}-in-public-API rule is
     * specific to {@code kekrop-model}; it does not bind the engine SPI.
     *
     * @return the relative-order targets, never {@code null}; empty when there is no constraint
     */
    @NotNull
    default Set<Class<? extends Annotation>> after() {
        return Collections.emptySet();
    }

    /**
     * Performs this handler's work against the supplied context.
     * <p>
     * The handler reads the current class through the context and requests a builder to edit it.
     * Requesting a builder does <b>not</b> by itself mark the class as changed — only
     * actually calling a mutator on the returned builder does (see the engine's change-tracking).
     *
     * @param ctx the mediator giving access to the class model and its builder, never {@code null}
     */
    void handle(@NotNull Context ctx);

    /**
     * Runs exactly <b>once</b> per {@link KekropEngine#run(EngineInput)}, after every class in this run's
     * single pass has been read, matched and dispatched to its handlers, and before anything is written
     * back — the one point in a handler's lifecycle with <b>whole-build</b> visibility, for a concern with
     * no per-class shape of its own (facts {@code ENGINE-RUNCOMPLETE-1}
     * to {@code ENGINE-RUNCOMPLETE-9}).
     * <p>
     * Called for <b>every</b> loaded handler, whether or not it matched (or was ever dispatched against)
     * any class this run — the same "declare {@link #handles()}, react feature-agnostically" contract
     * every other SPI member already follows, so a handler whose whole job lives here (a build-wide scan a
     * per-class {@link #handle(Context)} could never assemble on its own) needs no unrelated annotation
     * trigger just to get a turn. Invoked in the <b>same</b> order {@link #handle(Context)} itself runs in
     * — the topologically-sorted {@code after()} chain — so one handler's {@code runComplete} can rely on
     * an earlier handler's {@code runComplete} having already run. This fires exactly <b>once</b>, strictly
     * after the last class of the single pass: no second per-class pass and no recursion (a class entered,
     * created or edited from inside {@code runComplete} is never itself re-walked by the pass or re-offered
     * to {@code handle(Context)}).
     * <p>
     * {@code ctx} is the <b>same</b> run-scoped mediator {@link #handle(Context)} receives, so {@link
     * Context#createClass(String)}, {@link Context#editNeighbor(String)}, {@link
     * Context#registerResource(String, byte[])} and {@link Context#log()} all work exactly as they do
     * during an ordinary dispatch, and anything created/registered/edited here is written back at the SAME
     * end-of-run point as everything else — there is no second write-back pass. There is, however, no
     * "current" class once the pass has finished: {@link Context#currentClass()} / {@link
     * Context#editClass()} are unavailable here (see their own Javadoc — a correct implementation fails
     * fast rather than silently returning a class left over from the pass), and {@link
     * Context#triggeringMethods()} answers empty for the identical reason.
     * <p>
     * The default is a no-op, so every existing {@link Handler} implementation compiles and behaves
     * unchanged — additive, non-breaking, the same growth style {@link #after()} itself already
     * established.
     *
     * @param ctx the run's shared mediator, never {@code null}
     */
    default void runComplete(@NotNull Context ctx) {
        // No-op by default — additive growth (see this method's own Javadoc).
    }
}
