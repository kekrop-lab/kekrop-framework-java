package org.kekrop.engine;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.bytecode.BytecodeException;
import org.kekrop.bytecode.BytecodeMapper;
import org.kekrop.bytecode.DeclaredMethod;
import org.kekrop.bytecode.DeclaredMethodProbe;
import org.kekrop.bytecode.type.TypeMapper;
import org.kekrop.bytecode.write.ExternalCallResolver;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.interface_.KekropInterface;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.expression.methodinv.ExternalMethodInvocationExpression;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;

/**
 * The classpath-backed {@link ExternalCallResolver} the engine supplies to the write-side SPI seam
 * (BYTECODE-CALLS-1). It answers the one question the
 * model deliberately cannot: which JVM invoke opcode an {@link ExternalMethodInvocationExpression}
 * lowers to.
 * <p>
 * <b>How it resolves, without classloading.</b> An external invocation node names a foreign owner type
 * and a method, but carries <i>no</i> {@code static} flag and no "owner is an interface" mark &mdash;
 * the model "cannot lie" about a method it does not own. The truth lives in the owner's {@code .class},
 * which this resolver reads off the build classpath through the run's {@link ClassLoader} via
 * {@code classLoader.getResourceAsStream(internalName + ".class")} &mdash; the same no-classload pattern
 * as {@link UnhandledTriggerDiagnostic} and {@link ClassWorld#loadNeighbor}. The bytes are turned into
 * the Kekrop model through the {@code kekrop-bytecode} facade ({@link BytecodeMapper#read(byte[])}); the
 * foreign type is never classloaded (architecture invariant, {@code FRAMEWORK-MATCHING-2}).
 * <p>
 * <b>Lookup &amp; walk-up.</b> The method is matched by name <i>and</i> the JVM descriptor built from the
 * node's parameter and return types (so a name match with the wrong descriptor is not a match). When the
 * owner does not declare it, the resolver walks up the superclass / superinterface chain &mdash; reading
 * each supertype's {@code .class} the same way &mdash; until the method is found.
 * <p>
 * <b>Matching is against the classfile's own descriptor, never a re-derived one.</b> A
 * candidate's JVM descriptor comes from {@link DeclaredMethodProbe#declaredMethods(byte[])} &mdash; the
 * {@code kekrop-bytecode} facade's model-free peek at each {@code MethodModel} header, taken verbatim, before
 * any generic {@code Signature} is decoded. This is deliberate: the {@link KekropClass} model built by
 * {@link BytecodeMapper#read(byte[])} <i>overwrites</i> a generic method's erased parameter/return types
 * with the decoded signature (a type variable such as {@code E} replacing {@code java.lang.Enum}), so
 * re-deriving a descriptor from that model throws for exactly the methods this resolver most needs to
 * match. Reading the compiler's own answer instead means no erasure rule is re-implemented, and a
 * candidate can never be silently skipped for an unreadable signature &mdash; there is nothing left to
 * throw. The model is still used for the owner-kind check and the superclass/interface walk described
 * above, neither of which this defect touched.
 * <p>
 * <b>Kind derivation (ENGINE-EXTERNAL-2).</b> Once found, the kind follows the found method and the
 * <i>owner type named at the call site</i>. An external constructor ({@code <init>}) or a
 * {@code private} method is out of
 * scope ({@code invokespecial}-style dispatch) and fails fast &mdash; as is a <b>static method
 * declared on an interface</b> ({@link #findInHierarchy}'s own Javadoc has the full JVMS rationale):
 * the write side always emits a {@code STATIC} kind as {@code invokestatic} with
 * {@code itf=false}, which is invalid once the constant-pool owner is an interface. A non-static
 * ({@code default}) interface method carries no such trap: it resolves to {@code INTERFACE} exactly like
 * an abstract one, and {@code invokeinterface} dispatches a default method the same way.
 * <p>
 * <b>Located failures.</b> The call-site owner's absence or malformation surfaces as a
 * {@link EngineException} naming the offending owner; a missing method (once the owner is found)
 * surfaces as a located failure too, mirroring the neighbor-loader wrap in {@link ClassWorld#loadNeighbor}.
 * During the supertype walk-up: an absent supertype {@code .class} merely ends that branch, but a
 * malformed one (present but unparseable) triggers the same {@code EngineException} fail-fast as a
 * malformed call-site owner. A {@code java.base} type such as {@code java.lang.Object} <b>is</b> served, so
 * an {@code Object}-owned external call resolves for real (ENGINE-EXTERNAL-17). The best-effort walk-up
 * is there for a supertype the run's
 * loader genuinely does not serve &mdash; a type off the build classpath, or a deliberately isolated loader
 * that does not delegate.
 * <p>
 * <b>Per-run state, naturally scoped.</b> An instance is constructed per run from that run's class loader
 * ({@code new ClasspathExternalCallResolver(classLoader)}), so its memo &mdash; each owner FQN's parsed
 * model plus its raw declared-method table &mdash; is per-run by construction: a given owner's
 * {@code .class} is read and parsed at most once across the whole run. Not thread-safe: the engine pass
 * is single-threaded.
 */
