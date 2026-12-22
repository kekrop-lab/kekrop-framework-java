package org.kekrop.maven;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.classfile.ClassFile;
import java.lang.classfile.MethodModel;
import java.lang.classfile.constantpool.Utf8Entry;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.stream.Stream;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.logging.SystemStreamLog;
import org.apache.maven.project.MavenProject;
import org.eclipse.aether.RepositorySystem;
import org.eclipse.aether.RepositorySystemSession;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.engine.EngineException;
import org.kekrop.engine.Handler;
import org.kekrop.maven.fixture.rerun.RerunHandler;
import org.kekrop.maven.fixture.rerun.RerunOrdinary;
import org.kekrop.maven.fixture.rerun.RerunTarget;
import org.kekrop.maven.fixture.rerun.RerunTargetGenerated;

/**
 * Oracle for rebuilding in one working directory without {@code mvn clean} after a generated class (or a
 * registered resource) changed: {@link PristineStore} and the engine's generated-output manifest working
 * together, run through {@code KekropGenerationPipeline} as {@code generate} and {@code generate-test} do.
 * <p>
 * Every scenario is the four-step run of the defect: (1) first run, (2) second run with nothing changed,
 * (3) the "source" changes so that the bytes of a generated artifact change, (4) a further run, which must
 * succeed and leave the new bytes. A "compile" is writing the inputs and a fresh, unwoven handled class
 * into the compiled-output folder, as the compiler does after a source change; a run without a "compile"
 * leaves the previous run's output in place, as a build with nothing to recompile does.
 * <p>
 * The two goals differ only in the folder (and so the pristine state) they work on; each scenario that
 * covers one goal has its twin for the other.
 */
@DisplayName("a rebuild without clean after a generated artifact changed")
class RebuildWithoutCleanTest {

    private static final String HANDLED_CLASS =
            RerunTarget.class.getName().replace('.', '/') + ".class";
    private static final String COMPANION_CLASS =
            RerunTarget.class.getName().replace('.', '/')
                    + RerunHandler.COMPANION_SUFFIX
                    + ".class";
    private static final String ORDINARY_CLASS =
            RerunOrdinary.class.getName().replace('.', '/') + ".class";
    private static final String HANDLER_SERVICE = "META-INF/services/" + Handler.class.getName();
    private static final String COMPANION_QNAME =
            RerunTarget.class.getName() + RerunHandler.COMPANION_SUFFIX;

    /** The two goals that run the bracket; they differ only in the folder and the pristine state they use. */
    private enum Goal {
        GENERATE("classes", "pristine", "pristine-index.properties"),
        GENERATE_TEST("test-classes", "pristine-test", "pristine-test-index.properties");

        private final String classesFolder;
        private final String pristineFolder;
        private final String indexName;

        Goal(
                @NotNull String classesFolder,
                @NotNull String pristineFolder,
                @NotNull String indexName) {
            this.classesFolder = classesFolder;
            this.pristineFolder = pristineFolder;
            this.indexName = indexName;
        }
    }

    /** One working directory: the folders {@code KekropMojo} / {@code KekropGenerateTestMojo} wire. */
    private record Workspace(
            @NotNull Path classesDir,
            @NotNull Path pristineDir,
            @NotNull Path indexFile,
            @NotNull ClassLoader handlers) {

        @NotNull
        static Workspace of(@NotNull Path target, @NotNull Goal goal) throws IOException {
            Path kekrop = target.resolve("kekrop");
            Files.createDirectories(kekrop);
            Path serviceFile = kekrop.resolve("handler-registration");
            Files.write(serviceFile, List.of(RerunHandler.class.getName()));
            ClassLoader handlers =
                    new SingleHandlerLoader(
                            RebuildWithoutCleanTest.class.getClassLoader(),
                            serviceFile.toUri().toURL());
            return new Workspace(
                    target.resolve(goal.classesFolder),
                    kekrop.resolve(goal.pristineFolder),
                    kekrop.resolve(goal.indexName),
                    handlers);
        }
    }

