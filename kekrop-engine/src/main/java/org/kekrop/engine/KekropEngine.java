package org.kekrop.engine;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.bytecode.BytecodeException;
import org.kekrop.bytecode.BytecodeMapper;
import org.kekrop.bytecode.WriteOptions;
import org.kekrop.bytecode.write.ConstructorResolver;
import org.kekrop.bytecode.write.ExternalCallResolver;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.method.KekropMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.type.complex.KekropComplexType;

/**
 * The Maven-agnostic core orchestrator: it drives one full build-time pass over a folder of compiled
 * classes — <b>discover</b> handlers, <b>order</b> them into a validated {@link HandlerChain},
 * <b>read</b> each class through {@code kekrop-bytecode}, <b>match</b> the handlers whose annotation the class
 * carries, hand each a {@link Context} in chain order, then <b>write</b> back only what changed.
 * <p>
 * Handler selection goes through the ordered {@link HandlerChain}:
 * the chain is built <b>once</b> at the start of {@link #run(EngineInput)}, before any class file is read
 * or written (ENGINE-RUN-3). A class carrying several handled annotations gets <b>all</b> matching handlers, run in
 * chain order against one shared {@link Context} so their edits accumulate on a single builder. The engine
 * applies the probe-first pre-filter: an {@link AnnotationScanner} (built from the chain's handled-annotation set)
 * decides cheaply, via {@code AnnotationProbe}, whether a class carries any handled annotation, so the full
 * model is built only for the classes it could act on.
 * <p>
 * The {@code ClassWorld} is <b>run-scoped</b>: one world is built per {@link #run(EngineInput)} and
 * every selected class is registered into it as an entry, so the matching handlers run against that shared
 * world rather than a fresh per-class one. The engine does not write inside the per-class loop; after the
 * whole pass it walks {@code ClassWorld.changedEntries()} and writes each changed class
 * back <b>exactly once</b> (write-once-at-end). A selected-but-untouched class is registered but is never
 * among the changed entries, so it is not regenerated. The one later write is a patch of the nesting
 * attributes where the written classes require it ({@code NestCompletion}). A later handler sees an
 * earlier one's edits via {@code currentClass()}; {@code module-info} is not handled.
 * <p>
 * It is stateless across runs and Maven-agnostic — it can run from a plain {@code main()} given an
 * {@link EngineInput}.
 */
public final class KekropEngine {

    private static final String CLASS_SUFFIX = ".class";

    /**
     * Compiler-emitted {@code .class} artifacts that are <b>not</b> a {@link KekropClass}: their names
     * ({@code module-info}, {@code package-info}) contain a hyphen and are not valid qualified names,
     * so {@code KekropClassBuilder} rejects them. {@code module-info} carries the module descriptor and
     * travels the separate {@code readModule}/{@code writeModule} path (out of this slice);
     * {@code package-info} is {@code javac}'s holder for package-level annotations / package javadoc and
     * carries no class to process. Both are excluded from the class walk rather than read and rejected.
     */
    private static final Set<String> NON_CLASS_ARTIFACTS =
            Set.of("module-info" + CLASS_SUFFIX, "package-info" + CLASS_SUFFIX);

    @NotNull private final BytecodeMapper mapper = new BytecodeMapper();

    /**
     * The framework's own build-time log, used by {@link HandlerChain} for non-fatal warnings (e.g. a
     * dropped {@code after()} target) and by the {@link UnhandledTriggerDiagnostic} for the
     * unhandled-trigger WARN. Defaults to the console log; a custom {@link EngineLog} (e.g. the Maven log
     * route, or a capturing log in tests) is injected through {@link #KekropEngine(EngineLog)}.
     */
    @NotNull private final EngineLog log;

    /**
     * Creates an engine logging to the default console {@link EngineLog}.
     */
    public KekropEngine() {
        this(EngineLog.console());
    }

    /**
     * Creates an engine logging through the given {@link EngineLog}. Additive over {@link #KekropEngine()};
     * the build-time log carries both {@link HandlerChain}'s non-fatal warnings and the
     * unhandled-trigger diagnostic's WARN, so injecting a capturing log lets a test observe them.
     *
     * @param log the build-time log to use, never {@code null}
     * @throws NullPointerException if {@code log} is {@code null}
     */
    public KekropEngine(@NotNull EngineLog log) {
        this.log = Objects.requireNonNull(log, "log");
    }

