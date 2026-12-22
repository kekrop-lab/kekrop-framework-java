package org.kekrop.engine;

import java.util.List;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.KekropClassBuilder;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;

/**
 * The handler's mediator to the class currently being processed.
 * <p>
 * This is the minimal, behavior-free contract: read the class model, or request a builder to edit
 * it — for the class being handled ({@link #currentClass()} / {@link #editClass()}) or for any
 * <b>neighbor</b> reached by qualified name ({@link #neighbor(String)} / {@link #editNeighbor(String)}),
 * or create a <b>brand-new</b> class from scratch ({@link #createClass(String)}). Neighbor access loads
 * on demand and never moves the cursor; {@link #createClass(String)} registers a from-scratch class that
 * is changed from creation and written back at the end of the run.
 * <p>
 * The model types are generic ({@link KekropClass} over its method kind; {@link KekropClassBuilder}
 * over its class/method/self kinds). The context returns wildcard-parameterized types because it
 * does not know the concrete kind of the class being handled; a handler that knows its target kind
 * narrows via a cast to the concrete builder (e.g. {@code KekropPlainClassBuilder}).
 */
public interface Context {

    /**
     * Returns the read-only model of the class currently being handled, reflecting this run's
     * accumulated edits: if an earlier handler already edited this same class, its additions are
     * visible here.
     * <p>
     * Reading the model does <b>not</b> mark the class as changed. Requesting a builder via
     * {@link #editClass()} does not mark it either — only actually calling a mutator on
     * the returned builder does.
     * <p>
     * <b>Unavailable from {@link Handler#runComplete(Context)}.</b> There is no "current" class once the
     * single per-class pass has finished — a correct implementation fails fast rather than
     * silently returning a class left over from the pass (the production implementor throws
     * {@link IllegalStateException}).
     *
     * @return the current class model, never {@code null}
     * @throws IllegalStateException in the production implementor, when called from
     *                               {@link Handler#runComplete(Context)}, where no class is current
     */
    @NotNull
    KekropClass<?> currentClass();

    /**
     * Returns a builder for editing the class currently being handled.
     * <p>
     * Requesting the builder does <b>not</b>, by itself, mark the class as changed — a
     * handler that calls this to inspect the class and then leaves the builder untouched leaves the
     * class unwritten. The class is marked changed in the engine's change-tracking, and so written back
     * at the end, only once a mutator is actually called on the returned builder.
     * <p>
     * <b>Unavailable from {@link Handler#runComplete(Context)}</b> — see {@link #currentClass()}'s own note.
     *
     * @return a builder for the current class, never {@code null}
     * @throws IllegalStateException in the production implementor, when called from
     *                               {@link Handler#runComplete(Context)}, where no class is current
     */
    @NotNull
    KekropClassBuilder<?, ?, ?> editClass();

    /**
     * Returns the read-only model of a <b>neighbor</b> class — any other class, named by its qualified
     * name — loading it on demand, first from the engine's compiled-output folder ({@code classesDir}) and,
     * only when absent there, from the run's compile classpath instead (<b>fallback, never
     * replacement</b>: a {@code classesDir} hit always wins). Either way the neighbor is read via the Class-File API only —
     * this never classloads it (see {@link #editNeighbor(String)}'s classpath caveat for what that source
     * change means for editing). As with {@link #currentClass()}, the returned model reflects this run's
     * accumulated edits on that neighbor: if an earlier handler already edited it via
     * {@link #editNeighbor(String)}, those additions are visible here.
     * <p>
     * Reading a neighbor does <b>not</b> mark it changed. Requesting its builder via
     * {@link #editNeighbor(String)} does not mark it either — only actually mutating that
     * builder does, and only when the neighbor is eligible — see there. Reading also does <b>not</b> move
     * the cursor —
     * {@link #currentClass()} / {@link #editClass()} keep acting on the class being handled. A neighbor
     * whose qualified name equals the handled (or an already-reached) class resolves to the one shared
     * model, so reads and edits across both names stay consistent.
     *
     * @param qName the canonical binary qualified name of the neighbor (e.g. {@code pkg.Outer$Inner}),
     *              never {@code null}
     * @return the neighbor's current model, never {@code null}
     * @throws EngineException if the neighbor's {@code .class} is absent from both the compiled-output
     *                         folder and the compile classpath, or fails to read from wherever it was found
     *                         (a located failure naming the neighbor)
     */
    @NotNull
    KekropClass<?> neighbor(@NotNull String qName);

