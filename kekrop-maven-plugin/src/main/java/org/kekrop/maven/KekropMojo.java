package org.kekrop.maven;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.inject.Inject;
import org.apache.maven.artifact.DependencyResolutionRequiredException;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;
import org.apache.maven.project.MavenProject;
import org.eclipse.aether.RepositorySystem;
import org.eclipse.aether.RepositorySystemSession;
import org.kekrop.engine.EngineException;
import org.kekrop.engine.KekropEngine;

/**
 * The {@code kekrop:generate} goal: the integration point that plugs the Maven-agnostic engine into the
 * Maven build.
 * <p>
 * It is a <b>thin facade</b>: it transforms nothing itself. After the project is compiled it takes the
 * folder of {@code .class} files and the project's compile classpath from Maven, builds a class loader,
 * and calls {@link KekropEngine}; all the real work lives in {@code kekrop-engine}.
 * <p>
 * <b>Class-loader layering (load-bearing).</b> The loader handed to the engine is composed of three
 * layers, delegating parent-first: <b>plugin realm</b> &rarr; <b>handler layer</b> &rarr; <b>project
 * compile classpath</b> (the leaf). The plugin realm ({@code getClass().getClassLoader()}) carries the
 * engine/bytecode/model and the {@code Handler} interface; the handler layer adds the handler artifacts
 * discovered from the project's own dependencies and resolved via the Maven artifact resolver
 * — so a single dependency on a {@code kekrop-<feature>} pulls in its build-time codegen without
 * the app declaring the handler. Parent-first delegation resolves the shared engine/bytecode/model and
 * {@code Handler} types to their single plugin-realm copy, so a handler's own transitive copies on the
 * handler layer are harmless duplicates the realm shadows (no {@code ServiceLoader} {@code ClassCastException},
 * no filtering needed). Because the handler layer sits above the leaf and below the realm, build-time
 * codegen never leaks onto the application runtime classpath. The leaf adds the project's compile
 * classpath (its {@code target/classes} plus every compile-scope dependency), which the engine needs to
 * resolve external calls and to recognize trigger annotations. The engine never classloads the annotated
 * user classes themselves — it reads those through the Class-File API.
 * <p>
 * Bound to {@link LifecyclePhase#PROCESS_CLASSES} so it runs after compilation; it requires the compile
 * classpath resolved ({@link ResolutionScope#COMPILE}). It is {@code threadSafe}: the engine is stateless
 * across runs and this Mojo holds no mutable shared state.
 * <p>
 * <b>Idempotent re-run.</b> Before the engine call, {@link KekropGenerationPipeline} (shared with
 * {@code generate-test}) asks {@link PristineStore} to restore {@code target/classes} to the bytes the
 * compiler produced (undoing any previous run's rewrite) and to snapshot the pre-generation state; after
 * the engine call it asks the store to record which classes this run actually rewrote and prune the rest.
 * This is why a second {@code mvn verify} in the same working directory, without an intervening
 * {@code clean}, behaves exactly like the first one: the engine always sees compiler-original bytes. See
 * {@link PristineStore}'s own javadoc for the full mechanism.
 * <p>
 * <b>Registrar discoverability.</b> After the engine call succeeds (and the {@link PristineStore}
 * bookkeeping above with it), the pipeline scans {@code classesDir} once for every generated implementor
 * of the SPIs named in {@link #SCANNED_SPIS} and (re)writes, per SPI with at least one match, the
 * {@code META-INF/services} resource {@code ServiceLoader} needs to discover them at runtime. This class
 * is deliberately the one place that decides WHICH SPIs are scanned for — {@link
 * RegistrarServiceFileWriter} itself is SPI-agnostic; see its own javadoc for why this step lives in the
 * plugin rather than in the engine or a handler.
 */
@Mojo(
        name = "generate",
        defaultPhase = LifecyclePhase.PROCESS_CLASSES,
        requiresDependencyResolution = ResolutionScope.COMPILE,
        threadSafe = true)
public class KekropMojo extends AbstractMojo {

