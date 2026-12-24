package org.kekrop.engine;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.net.URLConnection;
import java.nio.file.FileSystemNotFoundException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.bytecode.BytecodeException;
import org.kekrop.bytecode.BytecodeMapper;
import org.kekrop.bytecode.type.TypeMapper;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.KekropClassBuilder;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.method.KekropMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.type.KekropType;

/**
 * The {@link Context} implementation handed to a handler, as a single <b>run-scoped</b> world.
 * <p>
 * One {@code ClassWorld} exists per {@link KekropEngine#run(EngineInput)}: it holds an
 * insertion-ordered {@code qualifiedName -> Entry} map plus a "current class" cursor. As each selected
 * class is processed the engine {@link #enter(KekropClass, byte[], Path) enters} it — registering its
 * {@link Entry} and positioning the cursor on it — then runs that class's matching handlers against this
 * same world. So a handler's {@link #currentClass()} / {@link #editClass()} act on whatever the cursor
 * currently points at.
 * <p>
 * The load-bearing rule it enforces is the engine's <b>change-tracking</b> invariant: a class counts as
 * changed <i>iff its builder was actually mutated</i> (a {@link #createClass(String)}-created class is
 * born-changed). Requesting a builder via {@link #editClass()} alone — a handler that looks and
 * declines — marks nothing; only calling a mutator on it does, via {@link Entry#changed()} reading the
 * builder's own {@code isMutated()}. Merely reading the model via {@link #currentClass()} never marks it
 * changed either, so an untouched class is never written back. {@link #changedEntries()} exposes exactly
 * the changed entries, in registration order, so the engine writes each changed class back <b>exactly
 * once</b> after the whole pass.
 * <p>
 * {@link #currentClass()} returns the cursor entry's <b>accumulated</b> state: once a builder
 * exists for the entry it returns {@code builder.build()} (a fresh snapshot of the in-progress edits),
 * otherwise the untouched original model. So a later handler reading {@code currentClass()} sees an
 * earlier handler's additions on the same class. This read stays pure — it never creates a builder and
 * never marks the class changed (only an actual mutator call on the builder {@link #editClass()} returns
 * does — {@link #editClass()} itself does not), and {@code build()} is non-destructive
 * and idempotent, so reading on every call is safe. The public {@link Context} surface is unchanged;
 * {@link Entry} and {@link #changedEntries()} are engine-internal — they are not part of the
 * handler-facing {@link Context} contract.
 */
final class ClassWorld implements Context {

    private static final String CLASS_SUFFIX = ".class";

    /**
     * The registered classes keyed by qualified name. A {@link LinkedHashMap} so iteration follows
     * registration order, which is the order changed classes are written back in.
     */
    @NotNull private final Map<String, Entry> entries = new LinkedHashMap<>();

    /**
     * The non-class resources registered this run ({@link #registerResource}), keyed by the <b>resolved,
     * normalized</b> write-back target under {@link #classesDir} — never the raw caller-supplied string —
     * in registration order (the order they are materialized in at the end of the run,
     * {@link #registeredResources()}). Keying by the resolved {@link Path} rather than the raw string is
     * load-bearing, not cosmetic: two different path spellings that
     * resolve to the <b>same real file</b> (a redundant separator, or — on Windows specifically, where
     * {@code Path} treats {@code \} and {@code /} as equally valid separators — the identical path spelled
     * with either one) would otherwise pass an intra-run duplicate check keyed by the raw string as two
     * distinct entries, then silently collide (last write wins, undetected) once each was independently
     * resolved for materialization. Keying by the resolved path here closes that gap at the point of
     * registration instead. A {@link LinkedHashMap} for the same reason {@link #entries} is: deterministic
     * write-back order.
     */
    @NotNull private final Map<Path, byte[]> resources = new LinkedHashMap<>();

    /**
     * The {@code kekrop-bytecode} facade that reads a neighbor's {@code .class} bytes into the model on
     * demand ({@link #loadNeighbor}). {@link BytecodeMapper} is stateless and per-class, so one instance
     * is held and freely reused across loads. The engine reads a neighbor through the Class-File API only — it never
     * classloads it (architecture invariant).
     */
    @NotNull private final BytecodeMapper mapper = new BytecodeMapper();

    /**
     * The root folder of compiled {@code .class} files a neighbor is resolved under ({@link #loadNeighbor}),
     * fixed for the whole run. Held here so the handler-facing neighbor surface ({@link #neighbor} /
     * {@link #editNeighbor}) needs only the qualified name — the run's classes folder is ambient.
     */
    @NotNull private final Path classesDir;

    /**
     * The run's build-time operational log, returned by {@link #log()} — the same
     * {@link EngineLog} {@link KekropEngine} logs to for this run, so a handler's {@link Context#log()}
     * WARN/INFO lands wherever this run's log routes to (console, or a capturing test fixture).
     */
    @NotNull private final EngineLog log;

    /**
     * The run-scoped objects handed out by {@link #runState(Class, Supplier)}, keyed by class token. Lives on this per-run
     * world (one {@code ClassWorld} per {@link KekropEngine#run}), never in static state, so a new run starts
     * empty (ENGINE-RUNSTATE-3). A plain map on purpose: the engine drives handlers sequentially on one
     * thread, so the store is single-threaded, not synchronized and not safe for concurrent use.
     */
    @NotNull private final Map<Class<?>, Object> runState = new LinkedHashMap<>();

    /**
     * The run's compile classpath, consulted by {@link #loadNeighbor} <b>only as a fallback</b>
     * — after a neighbor is confirmed absent under {@link #classesDir}, never before and never instead of it.
     * A neighbor resolved this way is read via {@link ClassLoader#getResourceAsStream(String)} into raw bytes
     * and then through the Class-File API exactly like a {@code classesDir} read (the engine still never classloads it,
     * {@code FRAMEWORK-MATCHING-2}) — only the byte source differs. {@code @Nullable} on purpose: the
     * classesDir-only convenience constructors ({@link #ClassWorld(Path)}, {@link #ClassWorld(Path, EngineLog)})
     * pass {@code null}, which disables the fallback entirely and keeps their previous behaviour byte-for-byte
     * (a neighbor absent from {@code classesDir} still fails, even when it happens to be on the JVM's own
     * classpath) — the shape the {@code ClassWorldNeighborLoaderTest} pins. {@link KekropEngine#run}
     * always supplies the run's real {@link EngineInput#classLoader()}, so production runs always get the
     * fallback.
     */
    @Nullable private final ClassLoader classLoader;

    /**
     * The class the handler-facing reads/edits currently act on, set by {@link #enter}. {@code null}
     * before the first {@code enter}; {@link #currentClass()} / {@link #editClass()} are only ever
     * reached after a class has been entered, so a {@code null} cursor signals an engine-flow bug.
     */
    private Entry cursor;

    /**
     * The member triggers the engine hands over for the handler about to run, via {@link #beginDispatch}
     * before each {@link Handler#handle(Context)}. {@link #triggeringMethods()} returns this list
     * (unmodifiable). It is per (class, handler) dispatch, so it is replaced before every handler call and
     * starts empty — a handler that reads it before any dispatch, or one triggered at class level only,
     * sees an empty list. {@code ClassWorld} performs <b>no</b> annotation-name matching itself: the engine
     * computes the list (the single owner of that logic) and hands it here verbatim.
     */
    @NotNull private List<MethodTrigger> triggers = List.of();

    /**
     * The count of neighbors <b>actually read</b> during the run — from {@code classesDir} or from the
     * compile-classpath fallback alike — incremented on either real-read branch of
     * {@link #loadNeighbor} only, never on its idempotent-reload early return. So a reload of an
     * already-registered neighbor, and a neighbor whose qName equals an already-{@link #enter entered} class
     * (both return through the early return without touching either source), leave it untouched. It is the
     * denominator of the additive "stitched N neighbor(s)" run summary.
     */
    private int neighborsLoaded;

    /**
     * The {@code classesDir}-relative, {@code /}-separated paths this SAME engine created via
     * {@link #createClass} or registered via {@link #registerResource} in some EARLIER run over this
     * working directory, each mapped to the SHA-256 (hex) of the bytes this engine itself last wrote there
     * ({@link GeneratedOutputManifest}) — read once, here, at construction. Consulted by both
     * methods' on-disk collision guards: a colliding path this map names is recognized as the engine's own
     * prior output ONLY while the file's CURRENT on-disk bytes still hash to the recorded value (the identical trust boundary
     * {@code PristineStore}'s own {@code restore()} already applies to a rewritten file); a mismatch, or no
     * recorded entry at all, is a foreign file and is rejected exactly like any other foreign file. Never
     * mutated after construction; {@link #generatedOutputsThisRun} is where THIS run's own successes
     * accumulate.
     */
    @NotNull private final Map<String, Set<String>> priorGeneratedOutputs;

    /**
     * The {@code classesDir}-relative, {@code /}-separated paths THIS run's {@link #createClass} /
     * {@link #registerResource} calls actually succeeded on — new or already recognized from
     * {@link #priorGeneratedOutputs} alike; the SHA-256 to record for each is computed only at
     * {@link #persistGeneratedOutputManifest()} time, from whatever bytes end-of-run write-back actually
     * left on disk (this set holds only the PATHS, never a hash computed too early against not-yet-written
     * content). {@link #persistGeneratedOutputManifest()} writes the union of this set's freshly-hashed
     * entries and {@link #priorGeneratedOutputs}' own carried-forward entries back to disk at the very end
     * of a successful run, so a path is remembered as engine-owned in every future run over this same
     * working directory.
     */
    @NotNull private final Set<String> generatedOutputsThisRun = new LinkedHashSet<>();

