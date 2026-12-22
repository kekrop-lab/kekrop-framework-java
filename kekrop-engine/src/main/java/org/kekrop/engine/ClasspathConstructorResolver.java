package org.kekrop.engine;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.bytecode.BytecodeException;
import org.kekrop.bytecode.BytecodeMapper;
import org.kekrop.bytecode.type.TypeErasure;
import org.kekrop.bytecode.type.TypeMapper;
import org.kekrop.bytecode.write.ConstructorResolver;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.expression.new_.NewExpression;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.method.constructor.KekropConstructor;

/**
 * The classpath-backed {@link ConstructorResolver} the engine supplies to the write-side SPI seam
 * (BYTECODE-CREATION-5): it answers whether a
 * generated {@code new T(...)} expression's synthesised constructor descriptor actually names a
 * constructor {@code T} declares, so the emit-time check {@code ExpressionEmitter#emitNew} added stays
 * inert (PERMISSIVE, {@link ConstructorResolver#PERMISSIVE}) only when nobody supplies a real
 * implementation &mdash; wiring one is this class's whole job.
 * <p>
 * <b>Mechanics deliberately mirror {@link ClasspathExternalCallResolver} (this release's own repeated
 * failure mode, is a second, subtly different resolution path).</b> The target type's
 * {@code .class} is read off the run's class loader as a plain resource
 * ({@code classLoader.getResourceAsStream(ownerInternalName + ".class")}) &mdash; the same no-classload
 * pattern as {@link ClasspathExternalCallResolver}, {@link ClassWorld#loadNeighbor} and
 * {@link UnhandledTriggerDiagnostic} &mdash; and turned into the Kekrop model through the {@code kekrop-bytecode}
 * facade ({@link BytecodeMapper#read(byte[])}); the target type is never classloaded.
 * <p>
 * <b>No {@link org.kekrop.bytecode.DeclaredMethodProbe}-style bypass is needed here (unlike the handling in
 * {@link ClasspathExternalCallResolver}).</b> {@code ClassModelVisitor} builds a constructor's parameter
 * types directly from the classfile's own erased descriptor (the concrete-member read, the
 * {@code "<init>"} branch) and never overwrites them with a decoded generic {@code signature} the way it
 * does for an ordinary method's declared types at {@code build()} time &mdash; a constructor's own generic
 * type parameters live on the *class*, not the {@code <init>} descriptor, so there is no
 * signature-decoded-over-the-erased-form trap to guard against for a constructor. The model's own
 * {@link KekropPlainClass#getConstructorList()} is therefore read directly.
 * <p>
 * <b>Honest coverage &mdash; stated up front, not left to be discovered from a defect report.</b>
 * The investigation named three cases for the type being constructed:
 * <ul>
 * <li><b>A JDK or dependency type</b> &mdash; always resolvable via the ordinary class loader delegation
 * chain (the exact shape of the original defect: {@code java.util.HashMap}/{@code java.util.ArrayList}). This
 * is the case its own oracle exercises end-to-end.</li>
 * <li><b>A neighbour already compiled to {@code classesDir} before this run started</b> (unmodified this
 * run) &mdash; resolves through the identical classpath read, since {@code classesDir} is part of the
 * run's own compile classpath ({@link EngineInput#classLoader()}, the same assumption
 * {@link ClasspathExternalCallResolver} already rests on).</li>
 * <li><b>A freshly generated sibling class, not yet flushed to disk this run</b> &mdash; {@code
 * KekropEngine#writeBack} writes each changed entry to disk one at a time, in registration order; a
 * sibling registered (entered or {@code createClass}d) <em>after</em> the class currently being
 * emitted has no {@code .class} resource on the run's class loader yet, so its owner read comes back
 * absent even though the construction may be perfectly legitimate. <b>This case is knowingly
 * skipped, not resolved</b> (see below) &mdash; there is no ordering-independent way to see it without
 * reading the run's own in-memory {@link ClassWorld} state, which this resolver deliberately does not
 * do, to keep exactly one resolution mechanism (this release's own repeated lesson).</li>
 * </ul>
 * A fourth boundary, <b>the target reads as something other than a
 * {@link KekropPlainClass}</b> (a record, enum, interface or annotation). The read side only ever populates
 * a constructor list for a plain class ({@code ClassModelVisitor}'s concrete-member
 * kind-gate) &mdash; a record's canonical constructor, in particular, is not modeled on read at all &mdash; so
 * this resolver cannot answer for one and does not try.
 * <p>
 * <b>Both unresolvable cases above &mdash; an absent owner and an owner the model cannot describe
 * constructors for &mdash; return {@code true} (the check is skipped, permissively), never {@code false} and
 * never a thrown failure.</b> This is a deliberate divergence from {@link ClasspathExternalCallResolver},
 * which fails fast on an absent/unresolvable owner: that resolver fills a <em>mandatory</em> seam
 * ({@link org.kekrop.bytecode.write.ExternalCallResolver#FAIL_FAST} is the only alternative, and a caller that
 * reaches an external call with no resolver at all has already opted out of ever succeeding). A
 * {@link ConstructorResolver}, by contrast, is additive and opt-in by design &mdash; its own default is
 * {@link ConstructorResolver#PERMISSIVE}, not a fail-fast (see that interface's own class javadoc for why)
 * &mdash; so a case this resolver genuinely cannot see must fall back to that same permissive behaviour
 * rather than manufacture a false build failure: "a resolver that rejects a legitimate construction because
 * it could not find the type is worse than no resolver". A malformed {@code .class} that
 * <em>is</em> present, by contrast, is a real defect on the classpath, not an absence, and still fails fast
 * with a located {@link EngineException} &mdash; exactly like {@link ClasspathExternalCallResolver}'s own
 * malformed-owner handling.
 * <p>
 * <b>Wired unconditionally by {@link KekropEngine#run}.</b> Every production write-back call supplies a
 * real instance of this class, built from the same {@link EngineInput#classLoader()} the run's
 * {@link ClasspathExternalCallResolver} is built from &mdash; see that method's own comment for why no
 * configuration reaches the emitter with {@link ConstructorResolver#PERMISSIVE} silently.
 * <p>
 * <b>Per-run state, naturally scoped.</b> An instance is constructed per run from that run's class loader
 * ({@code new ClasspathConstructorResolver(classLoader)}), so its memo &mdash; each owner internal name's
 * parsed model &mdash; is per-run by construction, so each owner is read and parsed at most once
 * (ENGINE-CONSTRUCTOR-8). Not thread-safe: the engine pass is single-threaded.
 */
