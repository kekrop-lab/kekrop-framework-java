package org.kekrop.engine;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.bytecode.AnnotationProbe;
import org.kekrop.bytecode.BytecodeException;
import org.kekrop.bytecode.DeclaredMethod;
import org.kekrop.bytecode.DeclaredMethodProbe;
import org.kekrop.bytecode.RepeatableProbe;

/**
 * The build-time diagnostic for the worst silent-failure mode: a scanned class carries a Kekrop
 * <b>trigger</b> annotation (one whose own type is meta-annotated with {@code @KekropTrigger}) for which
 * <b>no</b> handler is loaded — almost always a forgotten handler dependency on the plugin classpath.
 * {@link KekropEngine} consults this on its cheap-path early-exit (a class carries no <i>handled</i>
 * annotation), and a marked-but-unhandled annotation surfaces as one clear WARN naming the class and the
 * annotation FQN. The same trigger recognition also serves the unmodelled-member check (ENGINE-UNMODELLED-1),
 * which shares this instance's memo and, unlike the diagnostic, fails the run.
 * <p>
 * <b>Recognition by FQN string.</b> The trigger marker is matched by the literal
 * fully-qualified name {@code "org.kekrop.api.KekropTrigger"}; the engine does <b>not</b> import
 * {@code org.kekrop.api.KekropTrigger}, does not use {@code KekropTrigger.class.getName()}, and carries no
 * production compile dependency on {@code kekrop-api}. The annotation's own {@code .class} is resolved
 * through the run's class loader and probed for the marker by name — never classloaded.
 * <p>
 * <b>Repeated triggers.</b> javac wraps a repeated annotation in its container, which carries no marker of
 * its own, so a genuine {@code @Repeatable} container of a trigger stands for its element annotation
 * ({@link #triggerNamedBy}). This is the one place that recognition lives.
 * <p>
 * <b>Best-effort: it must never fail a build that would otherwise succeed.</b> An annotation type absent
 * from the classpath ({@code getResourceAsStream} returns {@code null}) is silently skipped, and any read /
 * parse failure ({@link IOException}, {@link BytecodeException}) is swallowed as "not a trigger". The whole
 * diagnostic only ever <i>adds</i> a WARN; it never throws.
 * <p>
 * <b>Per-run state, naturally scoped.</b> An instance is built fresh per {@link KekropEngine#run} from that
 * run's handled-annotation set and class loader, so its memos are per-run by construction: a
 * {@code triggerMemo} caches each annotation FQN's is-trigger decision and {@code namedTriggerMemo} the
 * trigger each FQN stands for (each resolved once per distinct annotation), and a
 * {@code warned} set dedupes the WARN so N classes carrying the same unhandled trigger annotation
 * produce exactly one WARN, not N. Not thread-safe: the engine pass is single-threaded.
 */
public final class UnhandledTriggerDiagnostic {

    /**
     * The trigger meta-marker's fully-qualified name, held as a literal String by deliberate design: the
     * engine recognizes a Kekrop trigger annotation by this name alone and must NOT gain a compile
     * dependency on {@code kekrop-api}. It is matched against the names the
     * {@link AnnotationProbe} harvests from the annotation type's own bytecode.
     */
    private static final String TRIGGER_MARKER_FQN = "org.kekrop.api.KekropTrigger";

    private static final String CLASS_RESOURCE_SUFFIX = ".class";

    private static final String ANNOTATION_VALUE = "value";

    /** How the descriptor of a no-argument method returning an array of a reference type starts. */
    private static final String ARRAY_RETURN_PREFIX = "()[L";

    @NotNull private final AnnotationProbe probe = new AnnotationProbe();

    @NotNull private final DeclaredMethodProbe methodProbe = new DeclaredMethodProbe();

    @NotNull private final RepeatableProbe repeatableProbe = new RepeatableProbe();

    @NotNull private final Set<String> handledAnnotationNames;

    @NotNull private final ClassLoader classLoader;

    @NotNull private final EngineLog log;

    /**
     * Per-run cache of each annotation FQN's is-trigger decision, so a given annotation type's
     * {@code .class} is resolved and probed at most once across the whole run.
     */
    @NotNull private final Map<String, Boolean> triggerMemo = new HashMap<>();

