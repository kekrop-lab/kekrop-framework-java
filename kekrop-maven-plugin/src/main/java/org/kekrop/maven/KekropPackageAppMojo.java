package org.kekrop.maven;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.artifact.handler.ArtifactHandler;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;
import org.apache.maven.project.MavenProject;
import org.jetbrains.annotations.NotNull;

/**
 * The {@code kekrop:package-app} goal: packages a runnable copy of the project's
 * own main jar under {@code target/app/} (default; configurable via {@link #outputDirectory}) — a thin
 * jar carrying {@code Main-Class}/{@code Class-Path} manifest entries, plus a {@code lib/} directory
 * holding the resolved runtime-scope dependency closure, so {@code java -jar <finalName>.jar}, run from
 * that directory, starts the application. See facts {@code MAVEN-PLUGIN-PACKAGING-1} and
 * {@code MAVEN-PLUGIN-PACKAGING-2} for the design record (why no merged/shaded jar) and
 * {@code MAVEN-PLUGIN-PACKAGER-2} for the {@code lib/} naming rule.
 * <p>
 * <b>A separate goal, bound to {@code package} (not folded into {@code generate}/{@code config-example} —
 * the same reasoning {@code config-example} gives).</b>
 * This goal needs {@link ResolutionScope#RUNTIME} (Maven's runtime resolution scope = compile + runtime
 * scope together — the closure that actually ships with a running application) and must run AFTER the
 * project's own main artifact exists, which only holds from {@code package} onward once
 * {@code maven-jar-plugin}'s own default-lifecycle binding has produced it — neither requirement fits
 * {@code generate}'s {@code process-classes}/{@link ResolutionScope#COMPILE} binding.
 * <p>
 * <b>Never touches handler discovery, the engine ({@code kekrop-engine}), or the project's own main
 * artifact.</b> This goal reads {@code project.getArtifact()}'s file once (never writes to it) and reads
 * {@code project.getArtifacts()} for the runtime-scope dependency closure; it shares no state with
 * {@code generate}'s handler-layer machinery at all.
 */
@Mojo(
        name = "package-app",
        defaultPhase = LifecyclePhase.PACKAGE,
        requiresDependencyResolution = ResolutionScope.RUNTIME,
        threadSafe = true)
public class KekropPackageAppMojo extends AbstractMojo {

    /**
     * The application's entry point — required, no default: a jar with no {@code Main-Class} is not
     * runnable, and this goal must never silently produce one. The class file must exist in the
     * project's main artifact or in a packaged library, otherwise the build fails before anything is
     * written (only existence is checked, never a {@code main} method).
     */
    @Parameter(property = "kekrop.mainClass", required = true)
    // Injected by Maven at build time via reflection; the analyzer sees no in-code assignment.
    @SuppressWarnings("unused")
    private String mainClass;

    /**
     * Where the runnable copy and its {@code lib/} directory are written. Defaults to {@code target/app}.
     */
    @Parameter(defaultValue = "${project.build.directory}/app")
    // Injected by Maven at build time via reflection; the analyzer sees no in-code assignment.
    @SuppressWarnings("unused")
    private File outputDirectory;

    /**
     * The project being built — the source of the main artifact file and the resolved runtime-scope
     * dependency closure. Read-only: injected by Maven, not set by the user.
     */
    @Parameter(defaultValue = "${project}", readonly = true, required = true)
    // Injected by Maven at build time via reflection; the analyzer sees no in-code assignment.
    @SuppressWarnings("unused")
    private MavenProject project;

    /**
     * Writes the runnable copy of the application through {@link KekropAppPackager#packageApp}.
     *
     * @throws MojoExecutionException if {@code mainClass} is unset or blank, its class file is in
     *                                neither the main artifact nor a packaged library, the project's packaging is not
     *                                {@code jar}, the project has no built main artifact file yet, the
     *                                output directory is the project base directory or one of its
     *                                ancestors, or writing under the output directory fails
     *                                ({@link IOException})
     */
    @Override
    public void execute() throws MojoExecutionException {
        if (mainClass == null || mainClass.isBlank()) {
            throw new MojoExecutionException(
                    "Kekrop's 'package-app' goal requires 'mainClass' (user property 'kekrop.mainClass') - "
                            + "the application's entry point - to be set to a non-blank value.");
        }
        if (!"jar".equals(project.getPackaging())) {
            throw new MojoExecutionException(
                    "Kekrop's 'package-app' goal only supports 'jar' packaging; this project's packaging is '"
                            + project.getPackaging()
                            + "'.");
        }
        Artifact mainArtifact = project.getArtifact();
        File mainArtifactFile = mainArtifact != null ? mainArtifact.getFile() : null;
        if (mainArtifactFile == null || !mainArtifactFile.isFile()) {
            throw new MojoExecutionException(
                    "Kekrop's 'package-app' goal found no main artifact file to copy - bind it to (or run it "
                            + "after) the 'package' phase, e.g. 'mvn package', so maven-jar-plugin has already "
                            + "built the project's own jar.");
        }

        List<KekropAppPackager.LibraryArtifact> libraries =
                collectLibraries(project.getArtifacts());
        MavenLogBridge logBridge = new MavenLogBridge(getLog());
        try {
            KekropAppPackager.packageApp(
                    mainArtifactFile.toPath(),
                    mainClass,
                    project.getBuild().getFinalName(),
                    outputDirectory.toPath(),
                    project.getBasedir().toPath(),
                    libraries,
                    logBridge);
        } catch (IOException e) {
            throw new MojoExecutionException(
                    "Kekrop could not write the packaged application under '"
                            + outputDirectory
                            + "'",
                    e);
        } catch (IllegalArgumentException e) {
            throw new MojoExecutionException(e.getMessage(), e);
        }
    }

    /**
     * Maps the project's resolved dependency set to the {@link KekropAppPackager.LibraryArtifact} records
     * the packager copies under {@code lib/}: Maven's own {@code compile}+{@code runtime} scopes only
     * (never {@code provided}/{@code test}/{@code system} — defence in depth alongside this Mojo's own
     * {@link ResolutionScope#RUNTIME} declaration, which already restricts what Maven resolves into {@code
     * project.getArtifacts()} in the first place), and only artifacts an {@link ArtifactHandler} marks as
     * {@linkplain ArtifactHandler#isAddedToClasspath() added to the classpath} — mirroring {@code
     * project.getRuntimeClasspathElements()}'s own filter, without needing the classpath-element string
     * form this goal has no use for.
     */
    @NotNull
    private static List<KekropAppPackager.LibraryArtifact> collectLibraries(
            @NotNull Set<Artifact> artifacts) {
        List<KekropAppPackager.LibraryArtifact> libraries = new ArrayList<>();
        for (Artifact artifact : artifacts) {
            if (!isCompileOrRuntimeScope(artifact.getScope())) {
                continue;
            }
            ArtifactHandler handler = artifact.getArtifactHandler();
            if (handler == null || !handler.isAddedToClasspath()) {
                continue;
            }
            File file = artifact.getFile();
            if (file == null) {
                continue;
            }
            libraries.add(
                    new KekropAppPackager.LibraryArtifact(
                            file.toPath(),
                            artifact.getGroupId(),
                            artifact.getArtifactId(),
                            artifact.getBaseVersion(),
                            artifact.getClassifier(),
                            handler.getExtension()));
        }
        return libraries;
    }

    private static boolean isCompileOrRuntimeScope(String scope) {
        return Artifact.SCOPE_COMPILE.equals(scope) || Artifact.SCOPE_RUNTIME.equals(scope);
    }
}
