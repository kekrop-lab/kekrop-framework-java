package org.kekrop.engine;

import java.lang.annotation.Annotation;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;

/**
 * A validated, deterministically ordered chain of {@link Handler}s, built eagerly from the discovered
 * handler list before any handler runs.
 * <p>
 * Construction ({@link #of(List, EngineLog)}) enforces the engine's ordering invariants up front:
 * <ul>
 *   <li><b>One annotation maps to exactly one handler.</b> Two handlers returning the same
 *       {@link Handler#handles()} type are a misconfiguration and fail with an {@link EngineException}
 *       before start.</li>
 *   <li><b>Relative order by {@code after()}.</b> The chain is the topological order of the
 *       {@code after()} graph (ENGINE-CHAIN-2), computed with Kahn's algorithm — iterative, a single pass,
 *       no recursion.</li>
 *   <li><b>A cycle aborts before start.</b> If the {@code after()} graph is cyclic the order cannot be
 *       satisfied; construction fails with an {@link EngineException} naming the cyclic members.</li>
 *   <li><b>An unowned {@code after()} target is dropped, not fatal.</b> If {@code after()} names an
 *       annotation no loaded handler owns, the constraint is vacuously satisfied: it is dropped and a
 *       warning is logged via {@link EngineLog}, so a partial feature set keeps working.</li>
 *   <li><b>Deterministic, discovery-order-independent</b> (ENGINE-CHAIN-1, ENGINE-CHAIN-2): ties are broken
 *       by handled-annotation fully-qualified name.</li>
 * </ul>
 * The result is immutable: {@link #handlers()} returns an unmodifiable list.
 */
public final class HandlerChain {

    @NotNull private final List<Handler> handlers;

    /**
     * The fully-qualified names of the annotations the chain owns — one per handler, the key set of
     * the internal owner index. Kept as the authoritative source for the engine's
     * {@link AnnotationScanner}, so the pre-filter is not re-derived from the handler list.
     */
    @NotNull private final Set<String> handledAnnotationNames;

    private HandlerChain(
            @NotNull List<Handler> handlers, @NotNull Set<String> handledAnnotationNames) {
        this.handlers = handlers;
        this.handledAnnotationNames = handledAnnotationNames;
    }

    /**
     * Validates and orders the discovered handlers into a deterministic chain, eagerly and before any
     * handler runs.
     *
     * @param handlers the discovered handlers, never {@code null} (may be empty)
     * @param log      the sink for non-fatal warnings (e.g. a dropped {@code after()} target), never
     *                 {@code null}
     * @return the validated, ordered chain, never {@code null}
     * @throws EngineException      if two handlers claim the same annotation, the {@code after()}
     *                              graph contains a cycle, or a handler violates the SPI by returning
     *                              {@code null} from {@code handles()} or a {@code null} {@code after()}
     *                              target
     * @throws NullPointerException if {@code handlers} or {@code log} is {@code null}
     */
    @NotNull
    public static HandlerChain of(@NotNull List<Handler> handlers, @NotNull EngineLog log) {
        Objects.requireNonNull(handlers, "handlers");
        Objects.requireNonNull(log, "log");

        // 1. Index handlers by the annotation each owns, rejecting a duplicate handles() before any
        //    ordering work: one annotation maps to exactly one handler (architecture invariant).
        Map<String, Handler> ownerByAnnotation = indexByHandledAnnotation(handlers);

        // 2. Build the after()-graph and topologically order it (Kahn, single pass, no recursion),
        //    breaking ties by handled-annotation FQN so the result never depends on discovery
        // order.
        List<Handler> ordered = topologicalOrder(handlers, ownerByAnnotation, log);

        // The owner index's key set is exactly the owned-annotation FQNs; snapshot it immutably so
        // the engine's AnnotationScanner reads the authoritative set rather than re-deriving it.
        Set<String> handledAnnotationNames = Set.copyOf(ownerByAnnotation.keySet());

        return new HandlerChain(Collections.unmodifiableList(ordered), handledAnnotationNames);
    }

    /**
     * Returns the ordered chain: the handlers in the order they must run.
     *
     * @return an unmodifiable list of handlers, never {@code null}
     */
    @NotNull
    public List<Handler> handlers() {
        return handlers;
    }

    /**
     * Returns the fully-qualified names of every annotation the chain owns (one per handler). This is
     * the authoritative source the engine builds its {@link AnnotationScanner} from, so the cheap
     * pre-filter is never re-derived from the handler list.
     *
     * @return an immutable set of handled-annotation FQNs, never {@code null}; empty for an empty chain
     */
    @NotNull
    public Set<String> handledAnnotationNames() {
        return handledAnnotationNames;
    }

    /**
     * Maps each handled annotation's fully-qualified name to its owning handler, failing fast if two
     * handlers claim the same annotation.
     */
    // Deliberate trust-boundary guard: handles() is @NotNull in the SPI, but a handler arrives via
    // ServiceLoader from third-party code, so the guard defends the contract at the boundary.
    @SuppressWarnings("ConstantValue")
    @NotNull
    private static Map<String, Handler> indexByHandledAnnotation(@NotNull List<Handler> handlers) {
        Map<String, Handler> ownerByAnnotation = new HashMap<>();
        for (Handler handler : handlers) {
            // handles() is @NotNull in the SPI, but a handler is a third-party implementation
            // loaded
            // via ServiceLoader (a trust boundary): a contract-breaking null must surface as a
            // clear
            // pre-start failure naming the offending handler, not an opaque NullPointerException.
            Class<? extends Annotation> handled = handler.handles();
            if (handled == null) {
                throw new EngineException(
                        "Handler "
                                + handler.getClass().getName()
                                + " returned null from handles(), but every handler must own exactly one "
                                + "annotation.");
            }
            String annotationFqn = handled.getName();
            Handler previous = ownerByAnnotation.putIfAbsent(annotationFqn, handler);
            if (previous != null) {
                throw new EngineException(
                        "Duplicate handler for annotation "
                                + annotationFqn
                                + ": both "
                                + previous.getClass().getName()
                                + " and "
                                + handler.getClass().getName()
                                + " claim it, but one annotation maps to exactly one handler.");
            }
        }
        return ownerByAnnotation;
    }

