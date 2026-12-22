package org.kekrop.engine;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The one per-run cache of compile-classpath class-file bytes (ENGINE-CLASSPATH-1), shared by
 * {@link ClasspathExternalCallResolver}, {@link ClasspathConstructorResolver} and
 * {@link EngineClassHierarchyResolver} (ENGINE-CLASSPATH-2), so a class that two of them need is read once.
 * <p>
 * A class is read as a plain resource, {@code classLoader.getResourceAsStream(internalName + ".class")}, and is
 * never classloaded or initialized (FRAMEWORK-MATCHING-2). Only a successful read is cached: a class absent from
 * the classpath is looked up again on the next request (a cheap {@code null} resource lookup), never remembered
 * as found. Not thread-safe: the engine pass is single-threaded.
 */
final class ClasspathBytesCache {

    private static final String CLASS_RESOURCE_SUFFIX = ".class";

    @NotNull private final ClassLoader classLoader;

    @NotNull private final Map<String, byte[]> bytesByInternalName = new HashMap<>();

    /**
     * @param classLoader the run's class loader, used only to open class files as resources
     * @throws NullPointerException if {@code classLoader} is {@code null}
     */
    ClasspathBytesCache(@NotNull ClassLoader classLoader) {
        this.classLoader = Objects.requireNonNull(classLoader, "classLoader");
    }

    /**
     * Returns the bytes of the class file for {@code internalName}, reading the resource at most once per run.
     *
     * @param internalName the JVM internal name, e.g. {@code java/util/Map} or {@code com/acme/Outer$Inner}
     * @return the class-file bytes, or {@code null} when the classpath does not serve the class
     * @throws IOException if the resource exists but cannot be read; the caller wraps it with its own context
     */
    byte @Nullable [] read(@NotNull String internalName) throws IOException {
        Objects.requireNonNull(internalName, "internalName");
        byte[] cached = bytesByInternalName.get(internalName);
        if (cached != null) {
            return cached;
        }
        // getResourceAsStream (NOT classloading): the type is read as a resource and never linked.
        try (InputStream in =
                classLoader.getResourceAsStream(internalName + CLASS_RESOURCE_SUFFIX)) {
            if (in == null) {
                return null;
            }
            byte[] bytes = in.readAllBytes();
            bytesByInternalName.put(internalName, bytes);
            return bytes;
        }
    }
}