    /** Per-run cache of the trigger each annotation FQN stands for, itself or as its container. */
    @NotNull private final Map<String, Optional<String>> namedTriggerMemo = new HashMap<>();

    /**
     * Per-run set of trigger FQNs already warned about, so the WARN is emitted exactly once per trigger
     * regardless of how many handler-free classes carry it, singly or repeated.
     */
    @NotNull private final Set<String> warned = new HashSet<>();

    /**
     * Builds a per-run diagnostic.
     *
     * @param handledAnnotationNames the FQNs the loaded handlers own (typically
     *                               {@link HandlerChain#handledAnnotationNames()}); a defensive copy is
     *                               taken. Never {@code null}.
     * @param classLoader            the run's class loader, used to resolve an annotation type's own
     *                               {@code .class} resource (by {@code getResourceAsStream}). Never
     *                               {@code null}.
     * @param log                    the build-time log the WARN is emitted through, never {@code null}
     * @throws NullPointerException if any argument is {@code null}
     */
    public UnhandledTriggerDiagnostic(
            @NotNull Set<String> handledAnnotationNames,
            @NotNull ClassLoader classLoader,
            @NotNull EngineLog log) {
        Objects.requireNonNull(handledAnnotationNames, "handledAnnotationNames");
        // Defensive copy: the handled set is read on every inspected class and must not change
        // underfoot.
        this.handledAnnotationNames = new HashSet<>(handledAnnotationNames);
        this.classLoader = Objects.requireNonNull(classLoader, "classLoader");
        this.log = Objects.requireNonNull(log, "log");
    }

    /**
     * Inspects the annotation names present on one handler-free class and warns once per unhandled trigger
     * annotation. Each name is resolved with {@link #triggerNamedBy}, so a {@code @Repeatable} container
     * counts as its element. A trigger for which neither it nor its container is handled yields exactly one
     * WARN naming the class locator and the element annotation FQN, after which it is added to the
     * warned-set.
     *
     * @param presentNames the annotation FQNs the probe harvested from the class, never {@code null}
     * @param classLocator the class file being inspected, named in the WARN, never {@code null}
     * @throws NullPointerException if either argument is {@code null}; no other failure is raised (an
     *                              unreadable annotation type counts as "not a trigger")
     */
    public void inspect(@NotNull Set<String> presentNames, @NotNull Path classLocator) {
        Objects.requireNonNull(presentNames, "presentNames");
        Objects.requireNonNull(classLocator, "classLocator");
        for (String fqn : presentNames) {
            if (handledAnnotationNames.contains(fqn)) {
                continue;
            }
            triggerNamedBy(fqn)
                    .filter(trigger -> !warned.contains(trigger) && !isHandled(trigger))
                    .ifPresent(trigger -> {
                        log.warn(
                                "class "
                                        + classLocator
                                        + " is annotated @"
                                        + trigger
                                        + " but no handler for it is on the plugin classpath — missing dependency?");
                        warned.add(trigger);
                    });
        }
    }

    /** Whether a loaded handler owns the trigger itself or its {@code @Repeatable} container. */
    private boolean isHandled(@NotNull String trigger) {
        return handledAnnotationNames.stream()
                .anyMatch(handled -> triggerNamedBy(handled).filter(trigger::equals).isPresent());
    }

    /**
     * Returns the trigger annotation an annotation name stands for: the name itself when its type is marked,
     * or the element type when the name is the genuine {@code @Repeatable} container of a marked one. An
     * array of triggers that the element type does not name as its container stands for nothing. Never
     * throws: an absent or unreadable type reads as "no trigger".
     *
     * @param fqn the dotted fully qualified annotation type name, never {@code null}
     * @return the trigger annotation's name, empty if {@code fqn} stands for none
     * @throws NullPointerException if {@code fqn} is {@code null}
     */
    @NotNull
    public Optional<String> triggerNamedBy(@NotNull String fqn) {
        Optional<String> known = namedTriggerMemo.get(Objects.requireNonNull(fqn, "fqn"));
        if (known == null) {
            known =
                    isTrigger(fqn)
                            ? Optional.of(fqn)
                            : repeatedElement(fqn).filter(this::isTrigger);
            namedTriggerMemo.put(fqn, known);
        }
        return known;
    }

