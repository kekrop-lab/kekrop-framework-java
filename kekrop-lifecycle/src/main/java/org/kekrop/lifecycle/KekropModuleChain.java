package org.kekrop.lifecycle;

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
import org.kekrop.logger.KekropLogger;

/**
 * A validated, deterministically ordered chain of {@link KekropModule}s, built eagerly from the
 * discovered module list before any module is initialized (LIFECYCLE-ORDERING-3). Construction
 * ({@link #of(List)}) fails with a {@link KekropLifecycleException} for a duplicate
 * module class (LIFECYCLE-ORDERING-1), a cycle in the {@code after()} graph (LIFECYCLE-ORDERING-4) and a
 * module breaking the SPI with a null {@code id()} or {@code after()} (LIFECYCLE-ORDERING-7); an
 * {@code after()} target owned by no module is dropped with a warning (LIFECYCLE-ORDERING-5), and a
 * run-first module is placed before every other one (LIFECYCLE-ORDERING-8).
 * <p>
 * The result is immutable: {@link #modules()} returns an unmodifiable list.
 */
public final class KekropModuleChain {

    private static final KekropLogger LOG = KekropLogger.getLogger(KekropModuleChain.class);

    @NotNull private final List<KekropModule> modules;

    private KekropModuleChain(@NotNull List<KekropModule> modules) {
        this.modules = modules;
    }

    /**
     * Validates and orders the discovered modules into a deterministic chain, eagerly and before any
     * module is initialized. Ties between modules with no ordering constraint between them are broken by
     * concrete class name, so the result never depends on the order of {@code modules}. An
     * {@code after()} target owned by no module does not fail the call: it is dropped and logged as a
     * warning.
     *
     * @param modules the discovered modules, never {@code null} (may be empty)
     * @return the validated, ordered chain, never {@code null}
     * @throws KekropLifecycleException if two discovered instances share the same concrete class, if the
     *                                   {@code after()} graph contains a cycle, or if a module breaks the
     *                                   SPI by returning {@code null} from {@link KekropModule#id()} or
     *                                   {@link KekropModule#after()}, or by naming a {@code null} target in
     *                                   {@code after()} (LIFECYCLE-ORDERING-7, LIFECYCLE-ORDERING-14)
     * @throws NullPointerException     if {@code modules} is {@code null}
     */
    @NotNull
    public static KekropModuleChain of(@NotNull List<KekropModule> modules) {
        Objects.requireNonNull(modules, "modules");

        // 1. Index modules by the concrete class each is, rejecting a duplicate before any ordering
        //    work: after() addresses a module by class, so that address must be unambiguous.
        Map<Class<?>, KekropModule> ownerByClass = indexByConcreteClass(modules);

        // 2. Build the after()-graph and topologically order it (Kahn, single pass, no recursion),
        //    breaking ties by concrete class name so the result never depends on discovery order.
        List<KekropModule> ordered = topologicalOrder(modules, ownerByClass);

        return new KekropModuleChain(Collections.unmodifiableList(ordered));
    }

    /**
     * Returns the ordered chain: the modules in the order they must be initialized.
     *
     * @return an unmodifiable list of modules, never {@code null}
     */
    @NotNull
    public List<KekropModule> modules() {
        return modules;
    }

    /**
     * Maps each discovered module's own concrete class to itself, failing fast if two discovered
     * instances share the same class. Also validates {@code id()} eagerly for every module here — even
     * though the map key is the class, not the id — so a module violating that {@code @NotNull} SPI
     * contract fails before any ordering work, exactly like the duplicate-class and cycle checks,
     * rather than only when some other error message happens to need the id.
     */
    @NotNull
    private static Map<Class<?>, KekropModule> indexByConcreteClass(
            @NotNull List<KekropModule> modules) {
        Map<Class<?>, KekropModule> ownerByClass = new HashMap<>();
        for (KekropModule module : modules) {
            idOf(module);
            Class<? extends KekropModule> concreteClass = module.getClass();
            KekropModule previous = ownerByClass.putIfAbsent(concreteClass, module);
            if (previous != null) {
                throw new KekropLifecycleException(
                        "Duplicate module class "
                                + concreteClass.getName()
                                + ": two discovered "
                                + "instances of it exist ('"
                                + idOf(previous)
                                + "' and '"
                                + idOf(module)
                                + "'), but after() addresses a module unambiguously by class.");
            }
        }
        return ownerByClass;
    }