    // Pins ENGINE-MANIFEST-2.
    @Test
    @DisplayName(
            "generate: a generated class that changed is overwritten by the next run, no clean")
    void changedGeneratedClassIsRegeneratedWithoutCleanByGenerate(@TempDir Path target)
            throws Exception {
        assertChangedGeneratedClassSurvivesRebuilds(Workspace.of(target, Goal.GENERATE));
    }

    // Pins ENGINE-MANIFEST-2.
    @Test
    @DisplayName(
            "generate-test: a generated class that changed is overwritten by the next run, no clean")
    void changedGeneratedClassIsRegeneratedWithoutCleanByGenerateTest(@TempDir Path target)
            throws Exception {
        assertChangedGeneratedClassSurvivesRebuilds(Workspace.of(target, Goal.GENERATE_TEST));
    }

    // Pins ENGINE-MANIFEST-2.
    @Test
    @DisplayName(
            "generate: a registered resource that changed is overwritten by the next run, no clean")
    void changedRegisteredResourceIsOverwrittenWithoutCleanByGenerate(@TempDir Path target)
            throws Exception {
        assertChangedResourceSurvivesRebuilds(Workspace.of(target, Goal.GENERATE));
    }

    // Pins ENGINE-MANIFEST-2.
    @Test
    @DisplayName(
            "generate-test: a registered resource that changed is overwritten by the next run, no clean")
    void changedRegisteredResourceIsOverwrittenWithoutCleanByGenerateTest(@TempDir Path target)
            throws Exception {
        assertChangedResourceSurvivesRebuilds(Workspace.of(target, Goal.GENERATE_TEST));
    }

    // Pins ENGINE-MANIFEST-2.
    @Test
    @DisplayName("a class the engine generated never enters the pristine snapshot or its index")
    void generatedClassNeverEntersThePristineStore(@TempDir Path target) throws Exception {
        Workspace workspace = Workspace.of(target, Goal.GENERATE);
        compile(workspace, 1, "one");
        generate(workspace);
        generate(workspace);
        compile(workspace, 2, "one");

        generate(workspace);

        assertThat(workspace.pristineDir.resolve(COMPANION_CLASS))
                .as("pristine copy of a class the engine generated")
                .doesNotExist();
        assertThat(readIndex(workspace.indexFile).keySet())
                .as("classes the pristine index lists")
                .doesNotContain(COMPANION_CLASS);
    }

    // Pins ENGINE-MANIFEST-2.
    @Test
    @DisplayName(
            "a tree the old plugin left after the changing run (new bytes on disk, stale pristine copy indexed) heals on the next run")
    void treeLeftByTheOldPluginAfterTheChangingRunIsHealed(@TempDir Path target) throws Exception {
        Workspace workspace = Workspace.of(target, Goal.GENERATE);
        byte[] oldBytes = oldPluginTreeAfterTheChangingRun(workspace);

        generate(workspace);

        assertThat(invokeValue(workspace)).as("value after the healing run").isEqualTo(2);
        assertThat(companionBytes(workspace))
                .as("the stale bytes were not put back")
                .isNotEqualTo(oldBytes);
        generate(workspace);
        assertThat(invokeValue(workspace)).as("value after a further run").isEqualTo(2);
    }

