package org.kekrop.maven;

import java.io.File;
import java.io.IOException;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.project.MavenProject;
import org.eclipse.aether.RepositorySystem;
import org.eclipse.aether.RepositorySystemSession;
import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.collection.CollectRequest;
import org.eclipse.aether.graph.Dependency;
import org.eclipse.aether.repository.RemoteRepository;
import org.eclipse.aether.resolution.ArtifactResult;
import org.eclipse.aether.resolution.DependencyRequest;
import org.eclipse.aether.resolution.DependencyResolutionException;
import org.eclipse.aether.resolution.DependencyResult;
import org.jetbrains.annotations.NotNull;

/**
 * Maven-specific seam that builds the build-time <b>handler class-loader
 * layer</b> for a project — the SAME discovery pipeline {@code KekropMojo}'s {@code generate} goal already
 * uses: scan the project's resolved artifact jars for a handler descriptor
 * ({@link HandlerDescriptorScanner}), resolve each discovered handler GAV plus its transitive closure
 * through the Maven artifact resolver, and compose them into one {@link URLClassLoader} layer via
 * {@link HandlerRealmComposer}.
 * <p>
 * <b>Extracted so a second goal reuses this exact pipeline, never a second, drifting copy of it.</b>
 * {@code seal-schema-changes} discovers a handler-contributed
 * {@code org.kekrop.engine.ReleaseAction} <i>the identical way</i> {@code generate} discovers a
 * {@code Handler} — the design record's own "discovered the same way handlers are"
 * (fact {@code MAVEN-PLUGIN-RELEASE-7}) — so both Mojos call
 * this one class rather than each carrying their own Aether resolution logic. {@code KekropMojo} itself
 * delegates here too, so there is exactly one place this
 * discovery-and-resolve sequence is implemented.
 */
final class HandlerLayerBuilder {

    private HandlerLayerBuilder() {}

    /**
     * Builds the handler layer for {@code project}: discovers every handler descriptor off the project's
     * own resolved dependencies, resolves each handler GAV (+ transitives) via the Maven artifact resolver,
     * and composes them into one {@link URLClassLoader} parented on {@code parent}.
     * <p>
     * <b>Order matters:</b> the discovered handlers are version-checked against the plugin
     * (MAVEN-PLUGIN-DISCOVERY-17) <i>before</i> anything is resolved, so a mismatch fails fast with a clear
     * message instead of a resolver error or a linkage error later. Every goal that builds the layer
     * ({@code generate}, {@code generate-test}, {@code seal-schema-changes}) therefore fails the same way.
     * The mismatch message starts with the stable prefix {@value HandlerVersionCheck#MESSAGE_PREFIX}.
     *
     * @param project    the project being built, never {@code null} — {@code project.getArtifacts()} must
     *                   already be resolved (any {@code requiresDependencyResolution} at or above {@code
     *                   ResolutionScope.COMPILE} on the calling Mojo, e.g. {@code COMPILE} for {@code
     *                   generate} or {@code TEST} for {@code generate-test})
     * @param repoSystem  the Maven artifact resolver (Aether), never {@code null}
     * @param repoSession the current resolver session, never {@code null}
     * @param parent      the parent loader (ordinarily the plugin's own realm), never {@code null}
     * @return a new handler-layer loader; never {@code null}. The caller owns it and MUST close it.
     * @throws MojoExecutionException     if a discovered handler GAV (or one of its transitives) cannot be
     *                                     resolved from the build's repositories, or if a scanned
     *                                     {@code org.kekrop.framework} handler's version differs from the
     *                                     plugin's own (MAVEN-PLUGIN-DISCOVERY-17), thrown before any
     *                                     resolution
     * @throws IllegalStateException      if the plugin's build-stamped version resource is missing or
     *                                     carries no resolved version
     * @throws HandlerDescriptorException if a project dependency ships a present-but-invalid descriptor
     * @throws IOException                if a handler jar path cannot be converted into a URL
     */
    @NotNull
    static URLClassLoader build(
            @NotNull MavenProject project,
            @NotNull RepositorySystem repoSystem,
            @NotNull RepositorySystemSession repoSession,
            @NotNull ClassLoader parent)
            throws MojoExecutionException, IOException {
        Map<HandlerCoordinates, Path> scanned =
                HandlerDescriptorScanner.scanWithJars(
                        collectDependencyJars(project.getArtifacts()));
        // MAVEN-PLUGIN-DISCOVERY-17: fail on a Kekrop-version mismatch BEFORE any handler is
        // resolved.
        HandlerVersionCheck.verify(scanned, KekropPluginVersion.get());
        List<HandlerCoordinates> handlers = List.copyOf(scanned.keySet());
        List<Path> handlerJars = resolveHandlerJars(project, repoSystem, repoSession, handlers);
        return HandlerRealmComposer.newHandlerLayer(handlerJars, parent);
    }