    /**
     * Returns a builder for editing a <b>neighbor</b> class, named by its qualified name, loading it on
     * demand exactly as {@link #neighbor(String)} does — {@code classesDir} first, the compile classpath
     * only as a fallback. The driving scenario: a handler on {@code Outer} reaches and edits
     * {@code Outer$Inner}.
     * <p>
     * As with {@link #editClass()}, requesting the builder does <b>not</b>, by itself, mark the neighbor
     * changed — only actually calling a mutator on the returned builder does, and only
     * <b>for a {@code classesDir}-resolved neighbor</b>, marking it in the engine's change-tracking so it
     * is written back at the end. A neighbor resolved from the compile classpath lives in a jar this build does not
     * produce, so it is <b>read-only</b>: this method fails fast with an {@link EngineException} explaining
     * why, rather than silently no-opping or accepting a write that later vanishes. It does <b>not</b> move
     * the cursor — {@link #currentClass()} / {@link #editClass()} keep acting on the class being handled. A
     * neighbor whose qualified name equals the handled (or an already-reached) class resolves to the one
     * shared builder, so it is written back exactly once.
     *
     * @param qName the canonical binary qualified name of the neighbor (e.g. {@code pkg.Outer$Inner}),
     *              never {@code null}
     * @return a builder for the neighbor, never {@code null}
     * @throws EngineException if the neighbor's {@code .class} is absent from both the compiled-output
     *                         folder and the compile classpath, if it fails to read from wherever it was
     *                         found (a located failure naming the neighbor), or if it was resolved from the
     *                         compile classpath (read-only)
     */
    @NotNull
    KekropClassBuilder<?, ?, ?> editNeighbor(@NotNull String qName);

    /**
     * Creates a <b>brand-new</b> class from scratch under the given qualified name and returns the
     * concrete {@link KekropPlainClassBuilder} that builds it — the returned builder <i>is</i> the new
     * class's builder, so editing it builds the new class.
     * <p>
     * Unlike {@link #editClass()} / {@link #editNeighbor(String)}, which edit a class read from bytecode,
     * a created class is born from nothing: it has no opaque body, and it is <b>changed from creation</b>
     * (the act of creating it is the change — no further call is needed), so the engine writes it back at
     * the end of the run. Its {@code .class} is written to the {@code qName}-derived path under the
     * engine's compiled-output folder, creating its package folder if absent.
     * <p>
     * The new class is created {@code public} by default (so it can be loaded and invoked from other
     * packages); a handler may narrow its access on the returned builder.
     *
     * @param qName the fully qualified name of the new class (e.g. {@code pkg.Generated}), never {@code null}
     * @return the builder for the new class, never {@code null}
     * @throws EngineException if a class with this qualified name is already registered this run (entered,
     *                         loaded as a neighbor, or already created), or if a compiled {@code .class}
     *                         already exists at the {@code qName}-derived path in the compiled-output folder
     *                         (so creating it would overwrite an existing class) — a name collision
     */
    @NotNull
    KekropPlainClassBuilder createClass(@NotNull String qName);