public final class ClasspathExternalCallResolver implements ExternalCallResolver {

    private static final String CLASS_RESOURCE_SUFFIX = ".class";

    /**
     * The JVM internal name of a constructor. An external {@code <init>} invocation is an
     * {@code invokespecial}-style dispatch, out of scope, so it fails fast before any class read.
     */
    private static final String CONSTRUCTOR_NAME = "<init>";

    /**
     * The {@code ACC_PRIVATE} bit of the JVM {@code access_flags} bitset (JVMS §4.6, Table 4.6-A) &mdash;
     * read directly off a {@link DeclaredMethod#access()}, never through the model, so no
     * {@code kekrop-bytecode} class-file dependency is needed here beyond the facade's own public types.
     */
    private static final int ACC_PRIVATE = 0x0002;

    /** The {@code ACC_STATIC} bit of the JVM {@code access_flags} bitset (JVMS §4.6, Table 4.6-A). */
    private static final int ACC_STATIC = 0x0008;

    @NotNull private final ClasspathBytesCache classpath;

    @NotNull private final BytecodeMapper mapper = new BytecodeMapper();

    /**
     * The {@code kekrop-bytecode} facade's model-free peek at a class's declared methods &mdash;
     * used instead of re-deriving a candidate's descriptor from the {@link KekropClass} model, which
     * overwrites a generic method's erased types with its decoded signature (see this class's own
     * Javadoc).
     */
    @NotNull private final DeclaredMethodProbe methodProbe = new DeclaredMethodProbe();

    /**
     * Per-run cache of each owner FQN's parsed model plus its raw declared-method table, so a given
     * external class's {@code .class} is resolved and read at most once across the whole run (the
     * walk-up reads supertypes through the same cache). Only successful reads are memoized; an absent
     * supertype is skipped, not cached.
     */
    @NotNull private final Map<String, OwnerInfo> classMemo = new HashMap<>();

    /**
     * Builds a per-run resolver reading external classes through {@code classLoader}.
     *
     * @param classLoader the run's class loader, used to resolve an external owner's (and its supertypes')
     *                    own {@code .class} resource by {@code getResourceAsStream}; never {@code null}
     * @throws NullPointerException if {@code classLoader} is {@code null}
     */
    public ClasspathExternalCallResolver(@NotNull ClassLoader classLoader) {
        this(new ClasspathBytesCache(Objects.requireNonNull(classLoader, "classLoader")));
    }

    /**
     * Builds a per-run resolver reading external classes through the run's shared classpath-bytes cache
     * (ENGINE-CLASSPATH-2), so a class another resolver already read is not read again.
     *
     * @param classpath the run's shared cache, never {@code null}
     * @throws NullPointerException if {@code classpath} is {@code null}
     */
    ClasspathExternalCallResolver(@NotNull ClasspathBytesCache classpath) {
        this.classpath = Objects.requireNonNull(classpath, "classpath");
    }

    /**
     * One owner's memoized read: the {@link KekropClass} model (used only for the owner-kind check and
     * the superclass/interface walk, {@link #supertypesOf}) alongside the classfile's own declared
     * methods, name/descriptor/access taken verbatim off the class file (used for matching). Both are
     * built from the same bytes, in the same {@link #readClassOrNull} call, so the two never disagree
     * about which class they describe.
     */
    private record OwnerInfo(
            @NotNull KekropClass<?> model, @NotNull List<DeclaredMethod> declaredMethods) {}