    /**
     * The manifest file {@link #priorGeneratedOutputs} is read from and {@link #persistGeneratedOutputManifest()}
     * writes back to ({@link GeneratedOutputManifest#manifestFileFor(Path)}) — a sibling of {@code classesDir},
     * never inside it, so this engine's own bookkeeping can never be swept into the packaged jar (the same
     * "outside the compiled-output folder" discipline {@code kekrop-maven-plugin}'s own {@code PristineStore}
     * applies to its pristine copies/index), and named uniquely to {@code classesDir}'s own identity rather
     * than a plain fixed name (see that method's own javadoc for why).
     */
    @NotNull private final Path generatedOutputManifestFile;

    /** Whether this run has rewritten the manifest, so that lines may now be appended to it. */
    private boolean manifestOpenForAppend;

    /**
     * The root directory {@link #registerBuildArtifact} resolves a caller's {@code relativePath} against
     * (review, {@link Context#registerBuildArtifact(String, byte[])}) — a sibling
     * of {@code classesDir}, never inside it, so nothing registered this way is ever swept into a packaged
     * jar. The SAME sibling directory {@link #generatedOutputManifestFile} already lives under ({@link
     * GeneratedOutputManifest#MANIFEST_DIRECTORY_NAME}), never a second, competing bookkeeping directory —
     * see that field's own javadoc for the "outside the compiled-output folder" discipline both share.
     * Fixed for the whole run; computed once here rather than per-call.
     */
    @NotNull private final Path buildArtifactsRoot;

    /**
     * The build-time-only artifacts registered this run ({@link #registerBuildArtifact}), keyed by the
     * resolved, normalized write-back target under {@link #buildArtifactsRoot}, in registration order —
     * the {@link #buildArtifactsRoot}-scoped counterpart of {@link #resources}. Unlike {@link #resources},
     * a SECOND registration for the SAME resolved path simply OVERWRITES the first (no collision guard
     * beyond overwrite-own-output, {@link Context#registerBuildArtifact(String, byte[])}'s own documented
     * contract) — so a {@link LinkedHashMap#put} at registration time is itself the whole mechanism, with
     * no separate "already registered" check the way {@link #registerResource} applies.
     */
    @NotNull private final Map<Path, byte[]> buildArtifacts = new LinkedHashMap<>();

    /**
     * Creates an empty run-scoped world resolving neighbors under {@code classesDir}, logging to the
     * default console {@link EngineLog}. Delegates to {@link #ClassWorld(Path, EngineLog)}
     * so every existing caller/test keeps compiling unchanged.
     *
     * @param classesDir the root folder of compiled {@code .class} files neighbors are resolved under,
     *                   never {@code null}
     */
    ClassWorld(@NotNull Path classesDir) {
        this(classesDir, EngineLog.console());
    }

    /**
     * Creates an empty run-scoped world resolving neighbors under {@code classesDir} only, with <b>no</b>
     * compile-classpath fallback — logging to {@code log}, the run's own
     * {@link EngineLog}, so {@link #log()} hands a handler the same sink {@link KekropEngine} logs to for
     * this run. Delegates to {@link #ClassWorld(Path, EngineLog, ClassLoader)} with a {@code null} loader, so
     * every existing caller/test keeps its previous behaviour verbatim. Classes are added through
     * {@link #enter} as the pass selects them; neighbors are resolved on demand under this folder. A world
     * without a classes folder is a footgun, since the neighbor surface would have no root to resolve
     * against.
     *
     * @param classesDir the root folder of compiled {@code .class} files neighbors are resolved under,
     *                   never {@code null}
     * @param log        the run's build-time operational log, never {@code null}
     */
    ClassWorld(@NotNull Path classesDir, @NotNull EngineLog log) {
        this(classesDir, log, null);
    }

    /**
     * Creates an empty run-scoped world resolving neighbors under {@code classesDir} first and, when
     * {@code classLoader} is non-{@code null}, falling back to the compile classpath for a neighbor absent
     * there — logging to {@code log}. This is the constructor {@link KekropEngine#run}
     * uses, always passing the run's real {@link EngineInput#classLoader()}.
     *
     * @param classesDir  the root folder of compiled {@code .class} files neighbors are resolved under first,
     *                    never {@code null}
     * @param log         the run's build-time operational log, never {@code null}
     * @param classLoader the run's compile classpath, consulted by {@link #loadNeighbor} only after a
     *                    {@code classesDir} miss; {@code null} disables the fallback entirely (the
     *                    classesDir-only convenience constructors above)
     */
    ClassWorld(
            @NotNull Path classesDir, @NotNull EngineLog log, @Nullable ClassLoader classLoader) {
        this.classesDir = Objects.requireNonNull(classesDir, "classesDir");
        this.log = Objects.requireNonNull(log, "log");
        this.classLoader = classLoader;
        // See GeneratedOutputManifest.manifestFileFor's own javadoc for why this is NOT simply
        // "classesDir.resolveSibling(fixed name)".
        this.generatedOutputManifestFile = GeneratedOutputManifest.manifestFileFor(classesDir);
        this.priorGeneratedOutputs = GeneratedOutputManifest.readAll(generatedOutputManifestFile);
        // The SAME sibling directory the manifest file above already
        // lives under (GeneratedOutputManifest.MANIFEST_DIRECTORY_NAME), never a second, competing
        // one.
        this.buildArtifactsRoot =
                classesDir
                        .resolveSibling(GeneratedOutputManifest.MANIFEST_DIRECTORY_NAME)
                        .normalize();
    }

    /**
     * Registers the given class as an {@link Entry} (keyed by its qualified name) if not already present,
     * and positions the cursor on it so subsequent {@link #currentClass()} / {@link #editClass()} calls
     * act on it. Re-entering an already-registered class re-positions the cursor without replacing the
     * existing entry, so an accumulated builder is preserved.
     *
     * @param model         the model of the class being processed, never {@code null}
     * @param originalBytes the class's original bytes (the opaque-body copy source for the write), never {@code null}
     * @param source        the {@code .class} file the regenerated class is written back to, never {@code null}
     */
    void enter(
            @NotNull KekropClass<?> model, byte @NotNull [] originalBytes, @NotNull Path source) {
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(originalBytes, "originalBytes");
        Objects.requireNonNull(source, "source");
        cursor =
                entries.computeIfAbsent(
                        model.getQName(), key -> new Entry(model, originalBytes, source));
    }

    /**
     * Hands over the member triggers for the handler that is about to run, replacing whatever the previous
     * dispatch left. The engine calls this before every {@link Handler#handle(Context)} with the triggers
     * it computed for that (class, handler) pair, so a handler's {@link #triggeringMethods()} reflects its
     * <b>own</b> annotation's methods and never leaks the previous handler's set. {@code ClassWorld} does no
     * matching of its own — it stores the list verbatim (a defensive unmodifiable copy) so the engine stays
     * the single owner of the annotation-name matching. Engine-internal; not part of the {@link Context}
     * contract.
     *
     * @param triggers the member triggers for the next handler, in declaration order, never {@code null}
     */
    void beginDispatch(@NotNull List<MethodTrigger> triggers) {
        Objects.requireNonNull(triggers, "triggers");
        this.triggers = List.copyOf(triggers);
    }