    /**
     * Runs one engine pass over {@code input.classesDir()}.
     * <p>
     * The discovered handlers are first validated and ordered into a {@link HandlerChain} <b>once</b>,
     * before any class file is touched: a duplicate {@code handles()} or an {@code after()} cycle aborts
     * here, leaving the staged classes byte-for-byte untouched (fail-fast). Then, for every {@code .class}
     * file (excluding the non-class artifacts {@code module-info.class} and {@code package-info.class}),
     * the engine first runs the probe-first pre-filter ({@link AnnotationScanner}): a class carrying no
     * handled annotation is skipped without building the model (cheap path). Only a selected class is read
     * into the model and registered into the single run-scoped {@code ClassWorld}, after which the engine
     * selects every handler whose annotation the class carries (in chain order), and runs them against that
     * shared world so their edits accumulate on a single builder per class.
     * <p>
     * A run first removes what a stopped run left of a staged file. Every file it writes goes one way: an
     * output of the engine is named in the generated-output manifest (ENGINE-MANIFEST-4),
     * {@link EngineInput#writeListener()} is told, and the file is replaced in one step.
     * <p>
     * Nothing is written during the pass. Once the whole per-class pass is done, and still before anything is
     * written back, the end-of-run steps follow in this order:
     * <ol>
     *   <li><b>Run-complete phase.</b> {@link Handler#runComplete(Context)} is called exactly once per loaded
     *       handler, in chain order, whether or not that handler matched any class this run (see its own
     *       Javadoc for the full contract).</li>
     *   <li><b>Operational summary</b> through {@link EngineLog}: one elapsed-timing line per handler that
     *       ran, in chain order, then the changed-class run summary.</li>
     *   <li><b>Class write-back.</b> Each changed class is regenerated <b>exactly once</b>; a class no handler
     *       ever called a mutator on (requesting a builder alone does not count) stays byte-for-byte untouched
     *       (the change-tracking invariant). The class is written through
     *       {@link BytecodeMapper#write(KekropClass, WriteOptions)} with the original bytes (a class read from
     *       bytecode has opaque bodies that are copied verbatim), the per-class remap (any opaque body a handler
     *       relocated into a renamed helper this run), the external-call resolver (lowers a call in a
     *       handler-generated body to the right invoke opcode), the constructor resolver
     *       ({@link ClasspathConstructorResolver}, which checks a handler-generated {@code new} expression's
     *       synthesised constructor descriptor against the real target type) and the class-hierarchy resolver
     *       for stack-map generation. All of this happens before anything is emitted.</li>
     *   <li><b>Nest completion.</b> The nests of the created classes, resolved before anything is written, are
     *       completed, and an {@code EnclosingMethod} stops naming a method the write removed. Only the nesting
     *       attributes of the affected class files change, those of a class no handler changed included
     *       (ENGINE-CREATION-3, ENGINE-TRACKING-2).</li>
     *   <li><b>Registered resources.</b> Every non-class resource registered via
     *       {@link Context#registerResource(String, byte[])} is materialized. Each registration was already
     *       collision-checked when it was made, so this step only writes bytes known to be safe to write.</li>
     *   <li><b>Registered build artifacts.</b> Every build-time-only, non-packaged artifact registered via
     *       {@link Context#registerBuildArtifact(String, byte[])} is materialized outside {@code classesDir}
     *       entirely, so it is never swept into the packaged jar and never tracked by the generated-output
     *       manifest (that capability has no on-disk collision to resolve).</li>
     *   <li><b>Generated-output manifest.</b> A created class or a registered resource is named in it before
     *       it is written. Once every step above has succeeded, the run compacts it, so a later run over the
     *       same working directory (a second {@code mvn verify} with no intervening {@code clean}) recognizes
     *       those on-disk paths as this engine's own prior output instead of rejecting them as a foreign
     *       collision (see {@code GeneratedOutputManifest} for the mechanism).</li>
     * </ol>
     *
     * @param input the compiled-output folder plus the handler class loader, never {@code null}
     * @throws EngineException if the handler chain is invalid (duplicate {@code handles()} or a cycle), or
     *                         if removing a stopped run's leftovers, walking the folder, scanning a class for
     *                         annotations, reading a class, regenerating it, writing it back, completing a nest,
     *                         writing a registered resource, writing a registered build artifact, or
     *                         persisting the generated-output manifest fails
     *                         (a hard build-time failure naming the offending class/resource/artifact/stage)
     */
    public void run(@NotNull EngineInput input) {
        Objects.requireNonNull(input, "input");

        // Before anything reads classesDir: what a killed run left of a staged file.
        try {
            FileReplacement.removeLeftovers(input.classesDir());
        } catch (IOException e) {
            throw new EngineException(
                    "failed to remove what a stopped run left in " + input.classesDir(), e);
        }

        // Build (and validate) the ordered chain ONCE up front, before any class file is read or
        // written:
        // a duplicate handles() or an after() cycle must abort the whole pass fail-fast, not
        // midway.
        HandlerChain chain = HandlerChain.of(HandlerLoader.load(input.classLoader()), log);

        // Build the external-call resolver ONCE per run from the run's own class loader. It is a
        // local,
        // not a field: it holds a per-run classMemo, and the engine is stateless across runs (a
        // field would
        // leak one run's memo into the next). Write-back lowers any handler-generated external call
        // through it.
        // One classpath-bytes cache per run serves both resolvers and the hierarchy resolver
        // (ENGINE-CLASSPATH-1/2): a class is read once however many of them ask for it.
        ClasspathBytesCache classpathCache = new ClasspathBytesCache(input.classLoader());
        ExternalCallResolver resolver = new ClasspathExternalCallResolver(classpathCache);

        // Build the constructor resolver ONCE per run the identical way (BYTECODE-CREATION-5
        // split): a local, not a field, for the same per-run-memo reason. This is
        // the ONLY production call site that ever builds a ConstructorResolver, and it is built and
        // passed
        // unconditionally on every run — so the ConstructorResolver.PERMISSIVE default (the inert,
        // "no
        // resolver at all" case ExpressionEmitter#emitNew falls back to) is never actually
        // reachable from a
        // real build; there is no configuration left for it to go silently inert on. Write-back
        // checks every
        // handler-generated `new` expression's synthesised constructor descriptor through it.
        ConstructorResolver constructorResolver = new ClasspathConstructorResolver(classpathCache);

        // Build the probe-first pre-filter once from the chain's authoritative handled-annotation
        // set:
        // a class that carries none of these is skipped before the full model is ever built (cheap
        // path).
        AnnotationScanner scanner = new AnnotationScanner(chain.handledAnnotationNames());

        // Build the unhandled-trigger diagnostic once per run: its trigger-memo and warned-set are
        // per-run by construction, so the WARN dedupes per annotation FQN across the whole pass.
        UnhandledTriggerDiagnostic diagnostic =
                new UnhandledTriggerDiagnostic(
                        chain.handledAnnotationNames(), input.classLoader(), log);

        // Shares the diagnostic's trigger memo, so each annotation type is resolved once per run
        // for both uses.
        UnmodelledMemberCheck unmodelledCheck = new UnmodelledMemberCheck(diagnostic);

        // One run-scoped world for the whole pass: every selected class is registered into it, the
        // matching
        // handlers run against it, and the changed classes are written back ONCE after the pass
        // completes.
        // Passed this engine's own log, so a handler's Context.log() reaches the same sink
        // KekropEngine itself logs this run's summary through. Also passed the run's own class
        // loader
        // , so a neighbor absent from classesDir falls back to the compile classpath instead of
        // failing outright — fallback only, classesDir is still tried first and always wins when it
        // hits.
        ClassWorld world = new ClassWorld(input.classesDir(), log, input.classLoader());
        // Per-run, per-handler timing accumulator. Keyed by handler INSTANCE (IdentityHashMap), so
        // handlers
        // need no equals/hashCode; the class-major loop measures each handler's work in scattered
        // slices and
        // accumulates them here, to be summarised in chain order after the pass.
        Map<Handler, HandlerTiming> timings = new IdentityHashMap<>();
        for (Path classFile : collectClassFiles(input.classesDir())) {
            process(classFile, chain, scanner, diagnostic, unmodelledCheck, world, timings);
        }

        // The run-complete phase: exactly once per run, after the single
        // per-class pass above and before anything is written back, every loaded handler — whether
        // or not
        // it matched a class this run — gets the one call in its lifecycle with whole-build
        // visibility. The
        // cursor is cleared first so a run-complete handler's Context#currentClass()/editClass()
        // fail fast
        // rather than silently returning whichever class the pass happened to process last (see
        // ClassWorld#beginRunComplete's own Javadoc). Chain order, never handler-discovery order —
        // the same
        // order handle() itself already runs in — so one handler's runComplete may rely on an
        // earlier one's
        // having already run. No recursion and no second pass: anything a runComplete
        // implementation creates
        // via Context#createClass/editNeighbor/registerResource joins the SAME world and is written
        // back at
        // the ordinary end-of-run point below, never re-offered to this loop or to handle(Context).
        world.beginRunComplete();
        for (Handler handler : chain.handlers()) {
            handler.runComplete(world);
        }

        emitRunSummary(chain, world, timings);
        // Before the bytecode write, desugar every non-capturing generated `new T(){body}` in a
        // changed
        // class into a named nested satellite (extends/implements T, resolved via the Class-File
        // API) plus a repointed
        // `new Outer$anonN()` call site. The satellites register themselves as born-changed
        // entries, so the
        // write-once-at-end pass below emits them alongside their outer. A capturing body — or a
        // body-carrying
        // `new` the pass does not reach — is a located fail-fast (here, or at the bytecode emitNew
        // guard).
        new AnonymousClassDesugar(input.classLoader()).desugar(world);
        // The nests of the created classes are resolved before anything is written, so a host that
        // cannot be written fails the build early (ENGINE-CREATION-3).
        NestCompletion nests = NestCompletion.plan(input.classesDir(), world);
        OutputWriter output = new OutputWriter(input.classesDir(), world, input.writeListener());
        writeBack(world, output, resolver, constructorResolver, classpathCache);
        nests.apply(world, output);
        writeResources(world, output);
        // Materialize every build-time-only artifact a handler registered
        // via Context#registerBuildArtifact, outside classesDir entirely — never packaged, and
        // never
        // tracked by the generated-output manifest below (that manifest exists only to resolve a
        // classesDir on-disk collision, and this capability has none to resolve: see
        // ClassWorld#registerBuildArtifact's own javadoc).
        writeBuildArtifacts(world, output);
        // Persist this run's own createClass()/registerResource() successes to the generated-output
        // manifest, ONLY after every write step above has already succeeded, so a future run over
        // this same working directory recognizes those exact paths as this engine's own prior
        // output rather than rejecting them as a foreign on-disk collision.
        world.persistGeneratedOutputManifest();
    }