    /**
     * Every SPI this plugin scans a module's compiled output for, after each successful engine run.
     * This is the one place that decides WHICH
     * interfaces earn a {@code META-INF/services} file — a small, fixed list the plugin owns, never
     * discovered from a handler or any other channel (see {@link RegistrarServiceFileWriter}'s own
     * javadoc for why matching stays SPI-agnostic there). None of the four names is a compile-time
     * type reference: this module has no dependency, in either direction, on {@code
     * kekrop-database-core}, {@code kekrop-web-core} or {@code kekrop-scheduler}.
     * <p>
     * Package-private: {@code generate-test}'s own {@link
     * KekropGenerateTestMojo} scans its own woven {@code target/test-classes} for the SAME set, so this
     * one list stays the single place both goals read from, rather than a second, drifting copy.
     */
    static final RegistrarServiceFileWriter.Spi[] SCANNED_SPIS = {
        // The companion is the table-shape description the database handler registers beside the
        // registrar (DATABASE-HANDLER-MODEL-1); it goes away with the last registrar (MODEL-3). The
        // path is copied from ModelDescription#RESOURCE_PATH — this module has no dependency
        // on the handler.
        new RegistrarServiceFileWriter.Spi(
                "org/kekrop/database/core/metadata/KekropEntityRegistrar",
                "org.kekrop.database.core.metadata.KekropEntityRegistrar",
                "META-INF/kekrop/database-tables.yaml"),
        new RegistrarServiceFileWriter.Spi(
                "org/kekrop/web/core/server/KekropWebRouteRegistrar",
                "org.kekrop.web.core.server.KekropWebRouteRegistrar"),
        new RegistrarServiceFileWriter.Spi(
                "org/kekrop/web/core/server/KekropSocketRouteRegistrar",
                "org.kekrop.web.core.server.KekropSocketRouteRegistrar"),
        // Copied from kekrop-scheduler's KekropJobRegistrar source (MAVEN-PLUGIN-REGISTRAR-10): a
        // typo
        // here writes no services file and leaves the build green.
        new RegistrarServiceFileWriter.Spi(
                "org/kekrop/scheduler/KekropJobRegistrar",
                "org.kekrop.scheduler.KekropJobRegistrar"),
    };

    /**
     * The compiled-output folder the engine reads, edits, and writes back into — the project's
     * {@code target/classes}. Read-only: it is derived from the project, not set by the user.
     */
    @Parameter(defaultValue = "${project.build.outputDirectory}", readonly = true, required = true)
    // Injected by Maven at build time via reflection; the analyzer sees no in-code assignment.
    @SuppressWarnings("unused")
    private File outputDirectory;

    /**
     * The project being built — the source of the compile classpath the engine's handler/neighbor loader
     * needs. Read-only: injected by Maven, not set by the user.
     */
    @Parameter(defaultValue = "${project}", readonly = true, required = true)
    // Injected by Maven at build time via reflection; the analyzer sees no in-code assignment.
    @SuppressWarnings("unused")
    private MavenProject project;

    /**
     * The project's build directory ({@code target}) — the root the idempotent-re-run mechanism's
     * {@code kekrop/pristine} tree and index live under, always OUTSIDE {@link #outputDirectory}
     * so nothing it writes can reach {@code target/classes} or the packaged jar. Read-only: derived from
     * the project, not set by the user.
     */
    @Parameter(defaultValue = "${project.build.directory}", readonly = true, required = true)
    // Injected by Maven at build time via reflection; the analyzer sees no in-code assignment.
    @SuppressWarnings("unused")
    private File buildDirectory;

    /**
     * The Maven artifact resolver (Aether), used to resolve each discovered handler GAV plus its
     * transitive closure into the plugin's build-time realm. Injected by Maven as a build component via
     * JSR-330 ({@code @Inject}) — the non-deprecated replacement for the legacy {@code @Component}.
     */
    @Inject
    // Injected by Maven at build time via reflection; the analyzer sees no in-code assignment.
    @SuppressWarnings("unused")
    private RepositorySystem repoSystem;

    /**
     * The current resolver session (local repository, offline flag, mirrors/proxies/auth). Read-only:
     * injected by Maven, not set by the user.
     */
    @Parameter(defaultValue = "${repositorySystemSession}", readonly = true, required = true)
    // Injected by Maven at build time via reflection; the analyzer sees no in-code assignment.
    @SuppressWarnings("unused")
    private RepositorySystemSession repoSession;