    // Pins ENGINE-MANIFEST-2.
    @Test
    @DisplayName(
            "a tree the old plugin left after the failed run (old bytes restored over the new ones) heals or names mvn clean")
    void treeLeftByTheOldPluginAfterTheFailedRunIsHealedOrNamesMvnClean(@TempDir Path target)
            throws Exception {
        Workspace workspace = Workspace.of(target, Goal.GENERATE);
        byte[] oldBytes = oldPluginTreeAfterTheChangingRun(workspace);
        // The failed run restored the old bytes of the generated class and the compiler's bytes of
        // the
        // handled class, then died in the engine: the index, the pristine copies and the manifest
        // stay.
        Files.write(workspace.classesDir.resolve(COMPANION_CLASS), oldBytes);
        copyOwnClass(RerunTarget.class, workspace.classesDir.resolve(HANDLED_CLASS));

        Throwable failure = catchThrowable(() -> generate(workspace));

        if (failure == null) {
            assertThat(invokeValue(workspace)).as("value after the healing run").isEqualTo(2);
        } else {
            assertThat(failure).hasMessageContaining("mvn clean");
        }
    }

    // Pins ENGINE-MANIFEST-2.
    @Test
    @DisplayName(
            "the pristine store finds the engine's manifest where and how the engine wrote it, also for a path with spaces and non-ASCII characters")
    void pristineStoreReadsTheManifestTheEngineWrote(@TempDir Path target) throws Exception {
        Workspace workspace = Workspace.of(target.resolve("my build ü"), Goal.GENERATE);
        compile(workspace, 1, "one");
        generate(workspace);
        assertThat(manifestFiles(workspace))
                .as("manifest the engine wrote beside the classes folder")
                .hasSize(1);

        Map<String, String> snapshot =
                PristineStore.beforeGenerate(
                        workspace.classesDir, workspace.pristineDir, workspace.indexFile);

        assertThat(snapshot)
                .as("classes snapshotted as the compiler's output")
                .containsKey(HANDLED_CLASS)
                .doesNotContainKey(COMPANION_CLASS);
    }

    /**
     * Brings the working directory into the state the old plugin left after the run that changed the
     * generated class: the new bytes on disk and in the engine's manifest, the OLD bytes as the pristine
     * copy, and the index listing that class (with the hash of the new bytes) next to the rows the tree
     * already had, so the handled class keeps its row. Returns the old bytes.
     */
    private static byte @NotNull [] oldPluginTreeAfterTheChangingRun(@NotNull Workspace workspace)
            throws IOException {
        compile(workspace, 1, "one");
        generate(workspace);
        byte[] oldBytes = companionBytes(workspace);
        compile(workspace, 2, "one");
        generate(workspace);
        Path pristineCopy = workspace.pristineDir.resolve(COMPANION_CLASS);
        Files.createDirectories(pristineCopy.getParent());
        Files.write(pristineCopy, oldBytes);
        addIndexRow(
                workspace.indexFile,
                COMPANION_CLASS,
                PristineStore.sha256(workspace.classesDir.resolve(COMPANION_CLASS)));
        return oldBytes;
    }

    private static byte @NotNull [] companionBytes(@NotNull Workspace workspace)
            throws IOException {
        return Files.readAllBytes(workspace.classesDir.resolve(COMPANION_CLASS));
    }

    @NotNull
    private static List<Path> manifestFiles(@NotNull Workspace workspace) throws IOException {
        try (Stream<Path> files = Files.list(workspace.classesDir.resolveSibling("kekrop"))) {
            return files.filter(
                            file -> file.getFileName().toString().startsWith("generated-outputs-"))
                    .toList();
        }
    }

    // Pins ENGINE-MANIFEST-3.
    @Test
    @DisplayName("a foreign file at a generated path is still refused and left untouched")
    void foreignFileAtGeneratedPathIsStillRefused(@TempDir Path target) throws Exception {
        Workspace workspace = Workspace.of(target, Goal.GENERATE);
        compile(workspace, 1, "one");
        generate(workspace);
        generate(workspace);
        Path companion = workspace.classesDir.resolve(COMPANION_CLASS);
        byte[] foreign = ownCompiledBytes();
        Files.write(companion, foreign);

        assertThatThrownBy(() -> generate(workspace))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(COMPANION_QNAME);
        assertThat(Files.readAllBytes(companion)).as("the foreign file").isEqualTo(foreign);
    }