    /**
     * Registers a build-output resource that is <b>not</b> a class — a named file at {@code path},
     * relative to the engine's compiled-output folder, carrying {@code content} verbatim. Unlike
     * {@link #createClass(String)}, which builds a class the model/write pipeline lowers to bytecode,
     * this is a raw byte sink: the driving case is a handler that generates a non-class artifact — an
     * OpenAPI or AsyncAPI document, for instance — and needs somewhere in the build output to put it.
     * <p>
     * <b>{@code path} must be relative to the compiled-output folder, and must resolve <i>inside</i>
     * it</b> — never blank, never absolute (a form like {@code "/etc/something"} or
     * {@code "C:\Windows\something"}), and never one whose {@code ..} segments make it resolve
     * <i>outside</i> the compiled-output folder once normalized (a segment that merely cancels out
     * within it, e.g. {@code "foo/../bar"}, is fine — only an actual escape is rejected). Each of these
     * is a fail-fast {@link EngineException} naming the offending path, checked before either collision
     * check below; a handler never gets to write outside the folder the engine is scoped to.
     * <p>
     * Every registered resource is materialized at the very <b>end</b> of the run, the same point the
     * engine writes back every changed class (write-once-at-end) — nothing is written to disk before the
     * whole pass has completed. A registration itself, however, is validated <b>immediately</b>: the
     * collision checks below run at the point of the call, not deferred to materialization time, so a
     * colliding call fails fast and the failure propagates out of the handler that made it, aborting the
     * run before write-back is ever reached.
     * <p>
     * <b>What that guarantees, precisely — narrower than a whole-run atomicity promise.</b>
     * A registration-time failure (a collision, an invalid path) always throws
     * before anything is written this run, classes or resources alike — that part is unconditional. It
     * does <b>not</b> mean the whole run is all-or-nothing once materialization itself has started: a
     * genuine I/O failure partway through {@code KekropEngine}'s end-of-run write-back (a real
     * disk-full or permission error, not a collision) can still leave an earlier changed class or
     * registered resource from the <i>same</i> run already on disk, since neither the class write-back
     * loop nor this resource write-back loop rolls back what it already wrote before the failure. This is
     * not new to resource registration — the class write-back loop has had the identical characteristic
     * since before this method existed — but it is worth stating plainly here rather than implying a
     * stronger guarantee than the code gives: this method's own contribution to "no partial output" is
     * that a registration-time rejection never lets a bad registration reach write-back at all, not that
     * write-back itself is transactional.
     * <p>
     * <b>Registering the same {@code path} twice is a collision, unconditionally — never
     * last-writer-wins and never merged</b>, whatever the two contents are and whether both calls come
     * from the same handler instance or two different ones. It fails fast with an {@link EngineException}
     * naming the path both registrations share (the {@link #createClass(String)} collision rule is the
     * precedent this follows, message shape included, on-disk check included: a {@code path} that already
     * exists on disk under the compiled-output folder is rejected the same way, closing the identical
     * order-dependent hole {@link #createClass(String)}'s own on-disk check closes for a class).
     * <p>
     * <b>Consequence for a handler dispatched over many classes that must produce ONE document</b> (the
     * driving case: an OpenAPI/AsyncAPI generator whose annotation is matched once per REST-endpoint
     * class it walks): this method offers no accumulate-across-registrations mode. Such a handler MUST
     * accumulate the document's content itself — as state held on the handler instance, which is created
     * once and reused for every dispatch this run ({@code HandlerLoader}) — and call this method exactly
     * once, with the complete content, from whichever single call site it controls. A second call for the
     * same path is always rejected, even from the same handler instance with byte-identical content; there
     * is no "the last one wins" or "the same handler may re-register" exception.
     *
     * @param path    the resource's path, relative to the compiled-output folder (e.g.
     *                {@code "META-INF/kekrop/openapi.json"}) — never {@code null}, never blank, never
     *                absolute, and never one that resolves outside the compiled-output folder
     * @param content the resource's raw bytes, copied verbatim to the materialized file, never
     *                {@code null} — defensively cloned at the point of this call: mutating the array the
     *                caller passed in after this method returns has no effect on what is later
     *                materialized, since the stored state is a copy, not the same array
     * @throws EngineException if {@code path} is blank, absolute, or resolves outside the compiled-output
     *                         folder; if a resource was already registered this run under this
     *                         (resolved) path; or if a file already exists at the {@code path}-derived
     *                         location in the compiled-output folder (a collision, naming the path both
     *                         share)
     * @throws NullPointerException if {@code path} or {@code content} is {@code null}
     * @throws UnsupportedOperationException in this default implementation, always: only the production
     *                                       implementor supports resource registration
     */
    default void registerResource(@NotNull String path, byte @NotNull [] content) {
        // No Context implementor outside the production ClassWorld supports resource registration —
        // several other modules' test fixtures implement Context without this capability (an
        // additive,
        // non-breaking growth, mirroring log()'s own default). None of them ever
        // calls this method, so failing loud here — rather than silently no-opping — is the safe
        // default
        // for the one implementor that never overrides it.
        throw new UnsupportedOperationException(
                "this Context implementation does not support resource registration");
    }