    /**
     * Orders the handlers by their {@code after()} edges using Kahn's algorithm with an FQN tie-break,
     * dropping (and warning about) unowned targets and rejecting a cyclic graph.
     */
    @NotNull
    private static List<Handler> topologicalOrder(
            @NotNull List<Handler> handlers,
            @NotNull Map<String, Handler> ownerByAnnotation,
            @NotNull EngineLog log) {
        // Identity-keyed: handlers are compared by reference, not by any equals() they may declare,
        // so two distinct instances never collapse into one graph node.
        Map<Handler, List<Handler>> successors = new IdentityHashMap<>();
        Map<Handler, Integer> indegree = new IdentityHashMap<>();
        for (Handler handler : handlers) {
            successors.put(handler, new ArrayList<>());
            indegree.put(handler, 0);
        }

        // Edge G -> H ("G runs before H") whenever H.after() names an annotation owned by a loaded
        // G.
        for (Handler dependent : handlers) {
            for (Class<? extends Annotation> target : dependent.after()) {
                // after() elements are @NotNull in the SPI, but the handler is third-party (trust
                // boundary): reject a null entry with the offending handler named, not a blind NPE.
                if (target == null) {
                    throw new EngineException(
                            "Handler "
                                    + dependent.getClass().getName()
                                    + " declares a null entry in after(); after() targets must not be null.");
                }
                Handler owner = ownerByAnnotation.get(target.getName());
                if (owner == null) {
                    // Relative-ordering only: a target no handler owns is vacuously satisfied. Drop
                    // the
                    // constraint and warn so a partial feature set keeps working rather than
                    // failing.
                    log.warn(
                            "Handler "
                                    + dependent.getClass().getName()
                                    + " declares after("
                                    + target.getName()
                                    + ") but no loaded handler owns that annotation; "
                                    + "the ordering constraint is dropped.");
                    continue;
                }
                successors.get(owner).add(dependent);
                indegree.merge(dependent, 1, Integer::sum);
            }
        }

        // Kahn: repeatedly emit a node with no unmet predecessor; among the ready set pick the
        // smallest
        // handled-annotation FQN, so the output is stable regardless of input / ServiceLoader
        // order.
        PriorityQueue<Handler> ready =
                new PriorityQueue<>(Comparator.comparing((Handler h) -> h.handles().getName()));
        for (Handler handler : handlers) {
            if (indegree.get(handler) == 0) {
                ready.add(handler);
            }
        }

        List<Handler> ordered = new ArrayList<>(handlers.size());
        Set<Handler> emitted = Collections.newSetFromMap(new IdentityHashMap<>());
        while (!ready.isEmpty()) {
            Handler current = ready.poll();
            ordered.add(current);
            emitted.add(current);
            for (Handler successor : successors.get(current)) {
                if (indegree.merge(successor, -1, Integer::sum) == 0) {
                    ready.add(successor);
                }
            }
        }

        if (ordered.size() != handlers.size()) {
            // Whatever was never emitted still has an unmet predecessor; isolate the true cycle so
            // the message names exactly its members, not handlers merely blocked downstream by it.
            List<String> cyclic = cyclicMembers(handlers, successors, emitted);
            throw new EngineException(
                    "Cycle detected in handler after() ordering among "
                            + cyclic
                            + "; the ordering graph must be acyclic.");
        }

        return ordered;
    }

    /**
     * Extracts the handlers that actually lie on a cycle from the residual (never-emitted) set,
     * naming them by handled-annotation FQN in deterministic (FQN-ascending) order.
     * <p>
     * Every never-emitted handler has an unmet predecessor, so none is a source of the residual
     * subgraph; pruning sinks (handlers with no successor still in the residual) to a fixpoint strips
     * the merely-downstream consumers and leaves exactly the handlers on a cycle. This keeps the
     * diagnostic honest: a handler only blocked by the cycle is not reported as part of it.
     * <p>
     * The members are sorted by handled-annotation FQN — the same tie-break key as the main order — so
     * the diagnostic is stable under input ({@code ServiceLoader}) shuffle, not reported in the
     * arbitrary discovery order.
     */
    @NotNull
    private static List<String> cyclicMembers(
            @NotNull List<Handler> handlers,
            @NotNull Map<Handler, List<Handler>> successors,
            @NotNull Set<Handler> emitted) {
        Set<Handler> residual = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Handler handler : handlers) {
            if (!emitted.contains(handler)) {
                residual.add(handler);
            }
        }
        boolean pruned = true;
        while (pruned) {
            pruned = false;
            for (Iterator<Handler> it = residual.iterator(); it.hasNext(); ) {
                Handler node = it.next();
                boolean hasResidualSuccessor = false;
                for (Handler successor : successors.get(node)) {
                    if (residual.contains(successor)) {
                        hasResidualSuccessor = true;
                        break;
                    }
                }
                if (!hasResidualSuccessor) {
                    it.remove();
                    pruned = true;
                }
            }
        }
        return handlers.stream()
                .filter(residual::contains)
                .map(handler -> handler.handles().getName())
                .sorted()
                .collect(Collectors.toList());
    }
}