    // Pins MAVEN-PLUGIN-PRISTINE-5.
    @Test
    @DisplayName(
            "a source class rewritten by a handler is restored to the compiler's bytes before every run")
    void rewrittenSourceClassIsRestoredBeforeEveryRun(@TempDir Path target) throws Exception {
        Workspace workspace = Workspace.of(target, Goal.GENERATE);
        compile(workspace, 1, "one");
        generate(workspace);
        generate(workspace);

        generate(workspace);

        Path handled = workspace.classesDir.resolve(HANDLED_CLASS);
        assertThat(methodNames(handled))
                .as("methods of the handled class after three runs")
                .containsOnlyOnce(RerunHandler.EDIT_METHOD);
        BytecodeAssertions.assertValid(Files.readAllBytes(handled), workspace.classesDir);
    }

    // Pins MAVEN-PLUGIN-PRISTINE-10.
    @Test
    @DisplayName(
            "an ordinary or handled class the user deletes does not come back and the generated output stays")
    void deletedClassesDoNotComeBack(@TempDir Path target) throws Exception {
        Workspace workspace = Workspace.of(target, Goal.GENERATE);
        compile(workspace, 1, "one");
        Path ordinary = workspace.classesDir.resolve(ORDINARY_CLASS);
        copyOwnClass(RerunOrdinary.class, ordinary);
        generate(workspace);
        generate(workspace);
        Files.delete(ordinary);
        Files.delete(workspace.classesDir.resolve(HANDLED_CLASS));

        generate(workspace);

        assertThat(ordinary).as("the deleted ordinary class").doesNotExist();
        assertThat(workspace.classesDir.resolve(HANDLED_CLASS))
                .as("the deleted handled class")
                .doesNotExist();
        assertThat(workspace.classesDir.resolve(COMPANION_CLASS))
                .as("generated class no run reproduced")
                .exists();
    }

    // Pins ENGINE-MANIFEST-11.
    @Test
    @DisplayName(
            "a once-generated path that becomes a handled source class builds on every later run, restored or fresh as before")
    void generatedPathThatBecomesAHandledSourceClassBuildsOnEveryRun(@TempDir Path target)
            throws Exception {
        Workspace workspace = Workspace.of(target, Goal.GENERATE);
        compile(workspace, 1, "one");
        generate(workspace);
        // The generator goes away and the user's own class takes the generated path; a handler
        // rewrites it.
        Files.delete(workspace.classesDir.resolve(HANDLED_CLASS));
        Path userClass = workspace.classesDir.resolve(COMPANION_CLASS);
        copyOwnClass(RerunTargetGenerated.class, userClass);
        generate(workspace);
        assertThat(methodNames(userClass)).containsOnlyOnce(RerunHandler.EDIT_METHOD);

        generate(workspace);
        generate(workspace);

        assertThat(methodNames(userClass))
                .as("methods after two unchanged runs")
                .containsOnlyOnce(RerunHandler.EDIT_METHOD);
        copyOwnClass(RerunTargetGenerated.class, userClass);
        generate(workspace);
        assertThat(methodNames(userClass))
                .as("methods after recompiling the class")
                .containsOnlyOnce(RerunHandler.EDIT_METHOD);
        BytecodeAssertions.assertValid(Files.readAllBytes(userClass), workspace.classesDir);
    }

    // Pins ENGINE-MANIFEST-11.
    @Test
    @DisplayName(
            "a handled source class that is removed and replaced by the generated class of the same path builds on every later run")
    void handledSourceClassReplacedByTheGeneratedClassBuildsOnEveryRun(@TempDir Path target)
            throws Exception {
        Workspace workspace = Workspace.of(target, Goal.GENERATE);
        compile(workspace, 1, "one");
        generate(workspace);
        Files.delete(workspace.classesDir.resolve(HANDLED_CLASS));
        Path path = workspace.classesDir.resolve(COMPANION_CLASS);
        copyOwnClass(RerunTargetGenerated.class, path);
        generate(workspace);
        generate(workspace);
        // The way back: the user's class is removed and the generator is compiled again.
        Files.delete(path);
        compile(workspace, 3, "one");

        generate(workspace);
        generate(workspace);

        assertThat(invokeValue(workspace)).as("value of the generated class").isEqualTo(3);
        compile(workspace, 4, "one");
        generate(workspace);
        assertThat(invokeValue(workspace)).as("value after a changed rebuild").isEqualTo(4);
    }