    /**
     * Derives the invoke kind by finding the called method on the run's classpath (kind derivation and the
     * walk-up are described in this class's own Javadoc). A {@code super} receiver follows the obligation in
     * {@link ExternalCallResolver#resolve}.
     *
     * @param invocation the external method invocation being lowered, never {@code null}
     * @return {@code STATIC} for a static method, otherwise {@code INTERFACE} when the call-site owner is an
     *         interface and {@code VIRTUAL} when it is not; never {@code null}
     * @throws EngineException      if the call is an external constructor invocation ({@code <init>}); if its
     *                              parameter or return types do not map to a JVM descriptor; if the call-site
     *                              owner is absent from the classpath or its {@code .class} is malformed; if
     *                              no method with the call's name and descriptor exists on the owner or any
     *                              readable supertype; or if the method found is {@code private} or is a
     *                              static method declared on an interface
     * @throws NullPointerException if {@code invocation} is {@code null}
     */
    @NotNull
    @Override
    public ExternalCallKind resolve(@NotNull ExternalMethodInvocationExpression invocation) {
        Objects.requireNonNull(invocation, "invocation");

        String ownerFqn = invocation.getOwnerType().getName();
        String methodName = invocation.getMethodName();

        // Fail fast on <init>: an external constructor invocation is invokespecial, out of scope.
        // No
        // class read is needed to reject it, so this short-circuits before touching the classpath.
        if (CONSTRUCTOR_NAME.equals(methodName)) {
            throw new EngineException(
                    "cannot resolve external call "
                            + ownerFqn
                            + "."
                            + methodName
                            + ": an external constructor invocation (invokespecial) is not supported: the resolver does not lower it");
        }

        String descriptor = targetDescriptor(invocation, ownerFqn, methodName);

        // The call-site owner MUST exist on the build classpath: its absence (or a malformed
        // .class) is a
        // hard, located failure. Supertypes read during the walk-up are best-effort (see
        // findInHierarchy).
        OwnerInfo owner = readClassOrNull(ownerFqn);
        if (owner == null) {
            throw new EngineException(
                    "cannot resolve external call "
                            + ownerFqn
                            + "."
                            + methodName
                            + ": no .class for owner '"
                            + ownerFqn
                            + "' on the build classpath");
        }
        // invokeinterface is selected by the symbolic owner named at the call site, not by where
        // the method
        // is declared, so the interface decision is taken on the call-site owner before any
        // walk-up.
        boolean ownerIsInterface = owner.model() instanceof KekropInterface;

        DeclaredMethod method = findInHierarchy(owner, methodName, descriptor, ownerFqn);
        if (method == null) {
            throw new EngineException(
                    "cannot resolve external call "
                            + ownerFqn
                            + "."
                            + methodName
                            + ": no method '"
                            + methodName
                            + "' with descriptor "
                            + descriptor
                            + " found on '"
                            + ownerFqn
                            + "' or any of its supertypes on the build classpath");
        }

        // A private external method is invokespecial-style dispatch, out of scope.
        if ((method.access() & ACC_PRIVATE) != 0) {
            throw new EngineException(
                    "cannot resolve external call "
                            + ownerFqn
                            + "."
                            + methodName
                            + ": a private external method (invokespecial) is not supported: the resolver does not lower it");
        }

        if ((method.access() & ACC_STATIC) != 0) {
            return ExternalCallKind.STATIC;
        }
        return ownerIsInterface ? ExternalCallKind.INTERFACE : ExternalCallKind.VIRTUAL;
    }