    /**
     * Orders the modules by their {@code after()} edges using Kahn's algorithm with a class-name
     * tie-break, dropping (and warning about) unowned targets and rejecting a cyclic graph.
     */
    @NotNull
    private static List<KekropModule> topologicalOrder(
            @NotNull List<KekropModule> modules,
            @NotNull Map<Class<?>, KekropModule> ownerByClass) {
        // Identity-keyed: modules are compared by reference, not by any equals() they may declare,
        // so
        // two distinct instances never collapse into one graph node.
        Map<KekropModule, List<KekropModule>> successors = new IdentityHashMap<>();
        Map<KekropModule, Integer> indegree = new IdentityHashMap<>();
        for (KekropModule module : modules) {
            successors.put(module, new ArrayList<>());
            indegree.put(module, 0);
        }

        // Edge G -> H ("G initializes before H") whenever H.after() names the class of a discovered
        // G.
        for (KekropModule dependent : modules) {
            for (Class<? extends KekropModule> target : after(dependent)) {
                // after() elements are @NotNull in the SPI, but the module is third-party (trust
                // boundary, arrives via ServiceLoader): reject a null entry with the offending
                // module
                // named, not a blind NPE.
                if (target == null) {
                    throw new KekropLifecycleException(
                            "Module '"
                                    + idOf(dependent)
                                    + "' ("
                                    + dependent.getClass().getName()
                                    + ") declares a null entry in after(); "
                                    + "after() targets must not be null.");
                }
                KekropModule owner = ownerByClass.get(target);
                if (owner == null) {
                    // Relative-ordering only: a target discovered by no module is vacuously
                    // satisfied.
                    // Drop the constraint and warn so a valid, partial configuration keeps working.
                    LOG.warn(
                            "Module '"
                                    + idOf(dependent)
                                    + "' ("
                                    + dependent.getClass().getName()
                                    + ") declares after("
                                    + target.getName()
                                    + ") but no discovered module is "
                                    + "that class; the ordering constraint is dropped.");
                    continue;
                }
                successors.get(owner).add(dependent);
                indegree.merge(dependent, 1, Integer::sum);
            }
        }

        // A run-first module gets a synthetic edge to every non-run-first module, added to the same
        // graph
        // (LIFECYCLE-ORDERING-11).
        addRunFirstEdges(modules, successors, indegree);

        // Kahn: repeatedly emit a node with no unmet predecessor; among the ready set pick the
        // smallest
        // concrete class name, so the output is stable regardless of input / ServiceLoader order.
        PriorityQueue<KekropModule> ready =
                new PriorityQueue<>(
                        Comparator.comparing((KekropModule m) -> m.getClass().getName()));
        for (KekropModule module : modules) {
            if (indegree.get(module) == 0) {
                ready.add(module);
            }
        }

        List<KekropModule> ordered = new ArrayList<>(modules.size());
        Set<KekropModule> emitted = Collections.newSetFromMap(new IdentityHashMap<>());
        while (!ready.isEmpty()) {
            KekropModule current = ready.poll();
            ordered.add(current);
            emitted.add(current);
            for (KekropModule successor : successors.get(current)) {
                if (indegree.merge(successor, -1, Integer::sum) == 0) {
                    ready.add(successor);
                }
            }
        }

        if (ordered.size() != modules.size()) {
            // Whatever was never emitted still has an unmet predecessor; isolate the true cycle so
            // the
            // message names exactly its members, not modules merely blocked downstream by it.
            List<String> cyclic = cyclicMembers(modules, successors, emitted);
            throw new KekropLifecycleException(
                    "Cycle detected in module after() ordering among "
                            + cyclic
                            + "; the ordering graph must be acyclic.");
        }

        return ordered;
    }