    /**
     * Emits the run's operational summary through {@link EngineLog#info(String)}: one line per handler that
     * ran at least once — in {@link HandlerChain#handlers() chain order}, NOT the accumulator's iteration
     * order — followed by the changed-class run summary, and then, only when at least one neighbor was
     * loaded on demand — from {@code classesDir} or the compile-classpath fallback alike
     * ({@link ClassWorld#neighborsLoaded()} {@code > 0}) — the additive {@code "stitched N neighbor(s)"}
     * line (see {@link ClassWorld#neighborsLoaded()} for what it counts). Handlers that never ran are skipped. Timings are aggregated per
     * handler (the loop is class-major, so a handler's work is scattered across the pass); elapsed nanos are
     * reported in whole milliseconds ({@code / 1_000_000}).
     */
    private void emitRunSummary(
            @NotNull HandlerChain chain,
            @NotNull ClassWorld world,
            @NotNull Map<Handler, HandlerTiming> timings) {
        for (Handler handler : chain.handlers()) {
            HandlerTiming timing = timings.get(handler);
            if (timing == null) {
                // This handler never matched a class this run: skip it (only handlers that ran are
                // listed).
                continue;
            }
            log.info(
                    "handler "
                            + handler.getClass().getName()
                            + ": "
                            + timing.classCount
                            + " class(es) in "
                            + (timing.elapsedNanos / 1_000_000)
                            + " ms");
        }
        log.info(
                "pass complete: "
                        + world.changedEntries().size()
                        + " of "
                        + world.size()
                        + " class(es) changed");

        // Additive neighbor-load report: how many neighbors were read from disk on demand this
        // pass. Emitted
        // ONLY when at least one was loaded, so the common, no-neighbor path stays quiet.
        int neighborsLoaded = world.neighborsLoaded();
        if (neighborsLoaded > 0) {
            log.info("stitched " + neighborsLoaded + " neighbor(s)");
        }
    }

