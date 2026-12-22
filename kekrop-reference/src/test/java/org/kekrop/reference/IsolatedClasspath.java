package org.kekrop.reference;

import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * A throwaway class loader over the test's own class path whose parent is the platform loader, so every
 * kekrop class loaded through it — notably {@link References} and its static one-time load — is a
 * fresh copy, untouched by whichever other test already triggered the load in the shared JVM. That is
 * what makes "the load happens because of THIS call" observable independent of test order.
 *
 * <p>Extra entries (a scratch directory holding a {@code META-INF/services} file) are appended to the
 * class path, so a test can add a registration — or a broken services line — that only this copy sees.
 */
final class IsolatedClasspath implements AutoCloseable {

    private final URLClassLoader loader;

    IsolatedClasspath(@NotNull Path... extraEntries) throws Exception {
        String[] entries = System.getProperty("java.class.path").split(File.pathSeparator);
        List<URL> urls = new ArrayList<>();
        Arrays.stream(entries).map(IsolatedClasspath::toUrl).forEach(urls::add);
        for (Path extra : extraEntries) {
            urls.add(extra.toUri().toURL());
        }
        this.loader =
                new URLClassLoader(urls.toArray(URL[]::new), ClassLoader.getPlatformClassLoader());
    }

    private static @NotNull URL toUrl(@NotNull String entry) {
        try {
            return new File(entry).toURI().toURL();
        } catch (java.net.MalformedURLException e) {
            throw new IllegalStateException("bad class path entry: " + entry, e);
        }
    }

    @NotNull
    Class<?> load(@NotNull String className) throws ClassNotFoundException {
        return loader.loadClass(className);
    }

    /** The loader of this isolated copy. */
    @NotNull
    ClassLoader loader() {
        return loader;
    }

    /** Reads {@link Fixtures#COUNTED_KEY_CALLS} of this isolated copy — without loading any catalog. */
    int countedKeyCalls() throws Exception {
        Object counter = load(Fixtures.class.getName()).getField("COUNTED_KEY_CALLS").get(null);
        return ((java.util.concurrent.atomic.AtomicInteger) counter).get();
    }

    /**
     * Runs {@code KekropReferenceModule.init} of this isolated copy with an empty lifecycle registry.
     *
     * @throws java.lang.reflect.InvocationTargetException wrapping what {@code init} threw
     */
    void initModule() throws Exception {
        Class<?> registryClass = load("org.kekrop.lifecycle.KekropModuleRegistry");
        Object builder = registryClass.getMethod("builder").invoke(null);
        Object registry = builder.getClass().getMethod("build").invoke(builder);
        Object module = load(KekropReferenceModule.class.getName()).getConstructor().newInstance();
        module.getClass().getMethod("init", registryClass).invoke(module, registry);
    }

    @Override
    public void close() throws java.io.IOException {
        loader.close();
    }
}
