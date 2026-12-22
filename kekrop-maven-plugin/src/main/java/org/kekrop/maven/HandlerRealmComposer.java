package org.kekrop.maven;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * Maven-agnostic seam that composes the build-time <b>handler class-loader layer</b> from a list of
 * resolved handler jars.
 * <p>
 * <b>Why a separate seam.</b> The layering of loaders that carries handler codegen into the build is the
 * one piece of {@link KekropMojo}'s wiring that has nothing to do with Maven or Aether — it is pure
 * {@link URLClassLoader} construction over plain {@link Path}s. Isolating it here keeps that boundary
 * unit-testable with fabricated jars (no {@code MavenProject}, no resolver, no mocking), mirroring the
 * "Maven-agnostic core" split already used for {@link HandlerDescriptorScanner}.
 * <p>
 * <b>Layering contract (load-bearing).</b> The returned loader exposes exactly the given jars, in the
 * given order, and delegates <b>parent-first</b> to the supplied parent. In the Mojo the parent is the
 * plugin's own realm, so the {@code Handler} interface and the engine/bytecode/model types resolve to their
 * single plugin-realm copy (one class identity → no {@code ClassCastException} in {@code ServiceLoader});
 * a handler's own transitive engine/bytecode/model jars sitting on this layer are then harmless duplicates the
 * realm shadows, which is why no classpath filtering is needed. The handlers discovered through this layer
 * stay off the application runtime classpath — build-time codegen never leaks into the shipped app.
 */
public final class HandlerRealmComposer {

    private HandlerRealmComposer() {
        // Stateless factory; not instantiable.
    }

    /**
     * Builds a {@link URLClassLoader} whose URLs are exactly {@code handlerJars} (in order) and whose
     * parent is {@code parent}.
     *
     * @param handlerJars the resolved handler jars to expose, in the order they should appear on the
     *                    layer's classpath; never {@code null}
     * @param parent      the parent loader to delegate to (parent-first); never {@code null}
     * @return a new handler-layer loader; never {@code null}. The caller owns it and MUST close it.
     * @throws IOException if a jar path cannot be converted into a URL (a {@code MalformedURLException})
     */
    @NotNull
    static URLClassLoader newHandlerLayer(
            @NotNull List<Path> handlerJars, @NotNull ClassLoader parent) throws IOException {
        URL[] urls = new URL[handlerJars.size()];
        for (int i = 0; i < handlerJars.size(); i++) {
            // File -> URI -> URL is the non-deprecated path that escapes spaces/special chars
            // correctly
            // (the same idiom KekropMojo uses for the project compile classpath).
            urls[i] = handlerJars.get(i).toFile().toURI().toURL();
        }
        return new URLClassLoader(urls, parent);
    }
}