    /**
     * Maps the project's fully-resolved (transitive) artifact set to the jar files the descriptor scanner
     * reads. Artifacts without a file, and non-jar files, are skipped: a reactor sibling can resolve to its
     * {@code target/classes} directory rather than a packaged jar, and the scanner opens each entry as a
     * jar archive, so only real {@code .jar} files are kept.
     */
    @NotNull
    private static List<Path> collectDependencyJars(@NotNull Set<Artifact> artifacts) {
        List<Path> jars = new ArrayList<>();
        for (Artifact artifact : artifacts) {
            File file = artifact.getFile();
            if (file != null && file.isFile() && file.getName().endsWith(".jar")) {
                jars.add(file.toPath());
            }
        }
        return jars;
    }

    /**
     * Resolves each handler GAV plus its transitive closure through the Maven artifact resolver, gathering
     * the resolved jar files for the handler class-loader layer.
     *
     * @throws MojoExecutionException if any handler GAV (or a transitive of it) cannot be resolved from the
     *                                 build's repositories; the message names the offending handler GAV
     */
    @NotNull
    private static List<Path> resolveHandlerJars(
            @NotNull MavenProject project,
            @NotNull RepositorySystem repoSystem,
            @NotNull RepositorySystemSession repoSession,
            @NotNull List<HandlerCoordinates> handlers)
            throws MojoExecutionException {
        List<RemoteRepository> remotes = project.getRemoteProjectRepositories();
        List<Path> resolved = new ArrayList<>();
        for (HandlerCoordinates handler : handlers) {
            org.eclipse.aether.artifact.Artifact root =
                    new DefaultArtifact(
                            handler.groupId(), handler.artifactId(), "jar", handler.version());
            // Literal "compile" scope avoids pulling maven-resolver-util (JavaScopes) onto the
            // classpath;
            // a null DependencyFilter keeps the whole transitive closure (no filtering — the realm
            // shadows
            // any duplicate engine/bytecode/model, see HandlerRealmComposer).
            CollectRequest collectRequest =
                    new CollectRequest(new Dependency(root, "compile"), remotes);
            DependencyRequest dependencyRequest = new DependencyRequest(collectRequest, null);
            try {
                DependencyResult result =
                        repoSystem.resolveDependencies(repoSession, dependencyRequest);
                for (ArtifactResult artifactResult : result.getArtifactResults()) {
                    File file = artifactResult.getArtifact().getFile();
                    if (file != null) {
                        resolved.add(file.toPath());
                    }
                }
            } catch (DependencyResolutionException e) {
                throw new MojoExecutionException(
                        "Kekrop could not resolve handler artifact '"
                                + handler.groupId()
                                + ":"
                                + handler.artifactId()
                                + ":"
                                + handler.version()
                                + "' (or one of its transitive dependencies) from the build's repositories",
                        e);
            }
        }
        return resolved;
    }
}