    /**
     * The element type of a genuine {@code @Repeatable} container: {@code value()} returns an array of it,
     * and its {@code @Repeatable} names this container. Empty for any other or unreadable type.
     * <p>
     * Read with probes, never through the model: the model refuses a non-public annotation type, and such a
     * trigger repeats like any other.
     */
    @NotNull
    private Optional<String> repeatedElement(@NotNull String container) {
        try {
            byte[] containerBytes = readType(container);
            if (containerBytes == null) {
                return Optional.empty();
            }
            for (DeclaredMethod method : methodProbe.declaredMethods(containerBytes)) {
                String descriptor = method.descriptor();
                if (method.name().equals(ANNOTATION_VALUE)
                        && descriptor.startsWith(ARRAY_RETURN_PREFIX)) {
                    String element =
                            descriptor
                                    .substring(
                                            ARRAY_RETURN_PREFIX.length(), descriptor.length() - 1)
                                    .replace('/', '.');
                    byte[] elementBytes = readType(element);
                    return elementBytes != null
                                    && container.equals(repeatableProbe.containerName(elementBytes))
                            ? Optional.of(element)
                            : Optional.empty();
                }
            }
            return Optional.empty();
        } catch (IOException | BytecodeException e) {
            // Best-effort: an unreadable type is no container.
            return Optional.empty();
        }
    }

    /** The bytes of a type on the run's classpath, never classloading it; {@code null} if absent. */
    private byte @Nullable [] readType(@NotNull String fqn) throws IOException {
        try (InputStream in = classLoader.getResourceAsStream(resourceOf(fqn))) {
            return in == null ? null : in.readAllBytes();
        }
    }

    @NotNull
    private static String resourceOf(@NotNull String fqn) {
        return fqn.replace('.', '/') + CLASS_RESOURCE_SUFFIX;
    }

    /**
     * Returns the memoized is-trigger decision for {@code fqn}, resolving and probing the annotation type's
     * own {@code .class} on first encounter. The Maven plugin's check for unprocessed dependencies uses it to
     * pre-filter a constant pool (MAVEN-PLUGIN-UNPROCESSED-4). Like {@link #inspect}, it never throws (an absent
     * or unreadable type reads as "not a trigger").
     *
     * @param fqn the dotted fully qualified annotation type name, never {@code null}
     * @return {@code true} if the annotation type carries the {@code @KekropTrigger} marker
     * @throws NullPointerException if {@code fqn} is {@code null}
     */
    public boolean isTrigger(@NotNull String fqn) {
        // computeIfAbsent autoboxes to Boolean; the unbox on return is safe — the lambda never
        // yields null.
        return triggerMemo.computeIfAbsent(fqn, this::resolveIsTrigger);
    }

    /**
     * Resolves the annotation type's own {@code .class} through the run's class loader and reports whether it
     * carries the {@code @KekropTrigger} meta-marker — purely by reading bytecode, never classloading the
     * annotation.
     * <p>
     * <b>Best-effort.</b> A {@code null} resource (annotation type absent from the classpath) yields
     * {@code false} silently, and any read / parse failure ({@link IOException} from the stream,
     * {@link BytecodeException} from the probe) is swallowed as {@code false}: the diagnostic must never fail
     * a build that would otherwise succeed.
     *
     * @param fqn the annotation type's fully-qualified name, never {@code null}
     * @return {@code true} iff the type is resolvable and carries {@code @KekropTrigger}; {@code false}
     *         otherwise (absent, unreadable, or not marked)
     */
    private boolean resolveIsTrigger(@NotNull String fqn) {
        // getResourceAsStream (NOT getResource): the test oracle hides the annotation's resource by
        // returning null here, which we MUST read as "type unavailable -> silently not a trigger".
        try (InputStream in = classLoader.getResourceAsStream(resourceOf(fqn))) {
            if (in == null) {
                // Annotation type absent from the run's classpath: cannot decide, so stay silent.
                return false;
            }
            return probe.annotationNames(in.readAllBytes()).contains(TRIGGER_MARKER_FQN);
        } catch (IOException | BytecodeException e) {
            // Unreadable stream or malformed annotation bytecode: best-effort, never fail the
            // build.
            return false;
        }
    }
}