    /**
     * Finds the first method matching {@code name} + {@code descriptor} on {@code owner} or, failing that,
     * anywhere up its superclass / superinterface chain. The walk is breadth-first over the type
     * hierarchy, reading each supertype's {@code .class} through the same memoized loader; an absent
     * supertype—one the run's loader does not serve—simply ends that branch, allowing the walk to continue
     * and eventually surface a located "method not found" error if no other supertype declares it. A
     * malformed supertype {@code .class} (present but unparseable), conversely, throws {@code EngineException}
     * immediately, fail-fast, just like a malformed call-site owner. A {@code java.base} supertype does not
     * encounter the absent-resource exit on JDK 9+: bootstrap delegation serves it from the {@code jrt}
     * image, so the walk reaches {@code java.lang.Object}'s declared methods (e.g. {@code toString}). The
     * absent-supertype exit is taken only for a type genuinely off the run's classpath, or under a
     * deliberately isolated loader that does not delegate upward. A branch also ends for a reason unrelated
     * to read failure: {@link #supertypesOf} contributes no supertypes for a class kind other than a plain
     * class or an interface, so the walk stops at such a type even when its {@code .class} was read without
     * trouble.
     * <p>
     * <b>A static method found declared directly on an interface is out of scope.</b>
     * The constant-pool reference this resolver's caller ultimately emits for a {@code STATIC} kind is
     * always {@code itf=false} ({@code kekrop-bytecode}'s {@code ExpressionEmitter} computes the interface flag
     * only from {@code ExternalCallKind.INTERFACE}, never from {@code STATIC}) &mdash; a
     * {@code CONSTANT_Methodref} whose {@code class_index} names an interface violates JVMS §4.4.2, and
     * {@code invokestatic} on a static interface method requires the interface-flagged
     * {@code CONSTANT_InterfaceMethodref} form instead (JVMS §6.5). Before the probe-based matching this combination was
     * unreachable ({@code ClassModelVisitor} dropped every concrete interface member from the model); the
     * classfile-level probe has no such restriction, so it must be rejected explicitly here &mdash; the same
     * fail-fast idiom already used for {@code <init>} and {@code private} &mdash; rather than resolving to a
     * kind the write side cannot honor. Checked at the node the method is actually found on (not only the
     * call-site's own named owner), so a static method reached via a superinterface walked from a
     * <em>class</em> owner is caught too, not only the direct-interface-owner case.
     *
     * @return the matching method, or {@code null} if none exists in the reachable hierarchy
     * @throws EngineException if the match found is a static method declared on an interface
     */
    @Nullable
    private DeclaredMethod findInHierarchy(
            @NotNull OwnerInfo owner,
            @NotNull String name,
            @NotNull String descriptor,
            @NotNull String ownerFqn) {
        Set<String> visited = new HashSet<>();
        Deque<OwnerInfo> worklist = new ArrayDeque<>();
        worklist.add(owner);
        while (!worklist.isEmpty()) {
            OwnerInfo current = worklist.poll();
            if (!visited.add(current.model().getQName())) {
                // A diamond (a type reachable by two paths) is visited once; this also guards
                // against cycles.
                continue;
            }
            DeclaredMethod found = findDeclared(current.declaredMethods(), name, descriptor);
            if (found != null) {
                if ((found.access() & ACC_STATIC) != 0
                        && current.model() instanceof KekropInterface) {
                    throw new EngineException(
                            "cannot resolve external call "
                                    + ownerFqn
                                    + "."
                                    + name
                                    + ": '"
                                    + current.model().getQName()
                                    + "."
                                    + found.name()
                                    + "' is a static "
                                    + "method declared on an interface (invokestatic on a static interface method "
                                    + "requires an interface-flagged constant-pool reference this resolver does not "
                                    + "yet emit) — not supported by this resolver");
                }
                return found;
            }
            for (String supertype : supertypesOf(current.model())) {
                if (visited.contains(supertype)) {
                    continue;
                }
                OwnerInfo supertypeInfo = readClassOrNull(supertype);
                if (supertypeInfo != null) {
                    worklist.add(supertypeInfo);
                }
            }
        }
        return null;
    }

