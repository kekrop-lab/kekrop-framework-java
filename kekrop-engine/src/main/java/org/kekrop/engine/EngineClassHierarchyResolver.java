package org.kekrop.engine;

import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassHierarchyResolver;
import java.lang.classfile.ClassModel;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.constant.ClassDesc;
import java.lang.reflect.AccessFlag;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.bytecode.BytecodeException;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.annotation.KekropAnnotationClass;
import org.kekrop.model.ast.class_.enum_.KekropEnum;
import org.kekrop.model.ast.class_.interface_.KekropInterface;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.record.KekropRecord;
import org.kekrop.model.ast.type.complex.KekropComplexType;

/**
 * The {@link ClassHierarchyResolver} the engine passes in {@code WriteOptions} on every class write
 * (ENGINE-HIERARCHY-5): it answers, for a type name, the superclass and whether the type is an interface, which
 * is what the Class-File API needs to generate stack-map frames.
 * <p>
 * <b>Order (ENGINE-HIERARCHY-1).</b> The models of this run's {@link ClassWorld} first, then the compile
 * classpath through the shared {@link ClasspathBytesCache}, then the JDK; the first source that knows the type
 * answers and a later one is not consulted. A class a handler created or re-parented in the run therefore
 * answers from its model even when a {@code .class} for it exists on disk (ENGINE-HIERARCHY-2).
 * <p>
 * <b>Never classloads (ENGINE-HIERARCHY-3).</b> A classpath type is parsed from its class-file bytes read as a
 * resource; a JDK type is parsed from the platform class loader's resource, never loaded or initialized.
 * <p>
 * <b>Fail-fast (ENGINE-HIERARCHY-4).</b> A type no source knows throws a {@link BytecodeException} naming the
 * type and the class being written; it never answers {@code Object} as a guess.
 * <p>
 * One instance serves one class write (it names that class in a failure) and memoizes its own answers; build a
 * new one per written class over the same world and cache. The JDK source is the one part shared by all instances:
 * it is immutable for the run, so it is built once and caches its answers. An instance is not thread-safe.
 */
final class EngineClassHierarchyResolver implements ClassHierarchyResolver {

    private static final ClassDesc OBJECT = ClassDesc.of("java.lang.Object");
    private static final ClassDesc ENUM = ClassDesc.of("java.lang.Enum");

    @NotNull private final ClassWorld world;

    @NotNull private final ClasspathBytesCache classpath;

    @NotNull private final String classBeingWritten;

    /**
     * The JDK source: parses {@code java.base} and platform-module class files as resources. The platform
     * loader serves the JDK even when the run's own loader is isolated from it; no class is loaded. The JDK does not
     * change during a run, so one instance with its own answer cache is shared by every resolver: a JDK type is
     * parsed once for the whole run, not once per written class.
     */
    @NotNull
    private static final ClassHierarchyResolver JDK =
            ClassHierarchyResolver.ofResourceParsing(ClassLoader.getPlatformClassLoader())
                    .cached(ConcurrentHashMap::new);

    @NotNull private final Map<ClassDesc, ClassHierarchyInfo> memo = new HashMap<>();

    /**
     * @param world             the run's world, whose models are consulted first
     * @param classpath         the run's shared classpath-bytes cache
     * @param classBeingWritten the qualified name of the class being written, named in a failure
     */
    EngineClassHierarchyResolver(
            @NotNull ClassWorld world,
            @NotNull ClasspathBytesCache classpath,
            @NotNull String classBeingWritten) {
        this.world = Objects.requireNonNull(world, "world");
        this.classpath = Objects.requireNonNull(classpath, "classpath");
        this.classBeingWritten = Objects.requireNonNull(classBeingWritten, "classBeingWritten");
    }