public final class ClasspathConstructorResolver implements ConstructorResolver {

    private static final String CLASS_RESOURCE_SUFFIX = ".class";

    @NotNull private final ClasspathBytesCache classpath;

    @NotNull private final BytecodeMapper mapper = new BytecodeMapper();

    /**
     * Per-run cache of each owner internal name's parsed model, so a given target type's {@code .class} is
     * resolved and read at most once across the whole run. Only a successful read is memoized; an absent
     * owner is re-attempted (a cheap {@code null} resource lookup) on every call, exactly like
     * {@link ClasspathExternalCallResolver}'s own owner memo.
     */
    @NotNull private final Map<String, KekropClass<?>> classMemo = new HashMap<>();

    /**
     * Builds a per-run resolver reading target types through {@code classLoader}.
     *
     * @param classLoader the run's class loader, used to resolve a constructed type's own {@code .class}
     *                    resource by {@code getResourceAsStream}; never {@code null}
     * @throws NullPointerException if {@code classLoader} is {@code null}
     */
    public ClasspathConstructorResolver(@NotNull ClassLoader classLoader) {
        this(new ClasspathBytesCache(Objects.requireNonNull(classLoader, "classLoader")));
    }

    /**
     * Builds a per-run resolver reading target types through the run's shared classpath-bytes cache
     * (ENGINE-CLASSPATH-2), so a class another resolver already read is not read again.
     *
     * @param classpath the run's shared cache, never {@code null}
     * @throws NullPointerException if {@code classpath} is {@code null}
     */
    ClasspathConstructorResolver(@NotNull ClasspathBytesCache classpath) {
        this.classpath = Objects.requireNonNull(classpath, "classpath");
    }

