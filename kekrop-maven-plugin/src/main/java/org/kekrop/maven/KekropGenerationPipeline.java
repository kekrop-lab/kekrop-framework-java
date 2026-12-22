package org.kekrop.maven;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.project.MavenProject;
import org.eclipse.aether.RepositorySystem;
import org.eclipse.aether.RepositorySystemSession;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.EngineInput;
import org.kekrop.engine.KekropEngine;

/**
 * Orchestration seam shared by {@code generate} ({@link
 * KekropMojo}) and {@code generate-test} ({@link KekropGenerateTestMojo}): both goals run the IDENTICAL
 * sequence — the {@link PristineStore} idempotent-re-run bracket, the {@link HandlerLayerBuilder}
 * three-layer class loader, the {@link KekropEngine} call, {@link RegistrarServiceFileWriter}, then
 * {@link ProcessedMarker} — over whichever compiled-output folder and classpath the calling Mojo hands in.
 * Shared so {@code generate-test} runs these exact steps rather than a second, drifting copy of them.
 */
final class KekropGenerationPipeline {

    private KekropGenerationPipeline() {
        // Stateless utility; not instantiable.
    }

    /**
     * Runs one full generation pass over {@code classesDir}: PristineStore restore/snapshot, the
     * three-layer handler loader, the engine call, PristineStore record/prune, then the registrar
     * service-file scan, then the processed marker.
     *
     * @param classesDir         the compiled-output folder to weave (main {@code target/classes} for
     *                           {@code generate}, {@code target/test-classes} for {@code generate-test}),
     *                           never {@code null}
     * @param pristineDirectory  this run's own idempotent-re-run pristine-copy store (a location never
     *                           shared between the two goals), never {@code null}
     * @param indexFile          this run's own idempotent-re-run index (likewise never shared), never
     *                           {@code null}
     * @param classpathElements  the leaf classpath the engine resolves against (compile-scope for {@code
     *                           generate}, test-scope for {@code generate-test} — already includes {@code
     *                           classesDir}'s own containing tree), never {@code null}
     * @param project            the project being built, never {@code null}
     * @param repoSystem         the Maven artifact resolver (Aether), never {@code null}
     * @param repoSession        the current resolver session, never {@code null}
     * @param pluginRealm        the plugin's own realm ({@code getClass().getClassLoader()} of the calling
     *                           Mojo), never {@code null}
     * @param logBridge          the engine log, bridged to the calling Mojo's own Maven log, never
     *                           {@code null}
     * @throws MojoExecutionException     if a discovered handler GAV (or one of its transitives) cannot be
     *                                    resolved from the build's repositories, or a scanned Kekrop
     *                                    handler's version differs from the plugin's ({@link
     *                                    HandlerLayerBuilder#build})
     * @throws IOException                raised while turning {@code classpathElements} into URLs, while
     *                                    building/closing the loaders, while reading, writing, hashing or
     *                                    copying the pristine-copy state, or while scanning {@code
     *                                    classesDir} for {@link KekropMojo#SCANNED_SPIS} implementations or
     *                                    writing/removing a matched SPI's {@code META-INF/services}
     *                                    resource, or while writing the processed marker
     * @throws PristineStoreException     if the index names a class this plugin has not touched since but
     *                                    its pristine copy is missing ({@link PristineStore#beforeGenerate})
     * @throws HandlerDescriptorException if a project dependency ships a present-but-invalid handler
     *                                    descriptor
     * @throws org.kekrop.engine.EngineException if the engine run fails
     * @throws IllegalStateException      if the plugin's build-stamped version resource is missing or
     *                                    carries no resolved version
     */
    static void run(
            @NotNull Path classesDir,
            @NotNull Path pristineDirectory,
            @NotNull Path indexFile,
            @NotNull List<String> classpathElements,
            @NotNull MavenProject project,
            @NotNull RepositorySystem repoSystem,
            @NotNull RepositorySystemSession repoSession,
            @NotNull ClassLoader pluginRealm,
            @NotNull MavenLogBridge logBridge)
            throws MojoExecutionException, IOException {
        // 0. Idempotent re-run: restore this plugin's own untouched output from a
        //    previous run back to the bytes the compiler produced, then snapshot the pre-generation
        // state
        //    - so the weaving below always sees exactly what a run right after `clean` would.
        Map<String, String> preGenerationHashes =
                PristineStore.beforeGenerate(classesDir, pristineDirectory, indexFile);

        // 1. The leaf carries classesDir's own containing classpath (compile or test scope, decided
        // by
        //    the calling Mojo); the engine's resolvers see the project's own types without any
        // codegen
        //    leaking onto the app classpath.
        URL[] classpathUrls = toUrls(classpathElements);

        // 2. Discover handler GAVs from the project's own resolved dependencies (resolution scope
        // decided
        //    by the calling Mojo), resolve each one (+ its transitive closure) into the plugin's
        // build-time
        //    realm, and compose plugin realm -> handler layer -> classpath (leaf) -
        // HandlerLayerBuilder is
        //    the ONE place this discovery-and-resolve pipeline lives. Both created loaders are
        // closed at
        //    the end of the run (try-with-resources) so no build-time codegen lingers; resources
        // close in
        //    reverse order, so the leaf closes before the handler layer.
        try (URLClassLoader handlerLayer =
                        HandlerLayerBuilder.build(project, repoSystem, repoSession, pluginRealm);
                URLClassLoader loader = new URLClassLoader(classpathUrls, handlerLayer)) {
            // The engine names each file before writing it: a run stopped part-way leaves on disk
            // what step 0 of the next one needs.
            EngineInput input =
                    new EngineInput(
                            classesDir,
                            loader,
                            (file, content) ->
                                    PristineStore.beforeWrite(
                                            classesDir,
                                            indexFile,
                                            preGenerationHashes,
                                            file,
                                            content));
            new KekropEngine(logBridge).run(input);
        }

        // 3. Record which classes this run actually rewrote and prune the pristine copies of the
        // rest
        // - the counterpart of step 0, run only once the engine call succeeded.
        PristineStore.afterGenerate(classesDir, pristineDirectory, indexFile, preGenerationHashes);

        // 4. After the engine run (and only then, since a registrar it has not generated yet cannot
        // be
        //    found), scan classesDir once for every SPI in KekropMojo.SCANNED_SPIS and (re)write,
        // per SPI
        //    with at least one match, the META-INF/services resource ServiceLoader needs to
        // discover them
        //    at runtime. Both callers (generate, generate-test) scan for the identical SPI set, so
        // it is
        //    taken from KekropMojo directly, rather than threaded through as a parameter: that
        // records the
        //    fact instead of hiding it behind an always-equal argument.
        RegistrarServiceFileWriter.write(classesDir, logBridge, KekropMojo.SCANNED_SPIS);

        // 5. Last, so that only a pass that completed marks its output
        // (MAVEN-PLUGIN-UNPROCESSED-1).
        ProcessedMarker.write(classesDir);
    }

    /**
     * Converts classpath path elements into {@code file:} URLs for a {@link URLClassLoader}.
     *
     * @param classpathElements the classpath path elements, never {@code null}
     * @return the corresponding URLs in the same order; never {@code null} and never containing a
     *         {@code null} element - the returned array is always fully populated
     * @throws IOException if a path cannot be turned into a URL (a {@code MalformedURLException})
     */
    // The return type is deliberately unannotated: the array-type position (URL @NotNull []) is
    // unavailable in this module's sources (see fact MAVEN-PLUGIN-QDOX-1), and the
    // modifier position would declare the wrong contract. The @return tag above is the contract.
    static URL[] toUrls(@NotNull List<String> classpathElements) throws IOException {
        URL[] urls = new URL[classpathElements.size()];
        for (int i = 0; i < classpathElements.size(); i++) {
            // File -> URI -> URL is the non-deprecated path that escapes spaces/special chars
            // correctly.
            urls[i] = new File(classpathElements.get(i)).toURI().toURL();
        }
        return urls;
    }
}