    /**
     * Registers a build-time-ONLY diagnostic/bookkeeping artifact — bytes describing this build itself,
     * never copied into the compiled-output folder and therefore <b>never packaged into the consumer's
     * own jar</b> (the driving case,
     * {@code ForgottenEntryOracle}'s own current-model snapshot, was found landing inside {@code
     * target/classes} — and therefore inside the packaged jar — via {@link #registerResource(String,
     * byte[])}, which is deliberately {@code classesDir}-scoped and packaged; this method is the
     * feature-agnostic escape for a handler that explicitly does NOT want that).
     * <p>
     * Written to a build directory OUTSIDE the compiled-output folder — a sibling directory named {@code
     * kekrop} ({@code classesDir.resolveSibling("kekrop")}), the SAME sibling {@code
     * GeneratedOutputManifest} already writes its own bookkeeping file into — never a second,
     * competing bookkeeping directory. For a real Maven module this lands under {@code target/kekrop/},
     * sibling to {@code target/classes}; see this method's own engine-doc decision (facts {@code
     * ENGINE-ARTIFACT-5}, {@code ENGINE-ARTIFACT-6}) for the full "why reuse this directory, why no manifest
     * tracking" record.
     * <p>
     * <b>No collision guard beyond overwrite-own-output — deliberately narrower than {@link
     * #registerResource(String, byte[])}'s own unconditional-collision contract, and the whole point of
     * moving this OUT of {@code classesDir}.</b> Nothing written here is ever packaged, never read by
     * anything but this same capability's own future calls, and carries no compiler-original bytes a
     * {@code PristineStore}-style mechanism would ever need to protect — so a second call this SAME run
     * for the SAME {@code relativePath}, or a pre-existing file already there from an EARLIER run over the
     * same working directory, is simply overwritten with the latest content, never rejected. Consequently
     * this artifact needs no {@code GeneratedOutputManifest} entry at all: there is nothing here for an
     * unclean rerun to collide against, so the manifest is deliberately never consulted or updated for it.
     * <p>
     * {@code relativePath} follows the identical trust-boundary validation as {@link
     * #registerResource(String, byte[])}, resolved against the {@code kekrop} sibling directory instead of
     * {@code classesDir}: never blank, never absolute, and never one whose {@code ..} segments make it
     * resolve <i>outside</i> that directory once normalized.
     * <p>
     * Materialized at the very end of the run, the same write-once-at-end point {@link
     * #registerResource(String, byte[])}'s own resources are materialized at — nothing is written to disk
     * before the whole pass has completed.
     *
     * @param relativePath the artifact's path, relative to the {@code kekrop} sibling build directory
     *                     (e.g. {@code "schema-changes/<database name>/snapshot"}), never {@code null},
     *                     never blank, never absolute, and never one that resolves outside that directory
     * @param content      the artifact's raw bytes, copied verbatim, never {@code null} — defensively
     *                     cloned at the point of this call, the identical promise
     *                     {@link #registerResource(String, byte[])} already makes
     * @throws EngineException               if {@code relativePath} is blank, absolute, or resolves outside
     *                                       the {@code kekrop} sibling build directory once normalized
     * @throws NullPointerException          if {@code relativePath} or {@code content} is {@code null}
     * @throws UnsupportedOperationException in this default implementation, always: only the production
     *                                       implementor supports build-artifact registration
     */
    default void registerBuildArtifact(@NotNull String relativePath, byte @NotNull [] content) {
        // Same "no fixture supports this" default as registerResource() above.
        throw new UnsupportedOperationException(
                "this Context implementation does not support build-artifact registration");
    }