    /**
     * Checks the descriptor against the constructors of the constructed type read from the run's classpath.
     * It answers {@code true} (check skipped, never a false rejection) when the owner is absent from the
     * classpath or is not a plain class, as described in this class's own Javadoc.
     *
     * @param newExpression     the object-creation expression being lowered, never {@code null}
     * @param ownerInternalName the JVM internal name of the type being constructed, never {@code null}
     * @param descriptor        the synthesised constructor descriptor, never {@code null}
     * @return {@code false} only when the owner is a plain class that was read and declares no constructor
     *         with exactly this descriptor
     * @throws EngineException      if the owner's {@code .class} is present but cannot be read or is malformed
     * @throws NullPointerException if any argument is {@code null}
     */
    @Override
    public boolean exists(
            @NotNull NewExpression newExpression,
            @NotNull String ownerInternalName,
            @NotNull String descriptor) {
        Objects.requireNonNull(newExpression, "newExpression");
        Objects.requireNonNull(ownerInternalName, "ownerInternalName");
        Objects.requireNonNull(descriptor, "descriptor");

        KekropClass<?> owner = readClassOrNull(ownerInternalName);
        if (owner == null) {
            // Owner absent from the run's class loader: either genuinely off the classpath, or (the
            // documented gap, this class's own javadoc) a sibling created/mutated this same run and
            // not yet
            // flushed to disk. Either way, skip rather than reject — a false build failure is worse
            // than an
            // inert check for a case this resolver cannot see (ConstructorResolver's own
            // PERMISSIVE-by-default contract).
            return true;
        }
        if (!(owner instanceof KekropPlainClass plainOwner)) {
            // The read side only populates a constructor list for a plain class — a record,
            // enum, interface or annotation target reads with no constructor list to check against.
            // Skip
            // rather than falsely reject a legitimate construction this resolver simply cannot see.
            return true;
        }
        for (KekropConstructor constructor : plainOwner.getConstructorList()) {
            if (descriptorOf(constructor, plainOwner).equals(descriptor)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Assembles a constructor's {@code (params)V} JVM descriptor from its own parameter list, over the erasure of
     * the generic types the model carries (ENGINE-CONSTRUCTOR-9).
     */
    @NotNull
    private static String descriptorOf(
            @NotNull KekropConstructor constructor, @NotNull KekropPlainClass owner) {
        StringBuilder descriptor = new StringBuilder("(");
        for (KekropMethodParameter parameter : constructor.getParameterList()) {
            descriptor.append(
                    TypeMapper.toDescriptor(
                            TypeErasure.erase(
                                    parameter.getType(), List.of(owner.getTypeParameterList()))));
        }
        return descriptor.append(")V").toString();
    }

    /**
     * Resolves {@code ownerInternalName}'s {@code .class} through the run's class loader and reads it once
     * into the model, memoized per run. Returns {@code null} when the resource is absent (the loader does
     * not serve it) so the caller can tell "not on the classpath (yet)" apart from a hard read failure.
     *
     * @return the owner's memoized model, or {@code null} if the {@code .class} resource is absent
     * @throws EngineException if the resource stream cannot be read, or the {@code .class} is malformed /
     *                         unsupported (a located failure naming the offending owner) — a malformed
     *                         classfile is a real defect, never treated the same as an absent one
     */
    @Nullable
    private KekropClass<?> readClassOrNull(@NotNull String ownerInternalName) {
        KekropClass<?> cached = classMemo.get(ownerInternalName);
        if (cached != null) {
            return cached;
        }
        String resource = ownerInternalName + CLASS_RESOURCE_SUFFIX;
        byte[] classBytes;
        // The shared cache reads the target type as a resource (NOT classloading) and never links
        // it.
        try {
            classBytes = classpath.read(ownerInternalName);
            if (classBytes == null) {
                return null;
            }
        } catch (IOException e) {
            throw new EngineException(
                    "failed to read constructed type "
                            + ownerInternalName
                            + " from the build classpath (resource "
                            + resource
                            + ")",
                    e);
        }
        KekropClass<?> model;
        try {
            model = mapper.read(classBytes);
        } catch (BytecodeException e) {
            throw new EngineException(
                    "failed to read constructed type "
                            + ownerInternalName
                            + " into the model: malformed or unsupported .class",
                    e);
        }
        classMemo.put(ownerInternalName, model);
        return model;
    }
}