    /**
     * Adds a synthetic edge from every run-first module ({@link KekropModule#first()}) to every module
     * that is not itself run-first, into the same maps the explicit {@code after()} edges built, so a
     * contradiction surfaces as an ordinary cycle (LIFECYCLE-ORDERING-11). No edge is added between two
     * run-first modules, and an edge already present is never duplicated.
     */
    private static void addRunFirstEdges(
            @NotNull List<KekropModule> modules,
            @NotNull Map<KekropModule, List<KekropModule>> successors,
            @NotNull Map<KekropModule, Integer> indegree) {
        for (KekropModule candidateFirst : modules) {
            if (!candidateFirst.first()) {
                continue;
            }
            List<KekropModule> firstSuccessors = successors.get(candidateFirst);
            for (KekropModule other : modules) {
                if (other == candidateFirst
                        || other.first()
                        || containsIdentity(firstSuccessors, other)) {
                    continue;
                }
                firstSuccessors.add(other);
                indegree.merge(other, 1, Integer::sum);
            }
        }
    }

    /**
     * Reference-identity membership check ({@code ==}, never {@code equals}) — {@code successors}'
     * per-module edge lists are keyed the same way the {@link IdentityHashMap}s that hold them are, so
     * membership must be checked the same way too.
     */
    private static boolean containsIdentity(
            @NotNull List<KekropModule> list, @NotNull KekropModule module) {
        for (KekropModule candidate : list) {
            if (candidate == module) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns {@code module.after()}, guarding the {@code @NotNull} SPI contract at the trust boundary:
     * {@code module} arrives via {@code ServiceLoader} from third-party code, so a contract-breaking
     * {@code null} must surface as a clear pre-start failure naming the offending module, not an opaque
     * {@link NullPointerException}.
     */
    // Deliberate trust-boundary guard: after() is @NotNull in the SPI (defaulted to an empty set),
    // but a
    // module arrives via ServiceLoader from third-party code, so the guard defends the contract
    // here.
    @SuppressWarnings("ConstantValue")
    @NotNull
    private static Set<Class<? extends KekropModule>> after(@NotNull KekropModule module) {
        Set<Class<? extends KekropModule>> after = module.after();
        if (after == null) {
            throw new KekropLifecycleException(
                    "Module "
                            + module.getClass().getName()
                            + " returned null from after(), but after() must never be null (empty when there is "
                            + "no ordering constraint).");
        }
        return after;
    }

    /**
     * Returns {@code module.id()}, guarding the {@code @NotNull} SPI contract at the same trust
     * boundary as {@link #after(KekropModule)}, so a message-building call site never renders the
     * literal string {@code "null"} for a module that violates its own contract.
     *
     * @throws KekropLifecycleException if {@code module.id()} returns {@code null}
     */
    @SuppressWarnings("ConstantValue")
    @NotNull
    static String idOf(@NotNull KekropModule module) {
        String id = module.id();
        if (id == null) {
            throw new KekropLifecycleException(
                    "Module "
                            + module.getClass().getName()
                            + " returned null from id(), but id() must "
                            + "never be null.");
        }
        return id;
    }

    /**
     * Extracts the modules that actually lie on a cycle from the residual (never-emitted) set, naming
     * them by concrete class name in deterministic (name-ascending) order.
     * <p>
     * Every never-emitted module has an unmet predecessor, so none is a source of the residual subgraph;
     * pruning sinks (modules with no successor still in the residual) to a fixpoint strips the merely
     * downstream consumers and leaves exactly the modules on a cycle. This keeps the diagnostic honest:
     * a module only blocked by the cycle is not reported as part of it.
     * <p>
     * The members are sorted by concrete class name — the same tie-break key as the main order — so the
     * diagnostic is stable under input ({@code ServiceLoader}) shuffle, not reported in the arbitrary
     * discovery order.
     */
    @NotNull
    private static List<String> cyclicMembers(
            @NotNull List<KekropModule> modules,
            @NotNull Map<KekropModule, List<KekropModule>> successors,
            @NotNull Set<KekropModule> emitted) {
        Set<KekropModule> residual = Collections.newSetFromMap(new IdentityHashMap<>());
        for (KekropModule module : modules) {
            if (!emitted.contains(module)) {
                residual.add(module);
            }
        }
        boolean pruned = true;
        while (pruned) {
            pruned = false;
            for (Iterator<KekropModule> it = residual.iterator(); it.hasNext(); ) {
                KekropModule node = it.next();
                boolean hasResidualSuccessor = false;
                for (KekropModule successor : successors.get(node)) {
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
        return modules.stream()
                .filter(residual::contains)
                .map(module -> module.getClass().getName())
                .sorted()
                .collect(Collectors.toList());
    }
}