    /**
     * Reads one raw project resource by {@code path} — a file the current build's own
     * {@code process-resources} step already copied into the engine's compiled-output folder
     * ({@code classesDir}), such as a declarative {@code src/main/resources} artifact a handler needs at
     * build time (for example a per-database change-log tree). This is the READ-ONLY
     * counterpart of {@link #registerResource(String, byte[])}: never a {@code .class} file read through
     * {@link #neighbor(String)}'s Class-File API path, and never a classload.
     * <p>
     * {@code path} is relative to {@code classesDir} — the same root {@link #registerResource} resolves
     * against, and the same trust-boundary validation applies: never blank, never absolute, and never one
     * whose {@code ..} segments make it resolve <b>outside</b> {@code classesDir} once normalized (a
     * segment that merely cancels out within it, e.g. {@code "foo/../bar"}, is fine). Each of these is a
     * fail-fast {@link EngineException} naming the offending path.
     * <p>
     * <b>Absence is data, never an exception.</b> A well-formed {@code path} that does not resolve to an
     * existing, readable regular file returns {@code null} — whether nothing exists there at all, or the
     * path names a directory instead of a file. A genuine I/O failure reading a file that DOES exist is a
     * fail-fast {@link EngineException} naming the path, so a caller can tell "no such resource" apart
     * from "a real build-time read failure" by the exception alone.
     * <p>
     * <b>Scope: the project's own compiled-output folder ONLY — see this method's own engine-doc decision
     * (facts {@code ENGINE-RESOURCE-17}, {@code ENGINE-RESOURCE-18}) for the "jar-packaged classpath entries are not
     * covered" limitation and why a handler can never observe a resource belonging to the handler/plugin
     * realm this way.</b> Unlike {@link #neighbor(String)}'s classpath fallback, this method
     * never falls back to the run's compile classpath (a dependency jar) — resolution is always relative
     * to {@code classesDir} alone, never any classloader's own delegation chain.
     *
     * @param path the resource's path, relative to the compiled-output folder, never {@code null}, never
     *             blank, never absolute, and never one that resolves outside the compiled-output folder
     * @return the resource's raw bytes, or {@code null} if no such resource exists there (including a
     *         path that names a directory, not a file)
     * @throws EngineException if {@code path} is blank, absolute, or resolves outside the compiled-output
     *                         folder, or if reading an existing file at that path fails
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws UnsupportedOperationException in this default implementation, always: only the production
     *                                       implementor supports resource reads
     */
    default byte @Nullable [] readResource(@NotNull String path) {
        // Same "no fixture supports this" default as registerResource() above — none of the other
        // modules' Context test fixtures ever calls this method either.
        throw new UnsupportedOperationException(
                "this Context implementation does not support resource reads");
    }