    // Pins MAVEN-PLUGIN-PRISTINE-10.
    @Test
    @DisplayName("an ordinary class the user renames does not come back under its old name")
    void renamedOrdinaryClassDoesNotComeBack(@TempDir Path target) throws Exception {
        Workspace workspace = Workspace.of(target, Goal.GENERATE);
        compile(workspace, 1, "one");
        Path ordinary = workspace.classesDir.resolve(ORDINARY_CLASS);
        copyOwnClass(RerunOrdinary.class, ordinary);
        generate(workspace);
        generate(workspace);
        Path renamed = workspace.classesDir.resolve("org/kekrop/it/Renamed.class");
        Files.createDirectories(renamed.getParent());
        Files.move(ordinary, renamed);

        generate(workspace);

        assertThat(ordinary).as("the old name of the renamed class").doesNotExist();
        assertThat(renamed).as("the new name of the renamed class").exists();
    }

    private void assertChangedGeneratedClassSurvivesRebuilds(@NotNull Workspace workspace)
            throws Exception {
        compile(workspace, 1, "one");
        generate(workspace);
        generate(workspace);
        compile(workspace, 2, "one");
        generate(workspace);

        generate(workspace);

        assertThat(invokeValue(workspace)).as("value of the generated class").isEqualTo(2);
        BytecodeAssertions.assertValid(
                Files.readAllBytes(workspace.classesDir.resolve(COMPANION_CLASS)),
                workspace.classesDir);
        // Two more runs, nothing changed: the tree stays healthy.
        generate(workspace);
        generate(workspace);
        assertThat(invokeValue(workspace)).as("value after two further runs").isEqualTo(2);
    }

    private void assertChangedResourceSurvivesRebuilds(@NotNull Workspace workspace)
            throws Exception {
        compile(workspace, 1, "one");
        generate(workspace);
        generate(workspace);
        compile(workspace, 1, "two");
        generate(workspace);

        generate(workspace);

        Path resource = workspace.classesDir.resolve(RerunHandler.OUTPUT_RESOURCE);
        assertThat(Files.readString(resource, StandardCharsets.UTF_8))
                .as("registered resource after the rebuild")
                .isEqualTo("two");
        generate(workspace);
        generate(workspace);
        assertThat(Files.readString(resource, StandardCharsets.UTF_8))
                .as("registered resource after two further runs")
                .isEqualTo("two");
    }

    /**
     * What the compiler does after a source change: writes the inputs and replaces the handled class by a
     * fresh, unwoven one.
     */
    private static void compile(
            @NotNull Workspace workspace, int classValue, @NotNull String resourceText)
            throws IOException {
        Path classInput = workspace.classesDir.resolve(RerunHandler.CLASS_INPUT);
        Files.createDirectories(classInput.getParent());
        Files.writeString(classInput, Integer.toString(classValue), StandardCharsets.UTF_8);
        Files.writeString(
                workspace.classesDir.resolve(RerunHandler.RESOURCE_INPUT),
                resourceText,
                StandardCharsets.UTF_8);
        copyOwnClass(RerunTarget.class, workspace.classesDir.resolve(HANDLED_CLASS));
    }

