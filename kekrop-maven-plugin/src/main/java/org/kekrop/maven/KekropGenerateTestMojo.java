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

/**
 * The {@code kekrop:generate-test} goal: runs the IDENTICAL pipeline {@code
 * generate} ({@link KekropMojo}) runs — via the shared {@link KekropGenerationPipeline} — over the
 * project's <b>test</b>-compiled output instead of its main one, so a {@code @Route} controller (or any
 * other trigger-annotated class) declared under {@code src/test/java} can be woven and exercised
 * in-process, without a production route ever existing for it.
 * <p>
 * Bound to {@link LifecyclePhase#PROCESS_TEST_CLASSES} (after {@code test-compile}, before {@code test}/
 * {@code integration-test}), requiring the project's <b>test</b> classpath resolved ({@link
 * ResolutionScope#TEST} — a superset of {@link ResolutionScope#COMPILE}, since it also brings in
 * test-scope dependencies, {@code target/classes} and {@code target/test-classes} themselves). It is
 * {@code threadSafe} for the identical reason {@code generate} is.
 * <p>
 * <b>Differences from {@code generate}, all of them:</b>
 * <ul>
 *     <li>class folder: {@code ${project.build.testOutputDirectory}} ({@code target/test-classes}),
 *         never {@code ${project.build.outputDirectory}};</li>
 *     <li>leaf classpath: {@link MavenProject#getTestClasspathElements()} (test scope), which already
 *         includes {@code target/classes} — so test code resolves main types;</li>
 *     <li>handler discovery: over the SAME test-scope resolution {@link HandlerLayerBuilder} reads via
 *         {@link MavenProject#getArtifacts()} — a superset of what {@code generate}'s compile-scope
 *         resolution sees, so a handler declared at test scope is discovered too;</li>
 *     <li>idempotent re-run state in its OWN location, {@code target/kekrop/pristine-test} plus its own
 *         index file — never shared with {@code generate}'s own {@code target/kekrop/pristine}: the two
 *         goals weave different, independently re-runnable folders, and a shared index would let one
 *         goal's restore/record step clobber the other's;</li>
 *     <li>service files are therefore written into {@code target/test-classes/META-INF/services/} —
 *         {@link KekropGenerationPipeline} always writes them next to whichever {@code classesDir} it
 *         was handed;</li>
 *     <li>no {@link UnprocessedDependencyCheck}: {@code generate} alone runs it, outside the shared
 *         pipeline.</li>
 * </ul>
 * <p>
 * <b>Never writes into {@code target/classes}</b> — the main jar is unchanged by construction: this Mojo
 * only ever reads/restores/snapshots/writes under {@code target/test-classes} and {@code
 * target/kekrop/pristine-test}.
 * <p>
 * <b>{@code maven.test.skip} honoured.</b> When set, this goal skips with an info line rather than
 * attempting to weave test output nobody compiled. An absent or empty {@code target/test-classes} (a
 * project with no test sources, or none touching {@code testOutputDirectory} yet) is likewise a no-op,
 * never a failure — {@link KekropGenerationPipeline} would otherwise fail trying to walk a directory that
 * does not exist.
 */
@Mojo(
        name = "generate-test",
        defaultPhase = LifecyclePhase.PROCESS_TEST_CLASSES,
        requiresDependencyResolution = ResolutionScope.TEST,
        threadSafe = true)
public class KekropGenerateTestMojo extends AbstractMojo {

    /**
     * The test-compiled-output folder the engine reads, edits, and writes back into — the project's
     * {@code target/test-classes}. Read-only: it is derived from the project, not set by the user.
     */
    @Parameter(
            defaultValue = "${project.build.testOutputDirectory}",
            readonly = true,
            required = true)
    // Injected by Maven at build time via reflection; the analyzer sees no in-code assignment.
    @SuppressWarnings("unused")
    private File testOutputDirectory;

    /**
     * The project being built — the source of the test classpath the engine's handler/neighbor loader
     * needs. Read-only: injected by Maven, not set by the user.
     */
    @Parameter(defaultValue = "${project}", readonly = true, required = true)
    // Injected by Maven at build time via reflection; the analyzer sees no in-code assignment.
    @SuppressWarnings("unused")
    private MavenProject project;

    /**
     * The project's build directory ({@code target}) — the root this goal's own idempotent-re-run
     * {@code kekrop/pristine-test} tree and index live under, always OUTSIDE {@link #testOutputDirectory}
     * so nothing it writes can reach {@code target/test-classes}. Read-only: derived from the project,
     * not set by the user.
     */
    @Parameter(defaultValue = "${project.build.directory}", readonly = true, required = true)
    // Injected by Maven at build time via reflection; the analyzer sees no in-code assignment.
    @SuppressWarnings("unused")
    private File buildDirectory;