    /**
     * Lists the resource names <b>directly</b> under {@code directoryPath} in the engine's compiled-output
     * folder ({@code classesDir}) — files and subdirectories alike, each by its bare name (no path prefix,
     * no marker distinguishing one kind from the other; a caller that needs to tell them apart recurses
     * with this same method, or calls {@link #readResource(String)} and reads a {@code null} result as
     * "not a file"). Never recursive — a subdirectory's own contents are not walked. Driving case:
     * discovering a build's own declarative resource tree one level at a time — which named
     * subdirectories exist under a fixed resource root, then which files exist under each.
     * <p>
     * <b>Deterministic order.</b> The returned list is sorted lexicographically by name — never the raw,
     * platform-dependent directory-listing order — so two runs over the same tree, on any OS, produce the
     * identical list.
     * <p>
     * <b>Absence is data, never an exception.</b> A {@code directoryPath} that does not resolve to an
     * existing directory — nothing there at all, or a path naming an ordinary file instead — returns an
     * empty list, exactly like an existing, genuinely empty directory. The same path validation as
     * {@link #readResource(String)} applies (never blank, never absolute, never an escape out of
     * {@code classesDir}); a genuine I/O failure listing an existing directory is a fail-fast
     * {@link EngineException} naming the path.
     * <p>
     * Same scope limit as {@link #readResource(String)} — {@code classesDir} only, never the run's compile
     * classpath (a dependency jar's own resources are never listed) and never the handler/plugin realm.
     *
     * @param directoryPath the directory's path, relative to the compiled-output folder, never
     *                      {@code null}, never blank, never absolute, and never one that resolves outside
     *                      the compiled-output folder
     * @return the sorted, bare names of every file/subdirectory directly under {@code directoryPath},
     *         never {@code null}; empty when the directory does not exist, is not a directory, or is
     *         genuinely empty
     * @throws EngineException if {@code directoryPath} is blank, absolute, or resolves outside the
     *                         compiled-output folder, or if listing an existing directory fails
     * @throws NullPointerException if {@code directoryPath} is {@code null}
     * @throws UnsupportedOperationException in this default implementation, always: only the production
     *                                       implementor supports resource listing
     */
    @NotNull
    default List<@NotNull String> listResourceNames(@NotNull String directoryPath) {
        // Same "no fixture supports this" default as readResource() above.
        throw new UnsupportedOperationException(
                "this Context implementation does not support resource listing");
    }

    /**
     * Reads every copy of one resource that the run's compile classpath holds <b>outside</b> the project's
     * own compiled-output folder — a dependency jar or a reactor module's output directory — each with the
     * classpath entry it came from. This is the dependency-side counterpart of {@link #readResource(String)},
     * which by design never sees a dependency (facts {@code ENGINE-RESOURCE-16}, {@code ENGINE-RESOURCE-17}).
     * <p>
     * Only the classpath the run was given is searched (the project's compile or test classpath); the
     * handler/plugin realm that hosts the build tooling is never searched. The compiled-output folder
     * itself is skipped: it is the project's own output, read through {@link #readResource(String)}. The
     * resource is read as raw bytes — nothing is classloaded or executed.
     * <p>
     * <b>Absence is data.</b> A resource no dependency holds yields an empty list. The order follows the
     * classpath order. A genuine I/O failure reading a resource that exists is a fail-fast {@link
     * EngineException} naming it.
     *
     * @param path the resource's name as a class loader sees it (for example {@code
     *             "META-INF/services/some.Spi"}), relative, using {@code /} separators; never {@code null},
     *             never blank, never absolute, and without a {@code ..} segment
     * @return one entry per dependency classpath entry that holds the resource, never {@code null}
     * @throws EngineException      if {@code path} is blank, absolute or holds a {@code ..} segment, if the
     *                              run's class loader is not a {@code URLClassLoader} (its own entries cannot
     *                              be told apart from its parents'), or if a found resource cannot be read
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws UnsupportedOperationException in this default implementation, always: only the production
     *                                       implementor supports classpath resource reads
     */
    @NotNull
    default List<@NotNull ClasspathResource> readClasspathResources(@NotNull String path) {
        // Same "no fixture supports this" default as readResource() above.
        throw new UnsupportedOperationException(
                "this Context implementation does not support classpath resource reads");
    }

    /**
     * Returns the declared methods of the class currently being handled that carry the <b>running
     * handler's</b> annotation, each paired with the matched annotation instance on it, in declaration
     * order — the handler's <b>member targets</b>.
     * <p>
     * The engine lets a handler fire when its annotation sits on a method rather than the class; this method
     * hands that already-selected handler <b>which</b> method triggered it and the annotation instance,
     * so it can act on the right target and read the annotation's parameters (via
     * {@link org.kekrop.model.ast.annotation.KekropAnnotation#getValues()}). It is the member view; the
     * class-level trigger annotation stays reachable via {@code currentClass().getAnnotationMap()}.
     * <p>
     * The list is <b>empty</b> when the handler was triggered at class level only (or otherwise not via a
     * method) — <b>including</b> from {@link Handler#runComplete(Context)}, which runs outside
     * the per-class dispatch loop and so carries no trigger of its own. Matching is by annotation
     * <b>name</b> only — the engine never classloads the user's annotation — and the triggers are computed
     * from the entered (original) model the dispatch matched on, so the trigger set cannot drift from the
     * dispatch decision. The returned list is unmodifiable.
     *
     * @return the triggering methods paired with their matched annotation, in declaration order, never
     *         {@code null} (empty for a class-level-only trigger)
     */
    @NotNull
    List<MethodTrigger> triggeringMethods();