    /**
     * Loads a neighbor class <b>on demand</b> by its qualified name and registers it as a flat
     * {@link Entry}, reusing the existing change-tracking machinery. The qualified name is first resolved to
     * a {@code .class} file under {@code classesDir} ({@code pkg.Outer$Inner} &rarr;
     * {@code classesDir/pkg/Outer$Inner.class}, the {@code $} of a binary nested name preserved); only when
     * that file is <b>absent</b> and {@link #classLoader} is non-{@code null} does it fall back to the run's
     * compile classpath ({@code EngineInput.classLoader()}), via
     * {@link ClassLoader#getResourceAsStream(String) classLoader.getResourceAsStream(binaryName + ".class")}
     * — <b>fallback, never replacement</b>: a {@code classesDir} hit is always used as-is, the classpath is
     * consulted only on a confirmed miss. Either way the bytes are read through the {@code kekrop-bytecode} facade
     * ({@link BytecodeMapper#read(byte[])}) into a real model, and an {@link Entry} carrying that model is
     * registered keyed by the requested {@code qName}. Loading the same neighbor again returns the
     * already-registered entry <b>without re-reading anything</b> (so an accumulated builder is preserved),
     * exactly like re-entering a class in {@link #enter}. The reload short-circuit is checked <i>before</i>
     * either read, so the idempotent-reload promise holds even if the {@code classesDir} file were deleted
     * between two loads — a second call returns the existing entry rather than failing on the now-missing
     * file.
     * <p>
     * <b>A classpath-resolved neighbor is READ-ONLY.</b> It lives in a jar this build does not produce, so it
     * can never be written back: its {@link Entry} is registered {@link Entry#readOnly() read-only}, and
     * {@link Entry#edit()} on it fails fast with an {@link EngineException} explaining why — never a silent
     * no-op and never a write that later disappears. A {@code classesDir}-resolved neighbor is unaffected and
     * stays editable exactly as before.
     * <p>
     * <b>Keying contract.</b> The entry is keyed by the requested {@code qName}, the same key the reload
     * short-circuit looks up by, so the lookup and registration keys necessarily agree. The caller MUST
     * therefore pass a <i>canonical binary name</i> — the value the read model reports as
     * {@code KekropClass.getQName()} — so that a neighbor and a class {@link #enter entered} under its own
     * qName resolve to the one shared entry (ENGINE-NEIGHBOR-8).
     * <p>
     * The neighbor is read via the Class-File API only, from either byte source — the engine never classloads it
     * (architecture invariant, {@code FRAMEWORK-MATCHING-2}); only the byte source changes, the read path does
     * not. A freshly loaded neighbor (from either source) is registered but <b>unchanged</b> (absent from
     * {@link #changedEntries()}); a {@code classesDir}-resolved one becomes changed once a mutator is
     * actually called on the builder requested for it ({@link Entry#edit()}; requesting the builder alone
     * marks nothing), the same change-tracking rule as an entered class (facts {@code
     * ENGINE-TRACKING-1}) — a classpath-resolved one never can (the fail-fast above). This is engine-internal and does not touch the
     * cursor — the handler-facing neighbor surface ({@link #neighbor} / {@link #editNeighbor}) is layered
     * over this loader and leaves {@link #currentClass()} where it is.
     *
     * @param qName the canonical binary qualified name of the neighbor (e.g. {@code pkg.Outer$Inner}), never {@code null}
     * @return the registered {@link Entry} for the neighbor, never {@code null}
     * @throws EngineException if the neighbor's {@code .class} is absent under the run's classes folder AND
     *                         (no compile classpath was supplied, or it also has no such resource) — a
     *                         located failure naming the missing neighbor — or if reading the bytes (from
     *                         either source) through the Class-File API fails (a malformed/unsupported class file)
     */
    @NotNull
    Entry loadNeighbor(@NotNull String qName) {
        Objects.requireNonNull(qName, "qName");

        // Idempotent reload: an already-registered neighbor is returned WITHOUT touching the disk
        // or the
        // classpath. The lookup key is the requested qName — the same key both read paths register
        // under
        // below — so the two keys necessarily agree. Checking this before either read both avoids
        // wasteful
        // re-I/O and keeps the reload-idempotent promise honest: a classesDir .class deleted
        // between two
        // loads must not make a second call throw, since the Entry (and any accumulated builder)
        // already
        // exists.
        Entry existing = entries.get(qName);
        if (existing != null) {
            return existing;
        }

        // Resolve qName -> file: dots become path separators, the binary '$' of a nested name is
        // preserved
        // (it carries no dot). Reached via the Class-File API read below, NEVER via a class-loader
        // lookup by name.
        Path source = classesDir.resolve(qName.replace('.', '/') + CLASS_SUFFIX);

        byte[] neighborBytes;
        boolean fromClasspath = false;
        try {
            neighborBytes = Files.readAllBytes(source);
        } catch (IOException e) {
            // classesDir miss confirmed. Fallback, not replacement: only NOW, and only when a
            // classpath was
            // supplied, do we consult it — the classesDir-only convenience constructors pass a
            // null classLoader, which keeps their "no fallback" behaviour byte-for-byte.
            byte[] fromClasspathBytes = classLoader == null ? null : readFromClasspath(qName);
            if (fromClasspathBytes == null) {
                // Absent from classesDir AND (no classpath supplied, or absent there too): the
                // neighbor is
                // resolved from a byte source, never classloaded, so this is a hard, located
                // build-time
                // failure naming the missing neighbor — never a silent classloaded fallback.
                throw new EngineException(
                        "failed to load neighbor class "
                                + qName
                                + ": no .class file at "
                                + source
                                + (classLoader == null
                                        ? ""
                                        : " and not found on the compile classpath either"),
                        e);
            }
            neighborBytes = fromClasspathBytes;
            fromClasspath = true;
        }

        KekropClass<?> model;
        try {
            model = mapper.read(neighborBytes);
        } catch (BytecodeException e) {
            throw new EngineException(
                    "failed to read neighbor class "
                            + qName
                            + " into the model"
                            + (fromClasspath ? " (resolved from the compile classpath)" : ""),
                    e);
        }

        // A real read happened on this branch (the early return short-circuited every reload and
        // every
        // already-entered class before reaching here), so count exactly one neighbor read — from
        // classesDir
        // or the classpath alike; see neighborsLoaded()'s own javadoc for what this widens.
        neighborsLoaded++;

        // Register flat, keyed by the requested qName — the same key the reload short-circuit
        // looked up
        // above — reusing the existing Entry/change-tracking. computeIfAbsent stays defensive even
        // though
        // the early return already handled an existing entry. A classpath-resolved neighbor is
        // registered
        // READ-ONLY (Entry.classpath): it lives in a jar this build does not produce and can never
        // be
        // written back, so Entry.edit() on it fails fast rather than silently no-opping or
        // vanishing a write.
        // Captured into final locals: neighborBytes/model/fromClasspath are reassigned above and so
        // are not
        // themselves effectively final, which the lambda below requires.
        KekropClass<?> registeredModel = model;
        byte[] registeredBytes = neighborBytes;
        if (fromClasspath) {
            return entries.computeIfAbsent(
                    qName, key -> Entry.classpath(registeredModel, registeredBytes));
        }
        return entries.computeIfAbsent(
                qName, key -> new Entry(registeredModel, registeredBytes, source));
    }

    /**
     * Reads {@code qName}'s {@code .class} bytes from {@link #classLoader} as a plain resource — never a
     * classload — returning {@code null} when the resource is absent (not found) or fails to read cleanly
     * (treated the same as absent: the caller's own {@link EngineException} already names the {@code
     * classesDir} miss, and {@link BytecodeMapper#read} is never reached with partial bytes). Only ever
     * called when {@link #classLoader} is non-{@code null} (the caller's own {@code classLoader == null}
     * guard); {@code requireNonNull} documents that invariant rather than silently risking an NPE.
     */
    // TYPE_USE trap (stack/java/testing.md): the array-type position is required here, exactly as
    // the
    // three other byte[] nullability declarations in this class already do — the annotation in the
    // MODIFIER position (immediately before the primitive component keyword) binds to that
    // primitive,
    // not the array, which is meaningless (Qodana NullableProblems) and silently drops the array's
    // own
    // declared nullability.
    private byte @Nullable [] readFromClasspath(@NotNull String qName) {
        String resource = qName.replace('.', '/') + CLASS_SUFFIX;
        try (InputStream in =
                Objects.requireNonNull(classLoader, "classLoader").getResourceAsStream(resource)) {
            if (in == null) {
                return null;
            }
            return in.readAllBytes();
        } catch (IOException e) {
            return null;
        }
    }

    @NotNull
    @Override
    public KekropClass<?> currentClass() {
        return requireCursor().currentModel();
    }

    @NotNull
    @Override
    public KekropClassBuilder<?, ?, ?> editClass() {
        return requireCursor().edit();
    }

    @NotNull
    @Override
    public KekropClass<?> neighbor(@NotNull String qName) {
        // Thin wrapper over the on-demand loader: load (or reuse) the neighbor's entry and return
        // its
        // accumulated model. A pure read — it never calls Entry.edit(), so the neighbor is NOT
        // marked
        // changed — and it never touches the cursor. Works identically whether the entry was
        // resolved
        // under classesDir or the compile-classpath fallback: a read-only entry is still
        // fully readable, only Entry.edit() (editNeighbor below) is closed to it.
        return loadNeighbor(qName).currentModel();
    }

    @NotNull
    @Override
    public KekropClassBuilder<?, ?, ?> editNeighbor(@NotNull String qName) {
        // Thin wrapper over the on-demand loader: load (or reuse) the neighbor's entry and request
        // its
        // builder (Entry.edit()); requesting it does not, by itself, mark the neighbor changed
        // — only an actual mutator call on the returned builder does. The cursor is left untouched
        // — editing a neighbor never repositions currentClass()/editClass() off the handled class.
        // Entry.edit() itself
        // fails fast when the entry was resolved from the compile classpath — it lives in a jar
        // this build does not produce and can never be written back.
        return loadNeighbor(qName).edit();
    }

    @NotNull
    @Override
    public KekropPlainClassBuilder createClass(@NotNull String qName) {
        Objects.requireNonNull(qName, "qName");

        // Reject a qName already registered — entered, loaded as a neighbor, or already created —
        // BEFORE
        // anything is built, so a name collision is a hard, located build-time failure naming the
        // colliding
        // qName and the world is left untouched. The single entries map is the one registry all
        // three paths
        // share, so one containsKey check covers every kind of prior registration.
        if (entries.containsKey(qName)) {
            throw new EngineException(
                    "cannot create class "
                            + qName
                            + ": a class with this qualified name is already registered");
        }

        // The write target is the qName-derived path under classesDir, the same dots->'/'
        // resolution
        // loadNeighbor uses (the binary '$' of a nested name carries no dot and is preserved).
        Path source = classesDir.resolve(qName.replace('.', '/') + CLASS_SUFFIX);

        // Order-independent collision guard: the engine interleaves directory walking and handler
        // runs, so a
        // handler may createClass("pkg.X") BEFORE the walk reaches the real, already-compiled
        // pkg/X.class.
        // That real class is not yet entered, so the containsKey check above misses it — and a
        // from-scratch
        // write-back would then silently overwrite the genuine pkg/X.class at the same derived
        // path. Rejecting
        // when the derived .class already exists on disk closes that order-dependent hole. Checked
        // BEFORE any
        // state mutation (no builder built, no entries.put), so the reject path leaves the world
        // untouched.
        //
        // EXCEPT when the manifest recognizes this exact path — BY PATH AND BY CONTENT HASH,
        // see isNotRecognizedPriorOutput's own javadoc — as THIS engine's own output from an
        // earlier run
        // over this same working directory: a second `mvn verify` with no intervening `clean`
        // re-derives
        // the identical qName-derived path every time, and that prior file has no compiler-original
        // bytes
        // for `PristineStore` to have restored it from (it never existed before this plugin's own
        // first
        // run). A path the manifest does not name, or one whose current bytes no longer match,
        // still
        // collides exactly as before — this never lets a genuinely foreign file (a user class, a
        // later-arrived real compiled class at the same derived path) through.
        if (Files.exists(source) && isNotRecognizedPriorOutput(source)) {
            throw new EngineException(
                    "cannot create class "
                            + qName
                            + ": a compiled .class already exists at "
                            + source
                            + " (class collision with an existing source)");
        }

        // A brand-new class is born CHANGED — the act of creation IS the change, so it lands in
        // changedEntries() with no edit() call — and carries NO original bytes (a from-scratch
        // class has no
        // opaque body to copy verbatim). The returned builder IS the entry's builder, so the
        // creating
        // handler's later edits are reflected at write-back.
        //
        // The new class is PUBLIC by default: a from-scratch generated class is meant to be used
        // (loaded and
        // invoked) from other packages, and a package-private class denies reflective/cross-package
        // access to
        // even its public members. A handler may still narrow the access on the returned builder.
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder(qName).withAccessLevel(AccessLevel.PUBLIC);
        entries.put(qName, Entry.created(builder, source));
        // Remembered so a future run over this same working directory recognizes this exact path as
        // ours
        // too — recorded on success only, so a rejected collision above never pollutes it.
        generatedOutputsThisRun.add(relativizeForManifest(source));
        return builder;
    }