    @Override
    @NotNull
    public ClassHierarchyInfo getClassInfo(@NotNull ClassDesc classDesc) {
        Objects.requireNonNull(classDesc, "classDesc");
        ClassHierarchyInfo known = memo.get(classDesc);
        if (known != null) {
            return known;
        }
        if (!classDesc.isClassOrInterface()) {
            throw unresolved(classDesc.descriptorString());
        }
        // "Lcom/acme/Outer$Inner;" -> internal name "com/acme/Outer$Inner", binary name
        // "com.acme.Outer$Inner".
        String descriptor = classDesc.descriptorString();
        String internalName = descriptor.substring(1, descriptor.length() - 1);
        String binaryName = internalName.replace('/', '.');

        ClassHierarchyInfo info = fromModel(binaryName);
        if (info == null) {
            info = fromClasspath(internalName, binaryName);
        }
        if (info == null) {
            info = JDK.getClassInfo(classDesc);
        }
        if (info == null) {
            throw unresolved(binaryName);
        }
        memo.put(classDesc, info);
        return info;
    }

    /** The answer from a model of this run, or {@code null} when the world does not hold the type. */
    @Nullable
    private ClassHierarchyInfo fromModel(@NotNull String binaryName) {
        KekropClass<?> model = world.modelOf(binaryName);
        if (model == null) {
            return null;
        }
        if (model instanceof KekropInterface || model instanceof KekropAnnotationClass) {
            return ClassHierarchyInfo.ofInterface();
        }
        if (model instanceof KekropEnum) {
            return ClassHierarchyInfo.ofClass(ENUM);
        }
        KekropComplexType superType =
                switch (model) {
                    case KekropPlainClass plain -> plain.getSuperClassType();
                    case KekropRecord recordModel -> recordModel.getSuperClassType();
                    default ->
                            throw new BytecodeException(
                                    "cannot resolve the hierarchy of type '"
                                            + binaryName
                                            + "' while writing class '"
                                            + classBeingWritten
                                            + "': unsupported model kind "
                                            + model.getClass().getSimpleName());
                };
        // The model carries null for the implicit java.lang.Object superclass (BYTECODE-HEADER-1);
        // java.lang.Object
        // itself has no superclass.
        if (superType == null) {
            return ClassHierarchyInfo.ofClass(
                    binaryName.equals("java.lang.Object") ? null : OBJECT);
        }
        return ClassHierarchyInfo.ofClass(ClassDesc.of(superType.getName()));
    }

    /** The answer parsed from the classpath bytes, or {@code null} when the classpath does not serve the type. */
    @Nullable
    private ClassHierarchyInfo fromClasspath(
            @NotNull String internalName, @NotNull String binaryName) {
        byte[] bytes;
        try {
            bytes = classpath.read(internalName);
        } catch (IOException e) {
            throw new BytecodeException(
                    "cannot resolve the hierarchy of type '"
                            + binaryName
                            + "' while writing class '"
                            + classBeingWritten
                            + "': its class file cannot be read from the"
                            + " compile classpath",
                    e);
        }
        if (bytes == null) {
            return null;
        }
        ClassModel parsed;
        try {
            parsed = ClassFile.of().parse(bytes);
            if (parsed.flags().has(AccessFlag.INTERFACE)) {
                return ClassHierarchyInfo.ofInterface();
            }
            return ClassHierarchyInfo.ofClass(
                    parsed.superclass().map(ClassEntry::asSymbol).orElse(null));
        } catch (RuntimeException e) {
            // A present but unparseable class file is a real defect on the classpath, not an
            // absence.
            throw new BytecodeException(
                    "cannot resolve the hierarchy of type '"
                            + binaryName
                            + "' while writing class '"
                            + classBeingWritten
                            + "': its class file on the compile classpath"
                            + " is malformed or unsupported",
                    e);
        }
    }

    @NotNull
    private BytecodeException unresolved(@NotNull String type) {
        return new BytecodeException(
                "cannot resolve the hierarchy of type '"
                        + type
                        + "' while writing class '"
                        + classBeingWritten
                        + "': it is not a model of this run, not on the compile classpath and not in"
                        + " the JDK");
    }
}