    /**
     * Relocates the opaque body of a declared plain {@code method} of the class currently being handled
     * into a renamed <b>helper</b> method — the write-side primitive of the method-body-opacity
     * <b>delegation</b> transform (BYTECODE-OPACITY-2, {@code FRAMEWORK-OPACITY-4}). This is how a handler
     * changes body-level behavior without ever editing the inside of an existing body (there is no
     * decompiler): the existing body is moved <b>verbatim</b>, as one unit, under {@code helperName}, which
     * <b>frees the original name</b> so the handler can then add a freshly generated wrapper (built as model
     * AST, added through {@link #editClass()}) that delegates to the helper.
     * <p>
     * Concretely the operation, on the class being handled:
     * <ol>
     *   <li>removes {@code method} from the class model (a purely structural removal — the model carries no
     *       relocation/opacity concept, so the model&perp;bytecode invariant stays intact);</li>
     *   <li>adds a helper method under {@code helperName} with the <b>same signature and modifiers</b>, whose
     *       body is the same opaque block carried over verbatim;</li>
     *   <li>records the relocation in the run's engine-internal per-class remap table, so the write side
     * copies the original body's raw bytecode under the helper's header; and</li>
     * <li>marks the class changed — unlike a bare {@link #editClass()} request, this
     *       operation always calls real mutators on the builder it requests, so the class is genuinely
     *       changed by the time this call returns.</li>
     * </ol>
     * After the call the original name is free; the handler adds its wrapper via the normal builder path.
     * <p>
     * <b>Constructors and static initializers are structurally out of scope (ENGINE-RELOCATION-9).</b> The
     * parameter type is {@link KekropPlainMethod}, which neither {@code KekropConstructor} nor
     * {@code KekropStaticInitializer} is, so no runtime guard is needed (delegation limit, BYTECODE-OPACITY-2).
     * <p>
     * <b>Plain classes only (v1).</b> The {@link KekropPlainMethod} parameter type does <b>not</b> imply the
     * class being handled is plain: {@code KekropEnum}, {@code KekropInterface} and {@code KekropRecord} all
     * extend {@code KekropClass<KekropPlainMethod>}, so their declared methods are {@link KekropPlainMethod}
     * too and a member-level dispatch could reach this operation on such a class. The bytecode write side, however,
     * copies the verbatim opaque body only for a plain class, so relocating on a non-plain kind would silently
     * drop the body at write-back. It is therefore <b>rejected fail-fast</b> with a diagnostic naming the class
     * kind. Body-wrapping on enum/interface/record is a later slice.
     * <p>
     * <b>Non-generic signatures only (v1, user-approved 2026-07-12).</b> The remap key is the method's
     * {@code name + descriptor}; the engine derives the descriptor itself via the public
     * {@code TypeMapper.toDescriptor}, which supports erased, non-generic types only. A method whose
     * parameter or return type is a type variable is therefore <b>rejected fail-fast</b> (the descriptor key
     * cannot be formed, and the engine must never produce a wrong key). Generic-signature body-wrapping is a
     * later slice.
     * <p>
     * <b>Recursion caveat (v1, accepted — not fixed; ENGINE-RELOCATION-10).</b> The moved body's calls are not
     * rewritten, so a self-recursive original re-enters the wrapper (BYTECODE-OPACITY-11,
     * {@code FRAMEWORK-OPACITY-8}).
     *
     * @param method     the declared plain method of the class being handled whose opaque body is relocated,
     *                   never {@code null}
     * @param helperName the name of the renamed helper the body is moved into (e.g. the {@code $original}
     *                   scheme), never {@code null}
     * @throws EngineException if the class being handled is not a plain class (enum/interface/record
     *                         body-wrapping is unsupported in v1 — the plain-classes-only caveat above), or if
     *                         a method named {@code helperName} with the same descriptor already exists on the
     *                         class (a collision — the operation never silently overwrites or shadows a
     *                         method), or if {@code method}'s signature carries a type variable so its
     *                         descriptor key cannot be derived (the non-generic-only v1 caveat above)
     */
    void relocateBodyToHelper(@NotNull KekropPlainMethod method, @NotNull String helperName);