    /** One run of the goal, through the pipeline both Mojos call. */
    private static void generate(@NotNull Workspace workspace) throws IOException {
        try {
            KekropGenerationPipeline.run(
                    workspace.classesDir,
                    workspace.pristineDir,
                    workspace.indexFile,
                    List.of(workspace.classesDir.toString()),
                    new MavenProject(),
                    unused(RepositorySystem.class),
                    unused(RepositorySystemSession.class),
                    workspace.handlers,
                    new MavenLogBridge(new SystemStreamLog()));
        } catch (MojoExecutionException e) {
            throw new AssertionError("the pipeline failed to resolve handlers", e);
        }
    }

    /** The resolver is not reached: the project declares no dependency that ships a handler. */
    @NotNull
    private static <T> T unused(@NotNull Class<T> type) {
        return type.cast(
                Proxy.newProxyInstance(
                        type.getClassLoader(),
                        new Class<?>[] {type},
                        (proxy, method, arguments) -> {
                            throw new UnsupportedOperationException(method.getName());
                        }));
    }

    private static int invokeValue(@NotNull Workspace workspace) throws Exception {
        URL[] urls = {workspace.classesDir.toUri().toURL()};
        try (URLClassLoader loader =
                new URLClassLoader(urls, ClassLoader.getPlatformClassLoader())) {
            Class<?> generated = Class.forName(COMPANION_QNAME, true, loader);
            return (int) generated.getDeclaredMethod(RerunHandler.VALUE_METHOD).invoke(null);
        }
    }

    @NotNull
    private static List<String> methodNames(@NotNull Path classFile) throws IOException {
        return ClassFile.of().parse(Files.readAllBytes(classFile)).methods().stream()
                .map(MethodModel::methodName)
                .map(Utf8Entry::stringValue)
                .toList();
    }

    private static void copyOwnClass(@NotNull Class<?> type, @NotNull Path destination)
            throws IOException {
        Files.createDirectories(destination.getParent());
        try (InputStream in = classBytesStream(type.getName())) {
            Files.copy(in, destination, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** The compiled bytes of this test class: a valid, unannotated class no handler reacts to. */
    private static byte @NotNull [] ownCompiledBytes() throws IOException {
        try (InputStream in = classBytesStream(RebuildWithoutCleanTest.class.getName())) {
            return in.readAllBytes();
        }
    }

    @NotNull
    private static InputStream classBytesStream(@NotNull String className) {
        InputStream in =
                RebuildWithoutCleanTest.class
                        .getClassLoader()
                        .getResourceAsStream(className.replace('.', '/') + ".class");
        assertThat(in).as("compiled class " + className).isNotNull();
        return in;
    }

    @NotNull
    private static Properties readIndex(@NotNull Path indexFile) throws IOException {
        Properties properties = new Properties();
        if (Files.isRegularFile(indexFile)) {
            try (InputStream in = Files.newInputStream(indexFile)) {
                properties.load(in);
            }
        }
        return properties;
    }

    /** Adds one row to the index, keeping every row (and the format marker) it already has. */
    private static void addIndexRow(
            @NotNull Path indexFile, @NotNull String key, @NotNull String hash) throws IOException {
        Properties properties = readIndex(indexFile);
        properties.setProperty(key, hash);
        try (OutputStream out = Files.newOutputStream(indexFile)) {
            properties.store(out, "state left by the old plugin");
        }
    }

    /**
     * A class loader that serves one caller-supplied registration for the handler service and delegates
     * everything else, so the run sees only the oracle's handler although the test classpath carries other
     * handlers.
     */
    private static final class SingleHandlerLoader extends ClassLoader {
        @NotNull private final URL serviceUrl;

        SingleHandlerLoader(@NotNull ClassLoader parent, @NotNull URL serviceUrl) {
            super(parent);
            this.serviceUrl = serviceUrl;
        }

        @Override
        public Enumeration<URL> getResources(String name) throws IOException {
            if (HANDLER_SERVICE.equals(name)) {
                return Collections.enumeration(Collections.singletonList(serviceUrl));
            }
            return super.getResources(name);
        }
    }
}
