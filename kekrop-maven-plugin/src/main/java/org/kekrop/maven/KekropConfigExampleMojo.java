package org.kekrop.maven;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.List;
import org.apache.maven.artifact.DependencyResolutionRequiredException;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;
import org.apache.maven.project.MavenProject;
import org.jetbrains.annotations.NotNull;
import org.kekrop.lifecycle.KekropConfigDescriptorReader;
import org.kekrop.lifecycle.KekropConfigKeyDescriptor;
import org.kekrop.lifecycle.KekropLifecycleException;

/**
 * The {@code kekrop:config-example} goal: generates
 * {@code target/kekrop.properties.example} from the {@code kekrop-lifecycle} config-key descriptors
 * ({@code KekropConfigKeyDescriptor} / {@code KekropConfigDescriptorReader}) found on the
 * application's <b>runtime-scope</b> classpath.
 * <p>
 * <b>A sibling goal, deliberately not folded into {@code generate}.</b>
 * This is not handler discovery — reading descriptor <em>resources</em> off the application's classpath
 * is a different operation, needing a different resolution scope, from finding handlers: {@link
 * KekropMojo}'s {@code generate} goal needs {@link ResolutionScope#COMPILE} (the engine's resolvers need
 * the project's compile classpath), while this goal needs {@link ResolutionScope#RUNTIME} (Maven's
 * runtime resolution scope resolves compile+runtime-scoped dependencies together — the "application's
 * runtime classpath" asked for). Two different resolution scopes cannot both be satisfied by
 * one Mojo execution, so this is its own {@code @Mojo}, bound to the SAME {@link
 * LifecyclePhase#PROCESS_CLASSES} phase {@code generate} already uses. The invariant that handlers are
 * found via {@code ServiceLoader} from the plugin's own dependencies, never the user classpath
 * (fact {@code MAVEN-PLUGIN-CONFIG-2}), is untouched by this goal: it never touches handler
 * discovery, {@code KekropEngine}, or {@code outputDirectory} at all.
 * <p>
 * <b>Classloading, not jar-as-data (unlike {@link HandlerDescriptorScanner}).</b> A config descriptor is
 * discovered via {@link KekropConfigDescriptorReader#load(ClassLoader)}, which needs a real {@link
 * ClassLoader#getResources(String)} call, not a jar-by-jar scan — so this Mojo builds one {@link
 * URLClassLoader} over the resolved runtime-classpath elements and closes it once the descriptors have
 * been read. Nothing on that loader is ever used to load an application class — only classpath
 * <em>resources</em> are read, the same restraint {@code KekropConfigDescriptorReader} itself documents.
 * <p>
 * <b>Parent is deliberately {@code null} — NOT the plugin realm, unlike every
 * other loader this plugin composes.</b> {@code ClassLoader#getResources(String)}'s ordinary
 * implementation ({@code URLClassLoader} never overrides it) delegates to its <em>parent</em> first and
 * only then adds its own findings; parenting this loader on the plugin's own realm
 * ({@code getClass().getClassLoader()}, as {@code KekropMojo}'s loaders are) would therefore make
 * {@code KekropConfigDescriptorReader#load} also report every {@code
 * META-INF/kekrop/config-descriptor.properties} resource the plugin realm itself happens to carry (its
 * own {@code kekrop-engine}/{@code kekrop-lifecycle}/Maven API dependencies) — silently mixing the
 * plugin's own resources into a file documented (this class's own README paragraph, fact {@code
 * MAVEN-PLUGIN-CONFIG-4}) as describing only what the <em>application</em> declares. No
 * application class is ever loaded through this loader (only {@code getResources} is called), so a
 * parent is never needed for that either. Passing {@code null} builds a loader whose parent is the
 * bootstrap loader — no plugin-realm resource is visible through it at all.
 */
@Mojo(
        name = "config-example",
        defaultPhase = LifecyclePhase.PROCESS_CLASSES,
        requiresDependencyResolution = ResolutionScope.RUNTIME,
        threadSafe = true)
public class KekropConfigExampleMojo extends AbstractMojo {

    /**
     * The project being built - the source of the runtime classpath this goal scans for config-key
     * descriptors. Read-only: injected by Maven, not set by the user.
     */
    @Parameter(defaultValue = "${project}", readonly = true, required = true)
    // Injected by Maven at build time via reflection; the analyzer sees no in-code assignment.
    @SuppressWarnings("unused")
    private MavenProject project;

