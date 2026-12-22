package org.kekrop.maven;

import java.io.File;
import java.io.IOException;
import java.net.URLClassLoader;
import java.util.List;
import javax.inject.Inject;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;
import org.apache.maven.project.MavenProject;
import org.eclipse.aether.RepositorySystem;
import org.eclipse.aether.RepositorySystemSession;
import org.kekrop.engine.ReleaseAction;
import org.kekrop.engine.ReleaseActionContext;
import org.kekrop.engine.ReleaseActionLoader;

/**
 * The {@code kekrop:seal-schema-changes} goal (design record
 * fact {@code ENGINE-RELEASE-1}): the feature-agnostic
 * <b>release-action extension point</b>.
 * <p>
 * <b>Never bound to a lifecycle phase — deliberately.</b> A build must not
 * rewrite the source tree, so an ordinary {@code mvn verify} must never run this goal; it is run once,
 * explicitly, by name, in a consumer's own release step, after the version is set to a non-{@code
 * SNAPSHOT} value and before the release commit: {@code mvn kekrop:seal-schema-changes}.
 * <p>
 * <b>Feature-agnostic by construction — this class carries no database-specific (or any other
 * feature-specific) logic at all.</b> It discovers every {@link ReleaseAction} contributed by the
 * project's own dependencies, <i>the identical way {@code generate} discovers a {@code Handler}</i>
 * ({@link HandlerLayerBuilder}, shared with {@link KekropMojo}) — {@code ServiceLoader}, over the resolved
 * handler layer, never the user project's own classpath — and simply runs every one it finds, in
 * discovery order. Zero discovered actions is not a failure: the goal writes nothing and succeeds. All of
 * this release's own database logic lives in {@code kekrop-database-handler}'s own contributed action
 * (see facts DATABASE-HANDLER-SEAL-1 to DATABASE-HANDLER-SEAL-8); this class
 * has no compile dependency on that module, or on any other feature module, in either direction.
 * <p>
 * <b>The three inputs every {@link ReleaseAction} receives are fixed here, not decided by the action
 * itself.</b> {@link ReleaseActionContext} carries the project's own base directory
 * ({@code ${project.basedir}}), its main resources directory (the standard Maven layout,
 * {@code src/main/resources} — a project with a customized {@code <resources>} configuration is out of
 * this goal's first slice), and the project's own version string exactly as Maven resolves it (a
 * {@code -SNAPSHOT} suffix included when present — refusing that is each contributed action's own call,
 * mirroring the fact that this goal itself has no opinion on what "releasable" means for a given action).
 * <p>
 * Bound to {@link ResolutionScope#COMPILE} so {@code project.getArtifacts()} is populated for
 * {@link HandlerLayerBuilder}'s own descriptor scan — the identical requirement {@code generate} already
 * has, for the identical reason.
 */
@Mojo(
        name = "seal-schema-changes",
        requiresDependencyResolution = ResolutionScope.COMPILE,
        threadSafe = true)
public class KekropSealSchemaChangesMojo extends AbstractMojo {

    /**
     * The project being built — the source of the resolved dependencies {@link HandlerLayerBuilder} scans
     * for a contributed {@link ReleaseAction}. Read-only: injected by Maven, not set by the user.
     */
    @Parameter(defaultValue = "${project}", readonly = true, required = true)
    @SuppressWarnings("unused")
    private MavenProject project;

    /**
     * The project's own base directory ({@link ReleaseActionContext#projectBaseDir()}). Read-only: derived
     * from the project, not set by the user.
     */
    @Parameter(defaultValue = "${project.basedir}", readonly = true, required = true)
    @SuppressWarnings("unused")
    private File baseDirectory;

    /**
     * The project's main resources directory ({@link ReleaseActionContext#resourcesDir()}) — the standard
     * Maven layout, {@code src/main/resources}, sibling of the compiled-output folder. Read-only: derived
     * from the project, not set by the user; a project with a customized {@code <resources>} configuration
     * is out of this goal's first slice.
     */
    @Parameter(
            defaultValue = "${project.basedir}/src/main/resources",
            readonly = true,
            required = true)
    @SuppressWarnings("unused")
    private File resourcesDirectory;

    /**
     * The project's own version string ({@link ReleaseActionContext#projectVersion()}), exactly as Maven
     * resolves it. Read-only: derived from the project, not set by the user.
     */
    @Parameter(defaultValue = "${project.version}", readonly = true, required = true)
    @SuppressWarnings("unused")
    private String projectVersion;

    /**
     * The Maven artifact resolver (Aether), used by {@link HandlerLayerBuilder} to resolve each discovered
     * handler GAV plus its transitive closure. Injected by Maven as a build component via JSR-330
     * ({@code @Inject}) — the same mechanism {@link KekropMojo} already uses.
     */
    @Inject
    @SuppressWarnings("unused")
    private RepositorySystem repoSystem;

    /**
     * The current resolver session. Read-only: injected by Maven, not set by the user.
     */
    @Parameter(defaultValue = "${repositorySystemSession}", readonly = true, required = true)
    @SuppressWarnings("unused")
    private RepositorySystemSession repoSession;

    /**
     * Runs every discovered {@link ReleaseAction}, in discovery order, with the project's fixed {@link
     * ReleaseActionContext}; discovering none is a successful no-op.
     *
     * @throws MojoExecutionException if a project dependency ships an invalid handler descriptor, a
     *                                handler artifact cannot be resolved or its version differs from the
     *                                plugin's ({@link HandlerLayerBuilder#build}), the handler class loader
     *                                cannot be built or closed ({@link IOException}), or a contributed
     *                                action fails with an unchecked exception (its message is carried into
     *                                the wrapper)
     */
    @Override
    public void execute() throws MojoExecutionException {
        try (URLClassLoader handlerLayer =
                HandlerLayerBuilder.build(
                        project, repoSystem, repoSession, getClass().getClassLoader())) {
            List<ReleaseAction> actions = ReleaseActionLoader.load(handlerLayer);
            ReleaseActionContext context =
                    new ReleaseActionContext(
                            baseDirectory.toPath(), resourcesDirectory.toPath(), projectVersion);
            for (ReleaseAction action : actions) {
                action.run(context);
            }
        } catch (HandlerDescriptorException e) {
            // A dependency ships an invalid handler descriptor: fail the build, the message names
            // the jar
            // (the identical wrapping KekropMojo already applies for the same underlying
            // exception).
            throw new MojoExecutionException(
                    "Kekrop found an invalid handler descriptor on the project's dependencies: "
                            + e.getMessage(),
                    e);
        } catch (IOException e) {
            throw new MojoExecutionException(
                    "Kekrop could not build or close the handler class loader", e);
        } catch (RuntimeException e) {
            // A contributed ReleaseAction's own refusal (e.g. an existing target release file, a
            // -SNAPSHOT
            // version, a failing forgotten-entry check) surfaces as an unchecked exception from a
            // module this
            // Mojo has no compile dependency on (ReleaseAction#run declares none, mirroring
            // Handler#handle)
            // — wrapped here, once, so the goal fails the build with the action's own message
            // rather than a
            // bare stack trace with no Mojo-level context.
            throw new MojoExecutionException("Kekrop release action failed: " + e.getMessage(), e);
        }
    }
}