    /**
     * Returns the method declared directly on this owner matching {@code name} + {@code descriptor}, or
     * {@code null} if none &mdash; a plain scan over {@code declaredMethods} (the
     * {@link DeclaredMethodProbe} output), comparing the classfile's own erased descriptor string
     * directly. Unlike the model-derived lookup this replaces, nothing here is re-derived or rebuilt, so
     * there is no unsupported-shape failure to catch: every declared method's descriptor is, by
     * definition, a well-formed JVM descriptor the compiler already wrote.
     */
    @Nullable
    private static DeclaredMethod findDeclared(
            @NotNull List<DeclaredMethod> declaredMethods,
            @NotNull String name,
            @NotNull String descriptor) {
        for (DeclaredMethod candidate : declaredMethods) {
            if (candidate.name().equals(name) && candidate.descriptor().equals(descriptor)) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * The supertype FQNs of {@code type}: the superclass (when present) and implemented interfaces of a
     * plain class, or the extended interfaces of an interface. Other class kinds contribute none (out of
     * scope as external-call owners), ending the walk.
     */
    @NotNull
    private static List<String> supertypesOf(@NotNull KekropClass<?> type) {
        List<String> supertypes = new ArrayList<>();
        if (type instanceof KekropPlainClass plainClass) {
            KekropComplexType superClass = plainClass.getSuperClassType();
            if (superClass != null) {
                supertypes.add(superClass.getName());
            }
            for (KekropComplexType iface : plainClass.getInterfaceList()) {
                supertypes.add(iface.getName());
            }
        } else if (type instanceof KekropInterface iface) {
            for (KekropComplexType superInterface : iface.getInterfaceList()) {
                supertypes.add(superInterface.getName());
            }
        }
        return supertypes;
    }

    /**
     * Resolves {@code fqn}'s {@code .class} through the run's class loader and reads it once into both the
     * model and the raw declared-method table, memoized together per run. Returns {@code null}
     * when the resource is absent (the loader does not serve it) so callers can distinguish "not on the
     * classpath" from a hard read failure.
     *
     * @return the owner's memoized info, or {@code null} if the {@code .class} resource is absent
     * @throws EngineException if the resource stream cannot be read, or the {@code .class} is malformed /
     *                         unsupported (a located failure naming the offending owner)
     */
    @Nullable
    private OwnerInfo readClassOrNull(@NotNull String fqn) {
        OwnerInfo cached = classMemo.get(fqn);
        if (cached != null) {
            return cached;
        }
        String resource = fqn.replace('.', '/') + CLASS_RESOURCE_SUFFIX;
        byte[] classBytes;
        // The shared cache reads the owner as a resource (NOT classloading) and never links it. A
        // null
        // result means the type is not on the run's classpath — reported as "absent" to the caller.
        try {
            classBytes = classpath.read(fqn.replace('.', '/'));
            if (classBytes == null) {
                return null;
            }
        } catch (IOException e) {
            throw new EngineException(
                    "failed to read external class "
                            + fqn
                            + " from the build classpath (resource "
                            + resource
                            + ")",
                    e);
        }
        KekropClass<?> model;
        List<DeclaredMethod> declaredMethods;
        try {
            // Same bytes, two independent kekrop-bytecode facade reads: the model (owner kind +
            // supertypes)
            // and the model-free declared-method table (the matching source). Both wrap to
            // BytecodeException identically (each parses the same input itself), so a
            // single catch covers either.
            model = mapper.read(classBytes);
            declaredMethods = methodProbe.declaredMethods(classBytes);
        } catch (BytecodeException e) {
            // Malformed / unsupported .class: mirror the neighbor-loader wrap, surfacing one
            // located
            // engine failure naming the offending owner while retaining the underlying cause.
            throw new EngineException(
                    "failed to read external class "
                            + fqn
                            + " into the model: malformed or unsupported .class",
                    e);
        }
        OwnerInfo info = new OwnerInfo(model, declaredMethods);
        classMemo.put(fqn, info);
        return info;
    }

    /** Builds the JVM method descriptor named by the invocation node, wrapping an unsupported shape. */
    @NotNull
    private static String targetDescriptor(
            @NotNull ExternalMethodInvocationExpression invocation,
            @NotNull String ownerFqn,
            @NotNull String methodName) {
        List<KekropType> parameterTypes = new ArrayList<>();
        for (KekropType parameterType : invocation.getParameterTypes()) {
            parameterTypes.add(parameterType);
        }
        try {
            return descriptor(parameterTypes, invocation.getReturnType().getType());
        } catch (BytecodeException e) {
            throw new EngineException(
                    "cannot resolve external call "
                            + ownerFqn
                            + "."
                            + methodName
                            + ": its parameter / return types do not map to a JVM descriptor",
                    e);
        }
    }

    /** Assembles a JVM method descriptor {@code (params)return} from model types via {@link TypeMapper}. */
    @NotNull
    private static String descriptor(
            @NotNull List<KekropType> parameterTypes, @NotNull KekropType returnType) {
        StringBuilder descriptor = new StringBuilder("(");
        for (KekropType parameterType : parameterTypes) {
            descriptor.append(TypeMapper.toDescriptor(parameterType));
        }
        return descriptor.append(')').append(TypeMapper.toDescriptor(returnType)).toString();
    }
}