    /**
     * The standard Maven "skip tests" switch. When {@code true}, this goal skips weaving {@code
     * target/test-classes} entirely (with an info log line) rather than treating it as an ordinary run
     * over whatever test output happens to be on disk — the same convention {@code maven-surefire-plugin}
     * itself honours for {@code test}.
     */
    @Parameter(property = "maven.test.skip", defaultValue = "false")
    // Injected by Maven at build time via reflection; the analyzer sees no in-code assignment.
    @SuppressWarnings("unused")
    private boolean skip;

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
     * Runs the generation pipeline over {@link #testOutputDirectory}, or does nothing when {@code
     * maven.test.skip} is set or that folder does not exist. Every failure of the pipeline is reported as
     * a {@link MojoExecutionException} whose cause is the original exception.
     *
     * @throws MojoExecutionException if the idempotent-re-run state under {@code target/kekrop} is
     *                                corrupted ({@link PristineStoreException}), a project dependency ships
     *                                an invalid handler descriptor ({@link HandlerDescriptorException}), a
     *                                handler artifact cannot be resolved or its version differs from the
     *                                plugin's ({@link HandlerLayerBuilder#build}), the test classpath
     *                                cannot be resolved, the engine fails ({@link EngineException}), or
     *                                reading, writing, hashing or scanning the build output fails
     *                                ({@link IOException})
     */
    @Override
    public void execute() throws MojoExecutionException {
        if (skip) {
            getLog().info("Kekrop: maven.test.skip is set - skipping generate-test.");
            return;
        }

        Path classesDir = testOutputDirectory.toPath();
        if (!Files.isDirectory(classesDir)) {
            // No test sources at all (or none compiled into this folder yet): a no-op, never a
            // failure -
            // KekropGenerationPipeline (via KekropEngine) would otherwise fail trying to walk a
            // directory
            // that does not exist.
            getLog().info(
                            "Kekrop: '"
                                    + classesDir
                                    + "' does not exist - nothing to weave, "
                                    + "skipping generate-test.");
            return;
        }

        // Deliberately its OWN location, "-test"-suffixed, never shared with generate's own
        // target/kekrop/pristine[-index.properties] (see this class's own Javadoc).
        Path pristineDirectory = buildDirectory.toPath().resolve("kekrop").resolve("pristine-test");
        Path indexFile =
                buildDirectory.toPath().resolve("kekrop").resolve("pristine-test-index.properties");
        try {
            // The leaf carries target/test-classes plus target/classes plus every test-scope
            // dependency
            // (MavenProject#getTestClasspathElements(), a superset of the compile classpath
            // generate's own
            // resolution sees); the engine's resolvers see the project's main AND test types.
            List<String> testClasspath = project.getTestClasspathElements();
            MavenLogBridge logBridge = new MavenLogBridge(getLog());
            // The restore/snapshot -> handler layer -> engine call -> record/prune
            // -> registrar-scan sequence is shared with generate's own KekropMojo, via
            // KekropGenerationPipeline - see that class's own Javadoc for the full step-by-step
            // account.
            // KekropMojo.SCANNED_SPIS is reused unchanged: the same SPIs a test-declared
            // implementor must
            // be discoverable through are the ones generate's own META-INF/services convention
            // already
            // names (this class's own Javadoc).
            KekropGenerationPipeline.run(
                    classesDir,
                    pristineDirectory,
                    indexFile,
                    testClasspath,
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
                    "Kekrop could not resolve the project's test classpath", e);
        } catch (EngineException e) {
            throw new MojoExecutionException("Kekrop code generation failed", e);
        } catch (IOException e) {
            // Raised while turning the project test classpath into URLs (MalformedURLException),
            // while
            // building/closing the loaders (handler layer or project test classpath), while
            // reading,
            // writing, hashing or copying the pristine-test pristine-copy state under
            // target/kekrop, or
            // while scanning classesDir for KekropMojo.SCANNED_SPIS implementations or
            // writing/removing a
            // matched SPI's META-INF/services resource.
            throw new MojoExecutionException(
                    "Kekrop could not build or close the class loaders, could not read/write its "
                            + "idempotent-re-run state under target/kekrop, or could not scan for/write "
                            + "a registrar services file",
                    e);
        }
    }
}