    @Override
    public void registerResource(@NotNull String path, byte @NotNull [] content) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(content, "content");

        // Blank path: reject up front, before any resolution — an empty/whitespace-only path would
        // otherwise resolve to classesDir itself, producing a confusing "a file already exists at
        // <classesDir>" failure downstream instead of naming the real problem
        // .
        if (path.isBlank()) {
            throw new EngineException("cannot register resource: path must not be blank");
        }

        // Trust-boundary validation reject an ABSOLUTE
        // path outright. Path#resolve(String)'s own documented contract is "if the argument is
        // absolute,
        // resolve returns it verbatim, ignoring classesDir entirely" — so an absolute path (e.g.
        // "/etc/something" on a Linux CI runner, "C:\Windows\something" on a Windows dev box) would
        // make
        // every downstream check (the on-disk check right below, and KekropEngine.writeResources's
        // own
        // write) operate on a location completely outside the compiled-output folder.
        Path requested = Path.of(path);
        if (requested.isAbsolute()) {
            throw new EngineException(
                    "cannot register resource "
                            + path
                            + ": path must be relative to the compiled-output folder, not absolute");
        }

        // Containment guard: resolve against classesDir and normalize (collapsing ".."/"."
        // segments),
        // then require the result to still sit under classesDir. This is the general form of the
        // same
        // trust-boundary check — it also catches a RELATIVE path that escapes via ".." segments
        // (e.g. "../../evil.txt"), which the isAbsolute() check above cannot see on its own. A path
        // whose
        // ".." segments merely cancel out WITHIN classesDir (e.g. "foo/../bar") is legitimate and
        // passes,
        // exactly as it should — only an actual escape is rejected.
        Path classesRoot = classesDir.normalize();
        Path target = classesDir.resolve(path).normalize();
        if (!target.startsWith(classesRoot)) {
            throw new EngineException(
                    "cannot register resource "
                            + path
                            + ": resolves to "
                            + target
                            + ", which escapes the compiled-output folder "
                            + classesRoot);
        }

        // Reject a path already registered this run — unconditionally, even from the same handler
        // with
        // byte-identical content (Context#registerResource's own javadoc: never last-writer-wins,
        // never
        // merged). Keyed by the RESOLVED, NORMALIZED target, not the raw string:
        // two different raw spellings resolving to the same real file must
        // collide here, not silently overwrite one another later in registeredResources(). Checked
        // before
        // the on-disk check, so the reject path leaves the world untouched — the same order this
        // class's
        // other collision guards (createClass) already follow.
        if (resources.containsKey(target)) {
            throw new EngineException(
                    "cannot register resource "
                            + path
                            + ": a resource was already registered this run at this path (resolved to "
                            + target
                            + ")");
        }

        // Order-independent collision guard, the same shape createClass's own on-disk check closes:
        // a
        // resource this build already produces at the derived path (e.g. copied from
        // src/main/resources)
        // must not be silently overwritten by materialization at the end of the run.
        //
        // EXCEPT, the identical manifest-recognized exception createClass's own on-disk check
        // above applies — BY PATH AND BY CONTENT HASH, see isNotRecognizedPriorOutput's own
        // javadoc: a
        // path THIS engine itself registered in an earlier run over this same working directory is
        // let
        // through instead of rejected — a second unclean `mvn verify` re-derives the same resolved
        // target
        // every time, and it was never protected by `PristineStore` either (a from-scratch
        // resource, not a
        // rewritten compiler artifact). A path whose current bytes no longer match the recorded
        // hash — a
        // user file later placed at this same relative path — still collides exactly as before.
        if (Files.exists(target) && isNotRecognizedPriorOutput(target)) {
            throw new EngineException(
                    "cannot register resource "
                            + path
                            + ": a file already exists at "
                            + target
                            + " (resource collision with an existing build-output file)");
        }