    /**
     * Returns the framework's own build-time operational log for this run, giving a handler
     * a place to surface a non-fatal, build-should-know-about-it condition — e.g. the {@code
     * KekropEntity} hierarchy walk ending unresolved — without failing the build.
     * <p>
     * This is a {@code default} method so the addition is non-breaking
     * (additive-by-contract): every existing {@link Context} implementor, test fixtures included, compiles
     * unchanged and simply inherits the console default. {@code ClassWorld}, the production implementor,
     * overrides it to return the engine's actual per-run {@link EngineLog} (the same log a custom {@code
     * KekropEngine(EngineLog)} injects), so a handler's WARN reaches wherever that run's log routes to
     * (console, or a capturing test fixture).
     *
     * @return the build-time log to write to, never {@code null}
     */
    @NotNull
    default EngineLog log() {
        return EngineLog.console();
    }

    /**
     * Returns the object this engine run holds for {@code key}, creating it through {@code factory} on the
     * first call for that key. This is the run-scoped state shared by every handler of one run (facts {@code ENGINE-RUNSTATE-1} to {@code ENGINE-RUNSTATE-5}).
     * <p>
     * Why it exists: handlers are separate instances and the engine gives them no other shared place, so
     * state of a whole run (e.g. routes gathered per class and emitted once at the end) would otherwise need
     * static mutable state.
     * <p>
     * Get-or-create: the first call for a {@code key} stores what {@code factory} returns; every later call
     * with the same {@code key} in the same run returns that same instance and does not call the factory.
     * The instance is the same in every handler, in every {@link Handler#handle(Context)} call and in
     * {@link Handler#runComplete(Context)}. A new run starts empty: nothing survives into another run.
     * Different key classes address independent objects, so unrelated handler families collide only by
     * sharing a key class.
     * <p>
     * Thread-safety: the store is single-threaded. The engine drives all handlers sequentially on one thread,
     * and the store is neither synchronized nor safe for concurrent use; the returned object's own
     * thread-safety is the caller's.
     * <p>
     * Why a {@code default} method: the {@link Context} SPI grows additively (ENGINE-SPI-3). This default
     * throws rather than returning a fresh object, so a handler run on a {@link Context} that does not
     * support run scope fails loud instead of silently losing state. {@code ClassWorld}, the production
     * implementor, overrides it; every other implementor, test doubles included, inherits the throw.
     *
     * @param key     the class token identifying the state, never {@code null}
     * @param factory creates the object on the first call for {@code key}, never {@code null}; must not
     *                return {@code null}; not called again for a key that already has an object in this run
     * @param <T>     the type of the run-scoped object
     * @return the run-scoped object for {@code key}, never {@code null}; the same instance on every call
     *         for that key within the run
     * @throws UnsupportedOperationException in this default implementation, always; the message names the
     *                                       implementing class (ENGINE-RUNSTATE-6)
     * @throws NullPointerException          in {@code ClassWorld}, if {@code key} or {@code factory} is
     *                                       {@code null}
     * @throws EngineException               in {@code ClassWorld}, if {@code factory} returns {@code null}
     *                                       (the message names the key; nothing is stored for the key)
     */
    @NotNull
    default <T> T runState(@NotNull Class<T> key, @NotNull Supplier<? extends T> factory) {
        // Same "no fixture supports this" default as registerResource() above.
        throw new UnsupportedOperationException(
                getClass().getName() + " does not support run-scoped state (Context#runState)");
    }
}