    /**
     * The project's build directory ({@code target}) - {@link KekropConfigExampleWriter#OUTPUT_FILE_NAME}
     * is written directly under it. Read-only: derived from the project, not set by the user.
     */
    @Parameter(defaultValue = "${project.build.directory}", readonly = true, required = true)
    // Injected by Maven at build time via reflection; the analyzer sees no in-code assignment.
    @SuppressWarnings("unused")
    private File buildDirectory;

    /**
     * Reads the config-key descriptors off the application's runtime classpath and writes (or removes, when
     * there are none) {@code target/kekrop.properties.example} through {@link KekropConfigExampleWriter}.
     *
     * @throws MojoExecutionException if the runtime classpath cannot be resolved, a config-key descriptor is
     *                                invalid ({@link KekropLifecycleException}), or building or closing the
     *                                class loader, or writing or removing the file, fails
     *                                ({@link IOException})
     */
    @Override
    public void execute() throws MojoExecutionException {
        try {
            List<String> runtimeClasspath = project.getRuntimeClasspathElements();
            URL[] classpathUrls = toUrls(runtimeClasspath);

            List<KekropConfigKeyDescriptor> descriptors;
            // Parent is deliberately null, not the plugin realm - see this class's own Javadoc:
            // getResources() delegates to the parent first, so a plugin-realm parent
            // would leak the plugin's own META-INF/kekrop/config-descriptor.properties resources
            // into a
            // file documented as describing only the application's own classpath.
            try (URLClassLoader loader = new URLClassLoader(classpathUrls, null)) {
                descriptors = KekropConfigDescriptorReader.load(loader);
            }

            MavenLogBridge logBridge = new MavenLogBridge(getLog());
            Path targetFile =
                    buildDirectory.toPath().resolve(KekropConfigExampleWriter.OUTPUT_FILE_NAME);
            KekropConfigExampleWriter.write(descriptors, targetFile, logBridge);
        } catch (DependencyResolutionRequiredException e) {
            throw new MojoExecutionException(
                    "Kekrop could not resolve the project's runtime classpath", e);
        } catch (KekropLifecycleException e) {
            // KekropConfigDescriptorReader's own message already names the offending descriptor
            // location.
            throw new MojoExecutionException(
                    "Kekrop found an invalid config-key descriptor on the application's runtime classpath: "
                            + e.getMessage(),
                    e);
        } catch (IOException e) {
            // Raised while turning the runtime classpath into URLs (MalformedURLException), while
            // building/closing the runtime class loader, or while writing/removing
            // KekropConfigExampleWriter.OUTPUT_FILE_NAME.
            throw new MojoExecutionException(
                    "Kekrop could not build/close the runtime class loader or write '"
                            + KekropConfigExampleWriter.OUTPUT_FILE_NAME
                            + "'",
                    e);
        }
    }

    /**
     * Converts runtime-classpath path elements into {@code file:} URLs for a {@link URLClassLoader}.
     * <p>
     * Deliberately duplicated from {@code KekropGenerationPipeline.toUrls}, not shared: that method is {@code private}
     * and the two goals convert different classpath scopes for different purposes; the method itself is
     * seven lines with no state, so extracting a shared seam for it would cost more than it saves.
     *
     * @param classpathElements the classpath path elements, never {@code null}
     * @return the corresponding URLs in the same order; never {@code null} and never containing a
     *         {@code null} element - the returned array is always fully populated
     * @throws IOException if a path cannot be turned into a URL (a {@code MalformedURLException})
     */
    // The return type is deliberately unannotated: the array-type position (URL @NotNull []) is
    // unavailable in a Mojo source (see fact MAVEN-PLUGIN-QDOX-1), and the modifier
    // position would declare the wrong contract. The @return tag above is the contract.
    private static URL[] toUrls(@NotNull List<String> classpathElements) throws IOException {
        URL[] urls = new URL[classpathElements.size()];
        for (int i = 0; i < classpathElements.size(); i++) {
            // File -> URI -> URL is the non-deprecated path that escapes spaces/special chars
            // correctly.
            urls[i] = new File(classpathElements.get(i)).toURI().toURL();
        }
        return urls;
    }
}