    /**
     * Collects every regular {@code .class} file under {@code classesDir}, excluding the non-class
     * artifacts {@code module-info.class} and {@code package-info.class} (see
     * {@link #NON_CLASS_ARTIFACTS}). Walking is wrapped here so an IO failure surfaces as a located
     * {@link EngineException} rather than a bare {@link IOException}.
     */
    @NotNull
    private static List<Path> collectClassFiles(@NotNull Path classesDir) {
        try (Stream<Path> files = Files.walk(classesDir)) {
            return files.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(CLASS_SUFFIX))
                    .filter(path -> !NON_CLASS_ARTIFACTS.contains(path.getFileName().toString()))
                    .toList();
        } catch (IOException e) {
            throw new EngineException("failed to walk classes directory " + classesDir, e);
        }
    }

    /**
     * Pre-filters, reads, matches, hands off, and (if changed) writes back one class file. The probe-first
     * pre-filter ({@link AnnotationScanner}) runs first: a class carrying no handled annotation is skipped
     * before the full model is built. For a selected class, every handler in the chain whose annotation the
     * class carries is run, in chain order, against one shared {@link Context} so their edits accumulate on
     * a single builder.
     * <p>
     * The probe is a <b>conservative</b> pre-filter: it scans annotations at all declaration sites
     * (class/field/method/parameter/record-component), wider than the class-level
     * {@link #matchingHandlers matching}. A class can therefore pass the probe (a handled annotation on a
     * member) yet match no handler at class level — so the {@code matching.isEmpty()} check below is kept,
     * not redundant. Each stage that can fail is wrapped into an {@link EngineException} naming the offending
     * class and the stage.
     * <p>
     * Right after the scan, and before the selection decision, the {@link UnmodelledMemberCheck} fails the run
     * on a trigger annotation placed on a concrete member of an interface, an enum or an annotation type.
     * <p>
     * On the cheap-path early-exit (the class carries no <i>handled</i> annotation), and <b>only</b> there,
     * the {@link UnhandledTriggerDiagnostic} inspects the harvested annotation names: a present-but-unhandled
     * {@code @KekropTrigger}-marked annotation surfaces as one WARN. The {@code matching.isEmpty()} exit is
     * NOT a diagnostic site — a handler for that annotation exists, so there is nothing to warn about.
     */
    private void process(
            @NotNull Path classFile,
            @NotNull HandlerChain chain,
            @NotNull AnnotationScanner scanner,
            @NotNull UnhandledTriggerDiagnostic diagnostic,
            @NotNull UnmodelledMemberCheck unmodelledCheck,
            @NotNull ClassWorld world,
            @NotNull Map<Handler, HandlerTiming> timings) {
        byte[] originalBytes = readBytes(classFile);

        // Probe-first cheap path: scan the class for its annotation names ONCE, then decide
        // selection by
        // intersection. The probe never decodes an instruction stream, so a class with an invalid
        // opcode in a
        // method body survives the scan and is cheaply skipped — the intended optimization. It does
        // parse each
        // method with its body, so a structurally corrupt body fails the scan (ENGINE-PREFILTER-7).
        Set<String> present;
        try {
            present = scanner.annotationNames(originalBytes);
        } catch (BytecodeException e) {
            // Malformed (bad constant pool / unsupported version / corrupt method body): same
            // fail-fast as
            // read, surfaced at the scan stage as a located build-time failure naming the offender.
            throw new EngineException("failed to scan class " + classFile + " for annotations", e);
        }
        // Before the selection decision, so it covers every scanned class whether or not a handler
        // selects it
        // (ENGINE-UNMODELLED-2): a trigger on a member the model does not represent would be
        // dropped silently.
        try {
            unmodelledCheck.check(present, originalBytes, classFile);
        } catch (BytecodeException e) {
            throw new EngineException("failed to scan class " + classFile + " for annotations", e);
        }
        if (!scanner.carriesHandledAnnotation(present)) {
            // No handled annotation: skip WITHOUT building the model, but first let the diagnostic
            // flag a
            // present-but-unhandled trigger annotation (the only site it fires from — a forgotten
            // handler).
            diagnostic.inspect(present, classFile);
            return;
        }

        KekropClass<?> model;
        try {
            model = mapper.read(originalBytes);
        } catch (BytecodeException e) {
            throw new EngineException("failed to read class " + classFile + " into the model", e);
        }

        List<Handler> matching = matchingHandlers(model, chain);
        if (matching.isEmpty()) {
            // No loaded handler owns any annotation on this class: it is a no-op, not even
            // registered.
            return;
        }

        // Register the selected class into the run-scoped world and position the cursor on it;
        // every matching
        // handler then runs against that SAME world, so the builder editClass() hands out
        // accumulates each
        // handler's edits in chain order. Nothing is written here — write-back is one pass at the
        // end.
        world.enter(model, originalBytes, classFile);
        for (Handler handler : matching) {
            // Hand this (class, handler) pair its member triggers BEFORE the handler runs: the
            // entered
            // (original) model's declared methods carrying THIS handler's annotation, paired with
            // the matched
            // annotation instance. Computed here (the engine is the single owner of the
            // annotation-name match,
            // the same match the dispatch decision used) and passed to the world verbatim;
            // ClassWorld does no
            // matching of its own. A class-level-only trigger yields an empty list.
            world.beginDispatch(triggeringMethods(model, handler));

            // Bracket only the handler's own work with nanoTime and accumulate per handler
            // instance; the
            // class-major loop scatters a handler's invocations across the pass, so the per-run
            // total is the
            // sum of these slices plus a +1 to the class count for each class it ran against.
            long start = System.nanoTime();
            handler.handle(world);
            long elapsed = System.nanoTime() - start;
            HandlerTiming timing = timings.computeIfAbsent(handler, h -> new HandlerTiming());
            timing.elapsedNanos += elapsed;
            timing.classCount++;
        }
    }

    /**
     * Assembles the {@link WriteOptions} of one class write. The class-hierarchy resolver is carried on every
     * write, for a created class and a re-emitted one alike (ENGINE-HIERARCHY-5); it names the class being
     * written in an unresolvable-type failure.
     */
    @NotNull
    static WriteOptions writeOptions(
            @NotNull ClassWorld world,
            @NotNull ClassWorld.Entry entry,
            @NotNull KekropClass<?> model,
            @NotNull ExternalCallResolver resolver,
            @NotNull ConstructorResolver constructorResolver,
            @NotNull ClasspathBytesCache classpathCache) {
        return WriteOptions.ofOriginalBytes(entry.originalBytes())
                .withOpaqueSourceRemap(entry.opaqueSourceRemap())
                .withExternalCallResolver(resolver)
                .withConstructorResolver(constructorResolver)
                .withHierarchyResolver(
                        new EngineClassHierarchyResolver(world, classpathCache, model.getQName()));
    }

    /**
     * Writes back every changed class once, after the whole pass. Walks {@code ClassWorld.changedEntries()}
     * (the classes whose builder was actually mutated, or born changed, in registration order) and, for
     * each, regenerates the class
     * through the {@code write(model, originalBytes, opaqueSourceRemap, resolver, constructorResolver)}
     * overload — a class read from bytecode carries an opaque constructor body that
     * must be copied verbatim from its original bytes, the {@code opaqueSourceRemap} relocates any opaque
     * body moved into a renamed helper this run ({@link Context#relocateBodyToHelper}), the resolver
     * lowers any external call in a handler-generated body to the correct invoke opcode, and the
     * constructor resolver checks any handler-generated {@code new} expression's synthesised constructor
     * descriptor against the real target type  — then overwrites its
     * source file. A selected-but-untouched class is absent from {@code changedEntries()}, so it is never
     * rewritten.
     * <p>
     * The remap comes from {@link ClassWorld.Entry#opaqueSourceRemap()}: an entry that had no body relocated
     * carries an <b>empty</b> map, which makes this overload behave exactly like the prior
     * {@code write(model, WriteOptions)} path without a resolver (each opaque body copied under its own name).
     * <p>
     * A <b>created</b> entry (a brand-new class made through {@link Context#createClass(String)}) carries no
     * original bytes, so {@link ClassWorld.Entry#originalBytes()} returns {@code null} and the {@code @Nullable}
     * write overload emits it with no opaque body to copy. Its target may sit under a package folder that does
     * not exist yet; the write creates the parent folder.
     *
     * @param world               the run-scoped world accumulated over the pass, never {@code null}
     * @param resolver            the per-run external-call resolver, never {@code null}
     * @param constructorResolver the per-run constructor resolver, never {@code null}
     * @throws EngineException if regenerating a changed class fails (naming the offending class)
     */
    private void writeBack(
            @NotNull ClassWorld world,
            @NotNull OutputWriter output,
            @NotNull ExternalCallResolver resolver,
            @NotNull ConstructorResolver constructorResolver,
            @NotNull ClasspathBytesCache classpathCache) {
        for (ClassWorld.Entry entry : world.changedEntries()) {
            byte[] regenerated;
            try {
                KekropClass<?> model = entry.result();
                WriteOptions options =
                        writeOptions(
                                world, entry, model, resolver, constructorResolver, classpathCache);
                regenerated = mapper.write(model, options);
            } catch (BytecodeException e) {
                throw new EngineException(
                        "failed to regenerate changed class " + entry.result().getQName(), e);
            }
            // entry.source() is @Nullable only for a read-only, classpath-resolved entry, and
            // such an entry can never become "changed" (ClassWorld.Entry.edit() fails fast before
            // ever
            // creating a builder), so it never reaches changedEntries() and this loop never
            // actually sees a
            // null source; requireNonNull documents that invariant rather than silently risking an
            // NPE.
            writeBytes(
                    output,
                    Objects.requireNonNull(
                            entry.source(),
                            "a changed entry always carries a non-null write-back source"),
                    regenerated);
        }
    }

    /**
     * Materializes every resource a handler registered this run ({@link Context#registerResource}), in
     * registration order, at the same end-of-run point {@link #writeBack} writes back every changed
     * class. Called after {@link #writeBack} unconditionally; by the time either is reached, every
     * registration this run's handlers made has already been validated (collision-checked) at the point
     * of the call, so this step itself never fails on a duplicate path or an on-disk collision — it only
     * writes bytes already known to be safe to write ({@link ClassWorld#registerResource} is where those
     * checks actually run).
     *
     * @param world the run-scoped world accumulated over the pass, never {@code null}
     * @throws EngineException if writing a registered resource to disk fails (naming the offending path)
     */
    private void writeResources(@NotNull ClassWorld world, @NotNull OutputWriter output) {
        for (Map.Entry<Path, byte[]> resource : world.registeredResources().entrySet()) {
            writeBytes(output, resource.getKey(), resource.getValue());
        }
    }

    /**
     * Materializes every build-time-only artifact a handler registered this run
     * ({@link Context#registerBuildArtifact}), in registration order, at the same end-of-run point
     * {@link #writeBack}/{@link #writeResources} write back every changed class/registered resource
     * Reuses {@link #writeBytes} unchanged — a build artifact's write target
     * sits outside {@code classesDir} but is otherwise an ordinary path that may need its parent
     * directories created first, the identical shape a brand-new {@link Context#createClass(String)} path
     * already needs.
     *
     * @param world the run-scoped world accumulated over the pass, never {@code null}
     * @throws EngineException if writing a registered build artifact to disk fails (naming the offending
     *                         path)
     */
    private void writeBuildArtifacts(@NotNull ClassWorld world, @NotNull OutputWriter output) {
        for (Map.Entry<Path, byte[]> artifact : world.registeredBuildArtifacts().entrySet()) {
            writeBytes(output, artifact.getKey(), artifact.getValue());
        }
    }

    /**
     * Selects, in chain order, every handler whose owned annotation name is present at a scanned
     * annotation site of the class. Two sites are scanned: the <b>class</b> itself
     * ({@link KekropClass#getAnnotationMap()}) and every <b>declared plain method</b>
     * ({@link KekropMethod#getAnnotationMap()}), so a handler still fires when its annotation sits on a
     * plain method rather than the class. {@link KekropClass#getDeclaredMethods()} returns plain methods
     * only, so all other sites remain out of scope: constructors and static/instance initializers (which
     * live in separate model lists, not among the declared plain methods), plus fields, method parameters,
     * and record components. The chain is already deterministically ordered, so preserving its order here
     * yields the run order; a class carrying two handled annotations matches two handlers and both are
     * returned.
     *
     * @return the matching handlers in chain order, never {@code null}; empty when neither the class nor
     *         any of its methods carries a handled annotation
     */
    @NotNull
    private static List<Handler> matchingHandlers(
            @NotNull KekropClass<?> model, @NotNull HandlerChain chain) {
        // Match by annotation NAME only: the engine never classloads the user's annotation, it
        // reads its
        // type name through the Class-File API (architecture invariant). Collect the present names
        // once — from the
        // class-level map AND from every declared method's map — so the per-handler check is a set
        // lookup
        // rather than a nested scan. There is deliberately no early return on an empty class-level
        // map: a
        // class with no class-level annotation but a handled annotation on a method must still
        // match.
        Set<String> presentAnnotations = new HashSet<>();
        collectAnnotationNames(model.getAnnotationMap(), presentAnnotations);
        for (KekropMethod method : model.getDeclaredMethods()) {
            collectAnnotationNames(method.getAnnotationMap(), presentAnnotations);
        }
        List<Handler> matching = new ArrayList<>();
        for (Handler handler : chain.handlers()) {
            if (presentAnnotations.contains(handler.handles().getName())) {
                matching.add(handler);
            }
        }
        return matching;
    }

    /**
     * Adds every annotation type name from {@code annotations} into {@code into}, matching purely by name
     * (the engine never classloads the user's annotation).
     */
    private static void collectAnnotationNames(
            @NotNull ReadOnlyKekropAnnotationMap annotations, @NotNull Set<String> into) {
        for (KekropComplexType annotationType : annotations.keySet()) {
            into.add(annotationType.getName());
        }
    }

    /**
     * Computes the member triggers for one (class, handler) pair: the entered model's declared plain
     * methods that carry {@code handler}'s annotation, each paired with the matched {@link KekropAnnotation}
     * instance on it, in declaration order. This is the member-level companion to {@link #matchingHandlers}:
     * it uses the <b>same</b> annotation-name match (by {@code handler.handles().getName()}, never
     * classloading the user's annotation), so the trigger set the handler sees cannot drift from the
     * dispatch decision that selected the handler.
     * <p>
     * The triggers come from the entered (original) {@code model} — the model dispatch matched on — not the
     * accumulated builder snapshot; a plain method's identity (name + params) still lets a handler locate it
     * inside {@link Context#editClass()}. Non-plain declared members are skipped: {@code getDeclaredMethods()}
     * is plain-methods-only by the contract, and {@link MethodTrigger#method()} is a
     * {@link KekropPlainMethod}, so the {@code instanceof} guard is a defensive narrowing, not a filter that
     * is expected to drop anything today. The list is empty for a class-level-only trigger.
     *
     * @return the triggering methods paired with their matched annotation, in declaration order, never
     *         {@code null}
     */
    @NotNull
    private static List<MethodTrigger> triggeringMethods(
            @NotNull KekropClass<?> model, @NotNull Handler handler) {
        String handledName = handler.handles().getName();
        List<MethodTrigger> triggers = new ArrayList<>();
        for (KekropMethod method : model.getDeclaredMethods()) {
            if (!(method instanceof KekropPlainMethod plainMethod)) {
                continue;
            }
            KekropAnnotation annotation =
                    findAnnotationByName(plainMethod.getAnnotationMap(), handledName);
            if (annotation != null) {
                triggers.add(new MethodTrigger(plainMethod, annotation));
            }
        }
        return triggers;
    }

    /**
     * Returns the annotation instance in {@code annotations} whose type name equals {@code annotationName},
     * or {@code null} when absent. Matching is by name only — the engine reads the annotation type name
     * through the Class-File API and never classloads the user's annotation — exactly as {@link #collectAnnotationNames}.
     */
    @Nullable
    private static KekropAnnotation findAnnotationByName(
            @NotNull ReadOnlyKekropAnnotationMap annotations, @NotNull String annotationName) {
        for (KekropComplexType annotationType : annotations.keySet()) {
            if (annotationType.getName().equals(annotationName)) {
                return annotations.get(annotationType);
            }
        }
        return null;
    }

    private static byte @NotNull [] readBytes(@NotNull Path classFile) {
        try {
            return Files.readAllBytes(classFile);
        } catch (IOException e) {
            throw new EngineException("failed to read class file " + classFile, e);
        }
    }

    private static void writeBytes(
            @NotNull OutputWriter output, @NotNull Path file, byte @NotNull [] bytes) {
        try {
            output.write(file, bytes);
        } catch (IOException e) {
            throw new EngineException("failed to write regenerated class file " + file, e);
        }
    }

    /**
     * A per-run, per-handler timing accumulator: the total nanos spent inside a handler's
     * {@link Handler#handle(Context)} and the number of classes it ran against. Mutable and
     * engine-internal; instances live in an {@link IdentityHashMap} keyed by handler instance, so a
     * handler needs no {@code equals}/{@code hashCode}. The class-major loop scatters one handler's
     * invocations across the pass, so these fields are summed slice by slice and reported once at the end.
     */
    private static final class HandlerTiming {

        private long elapsedNanos;

        private int classCount;
    }
}