        // Defensive copy on the way IN: store a CLONE, never
        // the caller's own array reference. Context#registerResource's own Javadoc promises
        // "content —
        // copied verbatim"; without this, a handler mutating the array it passed in (e.g. a scratch
        // buffer an accumulate-once-per-run handler still holds onto, per that same Javadoc's own
        // guidance) would silently change what is materialized at end-of-run, since the stored
        // reference
        // and the caller's own array would be the SAME object. Cloning here is the one place this
        // needs
        // to happen: registeredResources() below deliberately does NOT re-clone on the way OUT (see
        // its
        // own Javadoc for why that is safe, not merely unaddressed).
        resources.put(target, content.clone());
        // Remembered so a future run over this same working directory recognizes this exact path as
        // ours
        // too — recorded on success only, so a rejected collision above never pollutes it.
        generatedOutputsThisRun.add(relativizeForManifest(target));
    }

    @Override
    public void registerBuildArtifact(@NotNull String relativePath, byte @NotNull [] content) {
        Objects.requireNonNull(relativePath, "relativePath");
        Objects.requireNonNull(content, "content");

        // Same up-front blank check as registerResource's own (an empty/whitespace-only path would
        // otherwise resolve to buildArtifactsRoot itself).
        if (relativePath.isBlank()) {
            throw new EngineException("cannot register build artifact: path must not be blank");
        }

        // Same absolute-path rejection as registerResource's own — see that method's own comment
        // for why
        // Path#resolve's documented "an absolute argument is returned verbatim" contract makes this
        // check
        // load-bearing, not merely defensive.
        Path requested = Path.of(relativePath);
        if (requested.isAbsolute()) {
            throw new EngineException(
                    "cannot register build artifact "
                            + relativePath
                            + ": path must be relative to the build artifacts directory, not absolute");
        }

        // Same containment guard as registerResource's own, resolved against buildArtifactsRoot
        // instead of
        // classesDir.
        Path target = buildArtifactsRoot.resolve(relativePath).normalize();
        if (!target.startsWith(buildArtifactsRoot)) {
            throw new EngineException(
                    "cannot register build artifact "
                            + relativePath
                            + ": resolves to "
                            + target
                            + ", which escapes the build artifacts directory "
                            + buildArtifactsRoot);
        }

        // No collision guard beyond overwrite-own-output (Context#registerBuildArtifact's own
        // documented
        // contract): unlike registerResource, neither an intra-run duplicate nor a pre-existing
        // on-disk
        // file at this path is ever rejected — a plain put(), last write wins, is the whole
        // mechanism.
        // Defensive copy on the way IN, the identical promise registerResource already makes.
        buildArtifacts.put(target, content.clone());
    }

    @Override
    public byte @Nullable [] readResource(@NotNull String path) {
        Path target = resolveProjectResourcePath(path);
        if (!Files.isRegularFile(target)) {
            // Absent entirely, or a directory sitting at this path: both read as "no such resource"
            // —
            // never an exception — per this method's own Context contract.
            return null;
        }
        try {
            return Files.readAllBytes(target);
        } catch (IOException e) {
            throw new EngineException(
                    "failed to read project resource " + path + " (resolved to " + target + ")", e);
        }
    }

    @NotNull
    @Override
    public List<String> listResourceNames(@NotNull String directoryPath) {
        Path target = resolveProjectResourcePath(directoryPath);
        if (!Files.isDirectory(target)) {
            // Absent entirely, or an ordinary file sitting at this path: both read as "nothing to
            // list" —
            // never an exception — per this method's own Context contract.
            return List.of();
        }
        try (Stream<Path> children = Files.list(target)) {
            return children.map(child -> child.getFileName().toString()).sorted().toList();
        } catch (IOException e) {
            throw new EngineException(
                    "failed to list project resources under "
                            + directoryPath
                            + " (resolved to "
                            + target
                            + ")",
                    e);
        }
    }

    @NotNull
    @Override
    public List<ClasspathResource> readClasspathResources(@NotNull String path) {
        Objects.requireNonNull(path, "path");
        if (path.isBlank()) {
            throw new EngineException("cannot read classpath resource: path must not be blank");
        }
        // A class loader resource name is not a file path: a leading '/' or a '..' segment never
        // names a
        // resource, and accepting one would hide a caller's typo behind an empty result.
        if (path.startsWith("/")
                || path.startsWith("\\")
                || List.of(path.split("[/\\\\]")).contains("..")) {
            throw new EngineException(
                    "cannot read classpath resource "
                            + path
                            + ": path must be relative and must not hold a '..' segment");
        }
        if (classLoader == null) {
            return List.of();
        }
        // Any other loader type cannot list its own entries apart from its parents'
        // (ENGINE-RESOURCE-21);
        // an empty answer would silently make every dependency check vacuous, so fail instead.
        if (!(classLoader instanceof URLClassLoader urlLoader)) {
            throw new EngineException(
                    "cannot read classpath resource "
                            + path
                            + ": the run's class loader is a "
                            + classLoader.getClass().getName()
                            + ", not a URLClassLoader, so its own classpath entries "
                            + "cannot be told apart from its parents'");
        }
        Path ownOutput = classesDir.toAbsolutePath().normalize();
        List<ClasspathResource> found = new ArrayList<>();
        try {
            // URLClassLoader#findResources searches only the loader's OWN URLs (the project
            // classpath the
            // plugin gave it); getResources would also walk the parents, which are the handler
            // layer and
            // the plugin realm — build tooling, never part of the project's dependency model.
            Enumeration<URL> urls = urlLoader.findResources(path);
            while (urls.hasMoreElements()) {
                URL url = urls.nextElement();
                String origin = classpathEntryOf(url, path);
                if (isSamePath(origin, ownOutput)) {
                    continue;
                }
                found.add(new ClasspathResource(origin, readUrl(url, path)));
            }
        } catch (IOException e) {
            throw new EngineException("failed to read classpath resource " + path, e);
        }
        return List.copyOf(found);
    }

    /**
     * Names the classpath entry a resource URL lives in: the jar file for a {@code jar:} URL, the directory
     * root for a {@code file:} URL, the URL text itself for anything else.
     */
    @NotNull
    private static String classpathEntryOf(@NotNull URL url, @NotNull String path) {
        String external = url.toExternalForm();
        String root;
        if ("jar".equals(url.getProtocol())) {
            int separator = external.lastIndexOf("!/");
            if (separator < 0) {
                return external;
            }
            root = external.substring("jar:".length(), separator);
        } else if (external.endsWith(path)) {
            root = external.substring(0, external.length() - path.length());
        } else {
            return external;
        }
        try {
            return Path.of(URI.create(root)).toString();
        } catch (IllegalArgumentException | FileSystemNotFoundException e) {
            // Not a plain file: URI (an exotic loader): the text is still a usable name for a
            // diagnostic.
            return root;
        }
    }

    private static boolean isSamePath(@NotNull String origin, @NotNull Path expected) {
        try {
            return Path.of(origin).toAbsolutePath().normalize().equals(expected);
        } catch (InvalidPathException e) {
            return false;
        }
    }

    private static byte @NotNull [] readUrl(@NotNull URL url, @NotNull String path) {
        try {
            URLConnection connection = url.openConnection();
            // No JVM-wide jar cache: a cached JarFile would stay open past the run and lock the
            // dependency
            // jar on Windows.
            connection.setUseCaches(false);
            try (InputStream in = connection.getInputStream()) {
                return in.readAllBytes();
            }
        } catch (IOException e) {
            throw new EngineException(
                    "failed to read classpath resource " + path + " from " + url, e);
        }
    }

    /**
     * Resolves and validates a caller-supplied project-resource path against {@code classesDir}
     * — the read-side counterpart of {@link #registerResource}'s own trust-boundary checks (never
     * blank, never absolute, never an escape), shared by {@link #readResource} and
     * {@link #listResourceNames}. Deliberately independent of {@link #registerResource}'s own inline
     * checks rather than a shared extraction: that method's validation is entangled with its own
     * write-side collision checks (an on-disk existence check that means the OPPOSITE thing on the read
     * side), so keeping the two separate avoids coupling an unrelated write-path change to this read path
     * or vice versa. This method performs NO existence/kind check of its own — whether a missing path, or
     * one naming the wrong kind of thing, means "empty"/"{@code null}" or something else is entirely the
     * caller's own concern (absence is data on the read side, never rejected here).
     */
    @NotNull
    private Path resolveProjectResourcePath(@NotNull String path) {
        Objects.requireNonNull(path, "path");
        if (path.isBlank()) {
            throw new EngineException("cannot resolve project resource: path must not be blank");
        }
        Path requested = Path.of(path);
        if (requested.isAbsolute()) {
            throw new EngineException(
                    "cannot resolve project resource "
                            + path
                            + ": path must be relative to the compiled-output folder, not absolute");
        }
        Path classesRoot = classesDir.normalize();
        Path target = classesDir.resolve(path).normalize();
        if (!target.startsWith(classesRoot)) {
            throw new EngineException(
                    "cannot resolve project resource "
                            + path
                            + ": resolves to "
                            + target
                            + ", which escapes the compiled-output folder "
                            + classesRoot);
        }
        return target;
    }

    @NotNull
    @Override
    public List<MethodTrigger> triggeringMethods() {
        // The stored list is already unmodifiable (List.of()/List.copyOf() in beginDispatch), so it
        // is
        // returned as-is: an immutable, engine-supplied member-trigger view. ClassWorld never
        // matches
        // annotations itself — it only mediates what the engine computed.
        return triggers;
    }

    /**
     * {@inheritDoc}
     * <p>
     * Backed by a per-run map keyed by the class token, so the store dies with this world and the next run
     * starts empty (ENGINE-RUNSTATE-3). A {@code null} factory result is rejected before anything is stored:
     * a stored {@code null} would read back as "absent" and silently re-run the factory on the next call
     * (ENGINE-RUNSTATE-4).
     */
    @NotNull
    @Override
    public <T> T runState(@NotNull Class<T> key, @NotNull Supplier<? extends T> factory) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(factory, "factory");
        Object existing = runState.get(key);
        if (existing != null) {
            return key.cast(existing);
        }
        T created = factory.get();
        if (created == null) {
            // Fail fast and store nothing: a null stored here would read back as "absent" and
            // silently
            // re-run the factory on the next call (ENGINE-RUNSTATE-4).
            throw new EngineException(
                    "Context#runState: the factory for key "
                            + key.getName()
                            + " returned null; a run-scoped object must be non-null");
        }
        runState.put(key, created);
        return created;
    }

    @NotNull
    @Override
    public EngineLog log() {
        // Overrides the Context default (EngineLog.console()) with the run's actual injected log,
        // so a
        // handler's WARN/INFO reaches wherever KekropEngine itself logs this run — console by
        // default, or
        // a capturing EngineLog under test (KekropEngine(EngineLog)).
        return log;
    }

    @Override
    public void relocateBodyToHelper(
            @NotNull KekropPlainMethod method, @NotNull String helperName) {
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(helperName, "helperName");

        Entry entry = requireCursor();

        // Fail-fast: opaque-body relocation is carried through to the bytecode write side for a
        // PLAIN class
        // only. The parameter type KekropPlainMethod does NOT imply the class is plain —
        // KekropEnum,
        // KekropInterface and KekropRecord all extend KekropClass<KekropPlainMethod>, so their
        // declared
        // methods are KekropPlainMethod too, and a member-level dispatch can reach this operation
        // on such a class. But the write side copies a verbatim opaque body only for a
        // KekropPlainClass
        // (kekrop-bytecode ClassEmitter.collectOpaqueSources returns an empty source map for every
        // other kind,
        // and emitMethods carries no opaque body for them); relocating on a non-plain kind would
        // silently
        // DROP the body at write-back — a corrupt-output hazard. Reject it here with a clear
        // diagnostic
        // instead of proceeding to a builder cast that would either CCE or emit corrupt bytecode.
        // Checked
        // via a PURE read (currentModel() never marks the class changed) BEFORE any mutation.
        KekropClass<?> cursorModel = entry.currentModel();
        if (!(cursorModel instanceof KekropPlainClass)) {
            throw new EngineException(
                    "cannot relocate method '"
                            + method.getName()
                            + "' into helper '"
                            + helperName
                            + "' on "
                            + cursorModel.getQName()
                            + "': opaque-body relocation is supported on a plain class only — the kekrop-bytecode write side "
                            + "carries a verbatim opaque body for a plain class, so relocating on a "
                            + cursorModel.getClass().getSimpleName()
                            + " would drop the body at write-back (body-wrapping on enum/interface/record is a "
                            + "later slice; v1 caveat)");
        }

        // Derive the name+descriptor remap keys the write side matches on. The descriptor is
        // computed via the public TypeMapper.toDescriptor (user-approved 2026-07-12): for every
        // signature it accepts, parameterised types included, this key is bit-identical to the
        // bytecode write side's erased key, so the remap lookup hits. It rejects a type variable
        // and an array of one (ENGINE-RELOCATION-8), which we turn into a refusal.
        String descriptor = descriptorOf(method, entry);
        String originalKey = method.getName() + descriptor;
        // The helper keeps the SAME signature, so its descriptor is identical — only the name
        // differs.
        String helperKey = helperName + descriptor;

        // Build the helper up front (pure): the copy-constructor carries the original's opaque
        // body, params,
        // type params, throwables, modifiers, annotations and own-class over verbatim. It does NOT
        // copy the
        // name or return type (those live on the plain-method subclass, outside the shared super
        // copy), so
        // both are set explicitly here — the name retargeted to the helper, the return type
        // preserved. The
        // body stays a single UnparsedStatement, so the write side treats the helper as opaque and
        // copies the
        // original's raw bytecode under the helper's header.
        KekropPlainMethod helper =
                new KekropPlainMethodBuilder(method)
                        .withName(helperName)
                        .withReturnType(method.getReturnType())
                        .build();

        // Collision guard (fail fast): reject when a method with the helper's name+descriptor
        // already exists
        // on the class — another handler, a user method, or a prior relocation. Never silently
        // overwrite or
        // shadow it. Checked against the accumulated model via a PURE read (currentModel() never
        // marks the
        // class changed) BEFORE any mutation, so the reject path leaves the world untouched. Model
        // equality is
        // name+params, so an equal declared method is exactly a name+descriptor collision (a class
        // cannot hold
        // two methods differing only in return type).
        for (KekropMethod existing : entry.currentModel().getDeclaredMethods()) {
            if (existing instanceof KekropPlainMethod plainExisting
                    && plainExisting.equals(helper)) {
                throw new EngineException(
                        "cannot relocate method "
                                + originalKey
                                + " into helper '"
                                + helperKey
                                + "': a method with that name and descriptor already exists on "
                                + entry.currentModel().getQName()
                                + " (relocation would overwrite or shadow it)");
            }
        }

        // Mutate: request the builder (requesting alone does not mark the class changed —
        // the withoutMethod()/withMethod() calls right below do), drop the original to free its
        // name, and
        // add the helper carrying the verbatim opaque body. The cursor model was proven a
        // KekropPlainClass by the
        // fail-fast guard above, so its builder is a KekropPlainClassBuilder — this cast is now
        // guaranteed.
        KekropPlainClassBuilder builder = (KekropPlainClassBuilder) entry.edit();
        builder.withoutMethod(method);
        builder.withMethod(helper);

        // Record helperKey (target, as emitted) <- originalKey (source, in the original bytes) in
        // the entry's
        // per-class remap table. The write side copies the original body's raw Code under the
        // helper header.
        entry.recordRemap(helperKey, originalKey);
    }

    /**
     * Computes the {@code (params)return} JVM descriptor of {@code method} via the public
     * {@link TypeMapper#toDescriptor}. That mapper maps a parameterised type to its raw type and rejects a
     * type variable, also as an array component (ENGINE-RELOCATION-8), so a method with such a parameter or
     * return type is refused here (ENGINE-RELOCATION-4) rather than given a wrong remap key.
     *
     * @param method the method about to be relocated, never {@code null}
     * @param entry  the entry of the class declaring it, which a refusal names, never {@code null}
     * @return the descriptor, never {@code null}
     * @throws EngineException if a parameter type or the return type is a type variable or an array of one
     */
    @NotNull
    private static String descriptorOf(@NotNull KekropPlainMethod method, @NotNull Entry entry) {
        StringBuilder descriptor = new StringBuilder("(");
        // A parameter is named by its ordinal: the model's name is a synthetic argN, because
        // parameter names are not read from the class (BYTECODE-METHODS-7).
        int ordinal = 0;
        for (KekropMethodParameter parameter : method.getParameterList()) {
            String position = "parameter " + ++ordinal;
            String finding = "its " + position + " has type ";
            descriptor.append(descriptorOf(parameter.getType(), position, finding, method, entry));
        }
        descriptor.append(')');
        KekropType returnType = method.getReturnType().getType();
        descriptor.append(
                descriptorOf(returnType, "the return type", "its return type is ", method, entry));
        return descriptor.toString();
    }

    /**
     * Maps the type at one position of {@code method}'s signature. A refusal states the offending type after
     * {@code finding} and tells the user to change {@code position}.
     *
     * @param type     the parameter or return type to map, never {@code null}
     * @param position the signature position, as worded in the advice to the user, never {@code null}
     * @param finding  the words introducing the offending type in a refusal, never {@code null}
     * @param method   the method about to be relocated, never {@code null}
     * @param entry    the entry of the class declaring it, never {@code null}
     * @return the type's JVM descriptor, never {@code null}
     * @throws EngineException if {@code type} is a type variable or an array of one
     */
    @NotNull
    private static String descriptorOf(
            @NotNull KekropType type,
            @NotNull String position,
            @NotNull String finding,
            @NotNull KekropPlainMethod method,
            @NotNull Entry entry) {
        try {
            return TypeMapper.toDescriptor(type);
        } catch (BytecodeException e) {
            // The cause is deliberately not chained: Maven appends cause messages to the error
            // line, and this one speaks in engine internals the framework user cannot act on.
            throw new EngineException(
                    "cannot wrap method '"
                            + method.getName()
                            + "' of "
                            + entry.currentModel().getQName()
                            + ": "
                            + finding
                            + type.getName()
                            + ", which is not a class but a type variable or an array of one, and that "
                            + "is not supported; a type variable only inside type arguments (as in "
                            + "List<T>) is fine; use a concrete type for "
                            + position
                            + ", or leave the method unwrapped by removing the annotation that asks for "
                            + "the wrapping");
        }
    }

    /**
     * Returns the entries whose builder was actually mutated (or born changed), in
     * registration order — i.e. exactly the classes the engine must regenerate and write back. A
     * selected-but-untouched class — including one a handler merely requested a builder for and declined
     * to mutate — is registered but absent here, so it is never rewritten. Engine-internal;
     * not part of the {@link Context} contract.
     *
     * @return the changed entries in registration order, never {@code null}
     */
    @NotNull
    Collection<Entry> changedEntries() {
        List<Entry> changed = new ArrayList<>();
        for (Entry entry : entries.values()) {
            if (entry.changed()) {
                changed.add(entry);
            }
        }
        return changed;
    }

    /**
     * Returns the current model of a class registered in this run (entered, loaded neighbor or created), or
     * {@code null} when the world does not hold it. Never reads the disk or the classpath: the class-hierarchy
     * resolver (ENGINE-HIERARCHY-2) asks this first so that a class created or re-parented in the run answers
     * from its model, not from its bytes on disk. Engine-internal.
     *
     * @param qName the binary qualified name (dots for packages, {@code $} for nesting)
     * @return the current model, or {@code null} when the world does not hold {@code qName}
     */
    @Nullable
    KekropClass<?> modelOf(@NotNull String qName) {
        Objects.requireNonNull(qName, "qName");
        Entry entry = entries.get(qName);
        return entry == null ? null : entry.currentModel();
    }

    /**
     * Returns the number of registered (entered) classes — the run's "selected" count. Engine-internal,
     * sitting alongside {@link #changedEntries()} off the public {@link Context} surface: it is the
     * denominator of the changed-class run summary ({@code changedEntries().size()} of {@code size()}).
     *
     * @return the count of entered classes
     */
    int size() {
        return entries.size();
    }

    /**
     * Returns how many neighbors were <b>actually read</b> during the run — from {@code classesDir} or from
     * the compile-classpath fallback alike — one increment per real read in
     * {@link #loadNeighbor}, never for an idempotent reload or an already-{@link #enter entered} class
     * reached as a neighbor (both short-circuit before either read). Engine-internal, sitting alongside
     * {@link #size()} off the public {@link Context} surface: it is the count behind the additive
     * "stitched N neighbor(s)" run summary.
     *
     * @return the count of neighbors read (from either source) this run
     */
    int neighborsLoaded() {
        return neighborsLoaded;
    }

    /**
     * Returns every resource registered this run ({@link #registerResource}), keyed by its resolved,
     * normalized write-back target under {@link #classesDir}, in registration order — i.e. exactly what
     * {@link KekropEngine} must materialize at the end of the run, once, alongside every changed class.
     * Engine-internal; not part of the handler-facing {@link Context} contract. {@link #resources} is
     * already keyed this way (registration time resolves and normalizes the path, so the intra-run
     * duplicate check compares real targets, not raw strings — see that field's own javadoc), so this is
     * a defensive copy of the MAP STRUCTURE, never a fresh resolution.
     * <p>
     * <b>The {@code byte[]} values themselves are NOT re-cloned here (a deliberate decision, not an
     * oversight).</b> {@link #registerResource} already clones
     * {@code content} once, at registration time, into an array this class owns exclusively — no caller
     * ever holds a reference to it. This method's sole caller, {@code KekropEngine}'s own private
     * write-resources step, reads the map exactly once, at the very end of the run, after every handler
     * has already finished running
     * (no further dispatch can reach back in and mutate an array through some other reference), and
     * passes each array straight to the write without retaining or mutating it itself. A second
     * clone here would defend against a mutation path that does not exist — the one path that does
     * (a handler's own reference to the array it originally passed in) is already closed by the
     * registration-time clone, which is where the actual defense belongs.
     *
     * @return the registered resources, resolved-path &rarr; content, in registration order, never
     *         {@code null} (empty when no handler registered one this run)
     */
    @NotNull
    Map<Path, byte[]> registeredResources() {
        return new LinkedHashMap<>(resources);
    }

    /**
     * Returns every build-time-only artifact registered this run ({@link #registerBuildArtifact}), keyed
     * by its resolved, normalized write-back target under {@link #buildArtifactsRoot}, in registration
     * order — the {@link #buildArtifactsRoot}-scoped counterpart of {@link #registeredResources()}, for
     * {@link KekropEngine} to materialize at the end of the run alongside every changed class and
     * registered resource. Same "no re-clone on the way out" reasoning as {@link #registeredResources()}'s
     * own javadoc: {@link #registerBuildArtifact} already clones {@code content} once, at registration
     * time, into an array no caller holds a reference to.
     *
     * @return the registered build artifacts, resolved-path &rarr; content, in registration order, never
     *         {@code null} (empty when no handler registered one this run)
     */
    @NotNull
    Map<Path, byte[]> registeredBuildArtifacts() {
        return new LinkedHashMap<>(buildArtifacts);
    }

    /**
     * Names an output of this engine in the manifest on disk, with the hash of {@code content}, before
     * {@code file} is written (ENGINE-MANIFEST-4). The hashes already recorded for the path stay, so the
     * bytes it holds now are still recognized if the write never happens. An output is a file this run
     * created or registered, or an earlier run's output that still holds what was recorded for it (a nest
     * patch of it); any other file is not the engine's and is not recorded.
     *
     * @param file    the file about to be written
     * @param content the bytes about to be written there
     * @throws IOException if the manifest cannot be written
     */
    void recordAheadOfWrite(@NotNull Path file, byte @NotNull [] content) throws IOException {
        if (!file.normalize().startsWith(classesDir.normalize())) {
            return;
        }
        String relativePath = relativizeForManifest(file);
        if (!generatedOutputsThisRun.contains(relativePath)) {
            if (!priorGeneratedOutputs.containsKey(relativePath)
                    || !Files.isRegularFile(file)
                    || isNotRecognizedPriorOutput(file)) {
                return;
            }
            generatedOutputsThisRun.add(relativePath);
        }
        if (!manifestOpenForAppend) {
            // Rewritten whole once, which drops a line an earlier killed run left half written.
            GeneratedOutputManifest.writeAll(generatedOutputManifestFile, priorGeneratedOutputs);
            manifestOpenForAppend = true;
        }
        GeneratedOutputManifest.append(
                generatedOutputManifestFile,
                relativePath,
                GeneratedOutputManifest.sha256Hex(content));
    }

    /**
     * Persists this run's own {@link #createClass}/{@link #registerResource} successes to the
     * generated-output manifest ({@link GeneratedOutputManifest}), so a FUTURE run over this
     * same working directory recognizes those exact paths as this engine's own prior output rather than
     * rejecting them as a foreign on-disk collision. Writes the UNION of {@link #priorGeneratedOutputs}
     * (read at construction) and {@link #generatedOutputsThisRun} — never a diff, so a path already
     * recognized stays recognized even on a run whose handlers happen not to reproduce it — but the hash
     * recorded for each path in {@link #generatedOutputsThisRun} is RECOMPUTED here, from whatever bytes
     * end-of-run write-back actually left on disk, never carried forward from an earlier run's own value:
     * a path this run touched is only ever remembered by what THIS run genuinely wrote.
     * <p>
     * Called by {@link KekropEngine#run(EngineInput)} once, at the very end, only after every write step
     * has already succeeded — hashing a path before its bytes are
     * actually known to be safely written back would record the wrong value, or fail reading a file that
     * does not exist yet. Skips the write entirely when there is nothing to persist (this run
     * created/registered nothing, and no prior manifest exists either), so a build that never uses either
     * capability leaves no trace under {@code classesDir}'s sibling folder at all.
     *
     * @throws EngineException if hashing a just-written file, or writing the manifest file itself, fails —
     *                         the same fail-fast posture {@link KekropEngine}'s own end-of-run disk writes
     *                         already take, since a successful run must not silently fail to record its own
     *                         bookkeeping
     */
    void persistGeneratedOutputManifest() {
        if (priorGeneratedOutputs.isEmpty() && generatedOutputsThisRun.isEmpty()) {
            return;
        }
        Map<String, Set<String>> union = new LinkedHashMap<>(priorGeneratedOutputs);
        for (String relativePath : generatedOutputsThisRun) {
            union.put(relativePath, Set.of(hashWrittenFile(relativePath)));
        }
        try {
            GeneratedOutputManifest.writeAll(generatedOutputManifestFile, union);
        } catch (IOException e) {
            throw new EngineException(
                    "failed to persist the engine's own generated-output manifest at "
                            + generatedOutputManifestFile,
                    e);
        }
    }

    /**
     * The SHA-256 (hex) of {@code relativePath}'s CURRENT bytes under {@code classesDir} — called only
     * from {@link #persistGeneratedOutputManifest()}, after end-of-run write-back has already materialized
     * every changed entry and registered resource, so the file this reads is genuinely what THIS run wrote.
     *
     * @throws EngineException if the file cannot be read (it must exist at this point — write-back already
     *                         succeeded for every path in {@link #generatedOutputsThisRun} by construction)
     */
    @NotNull
    private String hashWrittenFile(@NotNull String relativePath) {
        Path absolute = classesDir.resolve(relativePath);
        try {
            return GeneratedOutputManifest.sha256(absolute);
        } catch (IOException e) {
            throw new EngineException(
                    "failed to hash this run's own written output at "
                            + absolute
                            + " while persisting the generated-output manifest",
                    e);
        }
    }

    /**
     * Whether {@code absolute} — a path {@link #createClass}/{@link #registerResource} already confirmed
     * exists on disk — is NOT recognized as THIS engine's own prior output, i.e. is a foreign file:
     * a manifest entry must exist for its relative path, AND the
     * file's CURRENT bytes must still hash to the value recorded there. Path membership alone is never
     * enough — see {@link GeneratedOutputManifest}'s own "Trust boundary" javadoc paragraph for the full
     * reasoning (a user file later placed at a previously generated path must still be refused).
     *
     * @throws EngineException if the recorded hash is present but the file cannot be read to verify it —
     *                         an existing file that fails to hash is a genuine I/O failure worth surfacing,
     *                         not a reason to silently fall back to either verdict
     */
    private boolean isNotRecognizedPriorOutput(@NotNull Path absolute) {
        Set<String> recorded = priorGeneratedOutputs.get(relativizeForManifest(absolute));
        if (recorded == null) {
            return true;
        }
        String currentHash;
        try {
            currentHash = GeneratedOutputManifest.sha256(absolute);
        } catch (IOException e) {
            throw new EngineException(
                    "failed to hash existing file "
                            + absolute
                            + " while checking the generated-output manifest for a recognized prior output",
                    e);
        }
        return !recorded.contains(currentHash);
    }

    /**
     * {@code absolute}'s path relative to {@code classesDir}, always {@code /}-separated regardless of
     * platform — the same normalization {@code PristineStore}'s own {@code relativize} applies, so a
     * manifest entry is stable across platforms and matches what {@link GeneratedOutputManifest} persists.
     *
     * @param absolute a path already resolved under {@link #classesDir} ({@code createClass}'s
     *                 {@code source}, or {@code registerResource}'s already-validated {@code target})
     */
    @NotNull
    private String relativizeForManifest(@NotNull Path absolute) {
        return classesDir.relativize(absolute).toString().replace(java.io.File.separatorChar, '/');
    }

    /**
     * Returns the cursor entry, failing fast if no class has been entered. The cursor is set on every
     * {@link #enter}, and the engine always enters a class before running its handlers, so a {@code null}
     * cursor is unreachable during an ordinary per-class dispatch — this guard turns a flow bug into a
     * clear error instead of an NPE. Also the mechanism behind {@link #currentClass()}/{@link #editClass()}
     * being unavailable from {@link Handler#runComplete(Context)}: {@link #beginRunComplete()}
     * clears the cursor before the run-complete phase starts, so this same guard fires there too, rather
     * than silently returning whatever class the single pass happened to process last.
     */
    @NotNull
    private Entry requireCursor() {
        if (cursor == null) {
            throw new IllegalStateException(
                    "no class has been entered, or the run-complete phase has begun: enter(...) must precede "
                            + "currentClass()/editClass(), and neither is available from Handler#runComplete()");
        }
        return cursor;
    }

    /**
     * Clears the class-dispatch cursor and any leftover per-dispatch triggers before the run-complete
     * phase begins — {@link Handler#runComplete(Context)} runs OUTSIDE the
     * per-class dispatch loop, so there is no "current" class for it to act on. Without this, a run that
     * processed at least one class would leave {@link #cursor} pointing at whichever class the single pass
     * happened to process LAST, and {@link #currentClass()}/{@link #editClass()} would silently return that
     * stale class instead of failing — this call makes {@link #requireCursor()} fire instead, and {@link
     * #triggeringMethods()} answer empty, for the whole run-complete phase. Called exactly once per run, by
     * {@link KekropEngine#run(EngineInput)}, strictly after the single per-class pass and before the first
     * {@code runComplete} call.
     */
    void beginRunComplete() {
        cursor = null;
        triggers = List.of();
    }

    /**
     * One registered class in the run-scoped world: its original model, a lazily-created builder, the
     * original bytes (the opaque-body copy source for the write), the {@code changed} flag, the
     * {@code source} file to write the regenerated class back to, and a per-class opaque-body remap table
     * (target key &rarr; source key) fed to the write side for relocated bodies.
     * Engine-internal; not part of the handler-facing {@link Context} contract.
     * <p>
     * Three flavours share one shape. An <b>entered/{@code classesDir} neighbor</b> entry is registered
     * around a class read from bytecode under {@code classesDir}: it carries a non-null original
     * {@code model}, non-null {@code originalBytes} (the opaque-body copy source) and a non-null
     * {@code source} to write back to, and is changed only once {@link #edit()} is called. A <b>created</b>
     * entry ({@link #created}) is a brand-new, from-scratch class: it has NO original model and NO original
     * bytes (a from-scratch class has no opaque body), is born {@code changed} around an already-supplied
     * builder, and so {@code model}/{@code originalBytes} are {@code null}. A <b>classpath</b> entry
     * ({@link #classpath}) is registered around a class read from the run's compile classpath
     * (a dependency jar, when absent from {@code classesDir}): it carries a non-null {@code model} and
     * {@code originalBytes} exactly like the first flavour, but NO {@code source} (there is nowhere under
     * this build's own output to write it back to) and is {@link #readOnly} — {@link #edit()} on it fails
     * fast rather than ever creating a builder, so it can never become {@code changed} and {@code source}'s
     * {@code null} is never dereferenced by the write side. Every null-bearing field is read only on the
     * path where it is guaranteed present (see {@link #currentModel()} / {@link #edit()}).
     */
    static final class Entry {

        @Nullable private final KekropClass<?> model;

        private final byte @Nullable [] originalBytes;

        /**
         * The {@code .class} file the regenerated class is written back to, or {@code null} for a
         * {@link #readOnly} classpath entry — there is no writable location for a class this
         * build does not itself compile. Only ever read for a {@code changed} entry ({@link ClassWorld
         * #writeBack}), and a classpath entry can never become changed ({@link #edit()} fails fast first),
         * so the {@code null} case is unreachable there in practice; {@code @Nullable} states that
         * precisely rather than papering over it with a fabricated path.
         */
        @Nullable private final Path source;

        /**
         * Whether this entry was resolved from the run's compile classpath rather than {@code classesDir}
         * — it lives in a jar this build does not produce, so it can never be edited or written
         * back. {@code false} for every entered/{@code classesDir}-neighbor/created entry;
         * {@link #edit()} checks this first and fails fast when {@code true}.
         */
        private final boolean readOnly;

        /**
         * The builder for this class, created on the first {@link #edit()} call (or supplied up front for a
         * {@link #created} entry) and reused on every subsequent call so a handler's edits accumulate into
         * one builder. {@code null} until then (never {@code null} for a created entry).
         */
        private KekropClassBuilder<?, ?, ?> builder;

        /**
         * Whether this entry was born changed by construction — a {@link #created}, from-scratch class,
         * where the act of creation itself is the change. {@code false} for every
         * entered/{@code classesDir}-neighbor/{@link #classpath} entry: for those, {@link #changed()}
         * derives the answer from the builder's own {@link KekropClassBuilder#isMutated()} instead
         * — requesting a builder via {@link #edit()} marks nothing by itself.
         */
        private final boolean bornChanged;

        /**
         * The per-class opaque-body remap table: for each relocated opaque body, its <b>target</b> key
         * (the {@code name + descriptor} it is emitted under, i.e. the helper) mapped to its <b>source</b>
         * key (the {@code name + descriptor} it is copied from in the original bytes). Populated by
         * {@link ClassWorld#relocateBodyToHelper} and handed to the write side. Purely
         * engine-internal — the model never sees it (model&perp;bytecode); empty for a class with no relocation,
         * which makes the write path identical to today's non-relocating behaviour.
         */
        @NotNull private final Map<String, String> opaqueSourceRemap = new LinkedHashMap<>();

        private Entry(
                @NotNull KekropClass<?> model,
                byte @NotNull [] originalBytes,
                @NotNull Path source) {
            this.model = Objects.requireNonNull(model, "model");
            this.originalBytes = Objects.requireNonNull(originalBytes, "originalBytes");
            this.source = Objects.requireNonNull(source, "source");
            this.readOnly = false;
            this.bornChanged = false;
        }

        /**
         * Constructs a <b>created</b> entry for a brand-new, from-scratch class: born {@code changed} around
         * the supplied builder, with no original model and no original bytes.
         */
        private Entry(@NotNull KekropClassBuilder<?, ?, ?> builder, @NotNull Path source) {
            this.model = null;
            this.originalBytes = null;
            this.source = Objects.requireNonNull(source, "source");
            this.builder = Objects.requireNonNull(builder, "builder");
            this.bornChanged = true;
            this.readOnly = false;
        }

        /**
         * Constructs a <b>classpath</b>, read-only entry: a class resolved from the run's
         * compile classpath rather than {@code classesDir}. No {@code source} (nothing to write back to)
         * and {@code readOnly = true}, so {@link #edit()} fails fast rather than ever creating a builder.
         */
        private Entry(@NotNull KekropClass<?> model, byte @NotNull [] originalBytes) {
            this.model = Objects.requireNonNull(model, "model");
            this.originalBytes = Objects.requireNonNull(originalBytes, "originalBytes");
            this.source = null;
            this.readOnly = true;
            this.bornChanged = false;
        }

        /**
         * Creates a synthetic entry for a brand-new, from-scratch class. It is born CHANGED — the act of
         * creation is the change, so it lands in {@link ClassWorld#changedEntries()} with no {@link #edit()}
         * call — and carries no original model and no original bytes (a from-scratch class has no opaque body
         * to copy verbatim), so {@link #result()} / {@link #currentModel()} build straight from
         * {@code builder}. The supplied builder IS the one handed back to the creating handler, so its later
         * edits are reflected at write-back.
         *
         * @param builder the new class's builder (also returned to the handler), never {@code null}
         * @param source  the qName-derived {@code .class} path the new class is written to, never {@code null}
         * @return the created entry, never {@code null}
         */
        @NotNull
        static Entry created(@NotNull KekropClassBuilder<?, ?, ?> builder, @NotNull Path source) {
            return new Entry(builder, source);
        }

        /**
         * Creates a <b>classpath</b>, read-only entry: a neighbor resolved from the run's compile
         * classpath because it was absent from {@code classesDir}. It lives in a jar this build does not
         * produce, so {@link #edit()} on it fails fast — it can never become {@code changed} and is therefore
         * never written back. Registered exactly like a {@code classesDir} neighbor otherwise: unchanged on
         * load, absent from {@link ClassWorld#changedEntries()}.
         *
         * @param model         the neighbor's model, read via the Class-File API from the classpath resource bytes, never {@code null}
         * @param originalBytes the neighbor's original bytes (kept for symmetry with the other flavours;
         *                      never actually copied since a read-only entry never reaches the write side),
         *                      never {@code null}
         * @return the classpath entry, never {@code null}
         */
        @NotNull
        static Entry classpath(@NotNull KekropClass<?> model, byte @NotNull [] originalBytes) {
            return new Entry(model, originalBytes);
        }

        /**
         * Returns the original bytes the opaque method bodies are copied verbatim from, or {@code null} for a
         * {@link #created} entry (a from-scratch class has no opaque body); the {@code @Nullable} write
         * overload accepts the {@code null} as "no opaque body to copy".
         *
         * @return the original class bytes, or {@code null} for a created class
         */
        byte @Nullable [] originalBytes() {
            return originalBytes;
        }

        /**
         * Returns the {@code .class} file this entry writes back to, or {@code null} for a {@link #readOnly}
         * classpath entry — there is nowhere under this build's own output to write a class this
         * build does not compile. Only ever read for a {@code changed} entry, and a classpath entry can never
         * become changed ({@link #edit()} fails fast first), so the caller reading this for write-back
         * ({@code KekropEngine.writeBack}) never actually observes {@code null}.
         *
         * @return the write-back target, or {@code null} for a read-only classpath entry
         */
        @Nullable
        Path source() {
            return source;
        }

        /**
         * Returns whether this entry was resolved from the run's compile classpath rather than
         * {@code classesDir} — it lives in a jar this build does not produce, so {@link #edit()}
         * on it fails fast.
         *
         * @return {@code true} iff this is a classpath-resolved, read-only entry
         */
        boolean readOnly() {
            return readOnly;
        }

        /**
         * Records a relocated opaque body in this class's remap table: {@code targetKey} (the
         * {@code name + descriptor} the body is emitted under — the helper) maps to {@code sourceKey} (the
         * {@code name + descriptor} the body is copied from in the original bytes — the original method).
         * Called by {@link ClassWorld#relocateBodyToHelper} after the type-variable and collision guards
         * pass.
         *
         * @param targetKey the helper's {@code name + descriptor} (as emitted), never {@code null}
         * @param sourceKey the original method's {@code name + descriptor} (in the original bytes), never {@code null}
         */
        void recordRemap(@NotNull String targetKey, @NotNull String sourceKey) {
            opaqueSourceRemap.put(
                    Objects.requireNonNull(targetKey, "targetKey"),
                    Objects.requireNonNull(sourceKey, "sourceKey"));
        }

        /**
         * Returns this class's opaque-body remap table (target key &rarr; source key) for the write side.
         * Empty for a class with no relocation, in which case the write is identical to the non-relocating
         * path. The returned map is the live internal table; the sole caller ({@code KekropEngine.writeBack})
         * only reads it and hands it to the {@code kekrop-bytecode} write overload.
         *
         * @return the per-class opaque-body remap, never {@code null} (empty when nothing was relocated)
         */
        @NotNull
        Map<String, String> opaqueSourceRemap() {
            return opaqueSourceRemap;
        }

        /**
         * Returns whether this class is changed and must be written back: born changed (a {@link #created},
         * from-scratch class), <b>or</b> a builder exists and it was actually
         * mutated ({@link KekropClassBuilder#isMutated()}). Requesting a builder via
         * {@link #edit()} without ever calling a mutator on it — a handler that looks and declines — no
         * longer marks anything by itself; a {@link #readOnly} classpath entry can never reach either
         * disjunct ({@link #edit()} fails fast before a builder can exist), so it stays unchanged exactly as
         * before.
         *
         * @return {@code true} iff this entry must be written back
         */
        boolean changed() {
            return bornChanged || (builder != null && builder.isMutated());
        }

        /**
         * Returns the builder for this class, creating it on first call. Subsequent calls return the same
         * instance so chained handler edits accumulate, not reset. Merely requesting the builder does not
         * mark the class changed by itself — {@link #changed()} reads the builder's own
         * {@link KekropClassBuilder#isMutated()} instead, so a handler that requests a builder and never
         * calls a mutator on it leaves the class unwritten.
         *
         * @return the shared builder for this class, never {@code null}
         * @throws EngineException if this entry is {@link #readOnly} — resolved from the run's
         *                         compile classpath, a dependency jar this build does not produce, so it can
         *                         never be edited or written back; a fail-fast, never a silent no-op and
         *                         never a write that later vanishes
         */
        @NotNull
        KekropClassBuilder<?, ?, ?> edit() {
            if (readOnly) {
                // Checked BEFORE anything else, so a read-only entry never creates a builder — a
                // silent
                // no-op or a write that disappears at write-back would both be worse than this loud
                // rejection. model is guaranteed non-null here: every readOnly entry is the
                // classpath
                // flavour, which always carries a real model (never the created-entry flavour).
                throw new EngineException(
                        "cannot edit neighbor "
                                + Objects.requireNonNull(model, "model").getQName()
                                + ": it was resolved from the compile classpath (a dependency jar), not from this "
                                + "build's own classesDir, so it can never be written back — read-only");
            }
            if (builder == null) {
                // First edit request: seed a builder from the existing structure (the model's
                // copy-constructor). This no longer marks the class changed by itself — the
                // copy constructor never calls a mutator, so the fresh builder's isMutated() stays
                // false
                // until the handler actually mutates it. A null builder is only reachable for an
                // entered/neighbor entry, which always carries a non-null model — a created entry
                // is born
                // with a non-null builder — so requireNonNull documents that invariant.
                builder = Objects.requireNonNull(model, "model").createBuilder();
            }
            return builder;
        }

        /**
         * Returns the model to write back: the built result of the accumulated edits when a builder exists,
         * otherwise the original model untouched. Same value as {@link #currentModel()}; this name marks
         * the write-at-end call site, that one the handler-facing read.
         *
         * @return the resulting class model, never {@code null}
         */
        @NotNull
        KekropClass<?> result() {
            return currentModel();
        }

        /**
         * Returns this entry's <b>current</b> model — the accumulated state once a builder exists,
         * otherwise the untouched original. When a builder exists, it builds a fresh snapshot of the
         * in-progress builder; {@link KekropClassBuilder#build()} is non-destructive (it copies and seals
         * copies, leaving the builder mutable) and idempotent, so calling it on every read is safe and a
         * later handler's {@link Context#currentClass()} reflects an earlier handler's edits on the same
         * class. The selector is deliberately "does a builder exist", not "is the class changed":
         * under the new definition a class is unchanged between {@link #edit()} and its first
         * mutation, and this must still hand back the live builder's accumulated state during that window,
         * not the stale original.
         * <p>
         * Crucially this is a pure read: it inspects {@code builder} directly and never calls {@link #edit()},
         * so observing the accumulated model does NOT create a builder and does NOT mark the class changed —
         * only a mutator called on an already-requested builder does that.
         *
         * @return the entry's current model, never {@code null}
         */
        @NotNull
        KekropClass<?> currentModel() {
            if (builder != null) {
                return builder.build();
            }
            // No builder yet: always an entered/neighbor entry, registered around a non-null model
            // — a
            // created entry is born with a non-null builder.
            return Objects.requireNonNull(model, "model");
        }
    }
}