    /**
     * Checks the compile classpath for dependencies that were never processed, then runs the generation
     * pipeline over {@link #outputDirectory}, or weaves nothing when that folder does not
     * exist (a project that compiled nothing); an existing but empty folder still goes through the
     * pipeline. The check runs first in both cases, and its failure leaves the output untouched. Every
     * failure is reported as a {@link MojoExecutionException}; except for the check's own finding, its cause
     * is the original exception.
     *
     * @throws MojoExecutionException if a dependency holds annotated classes that were never processed
     *                                ({@link UnprocessedDependencyCheck}), the idempotent-re-run state under
     *                                {@code target/kekrop} is corrupted ({@link PristineStoreException}), a
     *                                project dependency ships
     *                                an invalid handler descriptor ({@link HandlerDescriptorException}), a
     *                                handler artifact cannot be resolved or its version differs from the
     *                                plugin's ({@link HandlerLayerBuilder#build}), the compile classpath
     *                                cannot be resolved, the engine fails ({@link EngineException}), or
     *                                reading, writing, hashing or scanning the build output fails
     *                                ({@link IOException})
     */
    @Override
    public void execute() throws MojoExecutionException {
        Path classesDir = outputDirectory.toPath();
        // Deliberately under buildDirectory (target), never under outputDirectory (target/classes):
        // the idempotent-re-run mechanism must never let anything it writes reach the packaged jar.
        Path pristineDirectory = buildDirectory.toPath().resolve("kekrop").resolve("pristine");
        Path indexFile =
                buildDirectory.toPath().resolve("kekrop").resolve("pristine-index.properties");
        try {
            // The leaf carries target/classes plus every compile-scope dependency; the engine's
            // resolvers see the project's own types without any codegen leaking onto the app
            // classpath.
            List<String> compileClasspath = project.getCompileClasspathElements();
            MavenLogBridge logBridge = new MavenLogBridge(getLog());
            // Before anything reads or writes the output, and for a module without one too
            // (MAVEN-PLUGIN-UNPROCESSED-6).
            UnprocessedDependencyCheck.run(
                    compileClasspath, classesDir, project.getArtifacts(), logBridge);
            if (!Files.isDirectory(classesDir)) {
                // A project that compiled nothing (e.g. a pom-only or resources-only module) has no
                // output folder: nothing to weave - the pipeline would otherwise fail walking a
                // directory that does not exist. An existing but empty folder still goes through
                // the pipeline.
                getLog().info(
                                "Kekrop: '"
                                        + classesDir
                                        + "' does not exist - nothing to weave, "
                                        + "skipping generate.");
                return;
            }
            // The restore/snapshot -> handler layer -> engine call -> record/prune
            // -> registrar-scan sequence lives in KekropGenerationPipeline, shared with
            // generate-test's own KekropGenerateTestMojo - see that class's own Javadoc.
            KekropGenerationPipeline.run(
                    classesDir,
                    pristineDirectory,
                    indexFile,
                    compileClasspath,
                    project,
                    repoSystem,
                    repoSession,
                    getClass().getClassLoader(),
                    logBridge);
        } catch (PristineStoreException e) {
            throw new MojoExecutionException(
                    "Kekrop's idempotent-re-run state under '"
                            + pristineDirectory.getParent()
                            + "' is corrupted: "
                            + e.getMessage(),
                    e);
        } catch (HandlerDescriptorException e) {
            // A dependency ships an invalid handler descriptor: fail the build, the message names
            // the jar.
            throw new MojoExecutionException(
                    "Kekrop found an invalid handler descriptor on the project's dependencies: "
                            + e.getMessage(),
                    e);
        } catch (DependencyResolutionRequiredException e) {
            throw new MojoExecutionException(
                    "Kekrop could not resolve the project's compile classpath", e);
        } catch (EngineException e) {
            throw new MojoExecutionException("Kekrop code generation failed", e);
        } catch (IOException e) {
            // Raised while turning the project compile classpath into URLs (MalformedURLException),
            // while building/closing the loaders (the dependency check's, the handler layer or the
            // project compile classpath), while reading, writing, hashing or copying the
            // pristine-copy state under target/kekrop, while scanning classesDir for SCANNED_SPIS
            // implementations, writing/removing a matched SPI's META-INF/services resource, or
            // writing the processed marker.
            throw new MojoExecutionException(
                    "Kekrop could not build or close the class loaders, could not read/write its "
                            + "idempotent-re-run state under target/kekrop, or could not scan for/write "
                            + "a registrar services file",
                    e);
        }
    }
}
