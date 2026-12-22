package org.kekrop.maven;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassTransform;
import java.lang.constant.ConstantDescs;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.apache.maven.plugin.logging.SystemStreamLog;
import org.apache.maven.project.MavenProject;
import org.eclipse.aether.RepositorySystem;
import org.eclipse.aether.RepositorySystemSession;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.engine.EngineException;
import org.kekrop.engine.Handler;
import org.kekrop.maven.fixture.failedrun.FailedRunFirst;
import org.kekrop.maven.fixture.failedrun.FailedRunHandler;
import org.kekrop.maven.fixture.failedrun.FailedRunSecond;
import org.kekrop.maven.fixture.failedrun.KillPoint;

/**
 * Oracle for the build that follows a failed one, without {@code mvn clean}: it must leave the class
 * files a build right after {@code clean} leaves. Every scenario runs the real {@link
 * KekropGenerationPipeline} with the wiring of {@code generate} or {@code generate-test}.
 * <p>
 * A "compile" writes the unwoven handled classes into the classes folder, as the compiler does. A build
 * with nothing to recompile leaves the previous output in place. The causes of the failures lie outside
 * the sources, so removing them recompiles nothing.
 */
@DisplayName("a rebuild without clean after a failed run")
class FailedRunRebuildTest {

    private static final List<Class<?>> HANDLED =
            List.of(FailedRunFirst.class, FailedRunSecond.class);

    /** The two goals that run the pipeline; they differ only in the folders they work on. */
    enum Goal {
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

    // Pins MAVEN-PLUGIN-PRISTINE-2.
    @Test
    @DisplayName("generate: a class written before a write error is not processed a second time")
    void buildAfterWriteFailureBetweenClassesEqualsCleanBuildByGenerate(@TempDir Path dir)
            throws Exception {
        assertBuildAfterWriteFailureBetweenClassesEqualsCleanBuild(Goal.GENERATE, dir);
    }

    // Pins MAVEN-PLUGIN-PRISTINE-2.
    @Test
    @DisplayName(
            "generate-test: a class written before a write error is not processed a second time")
    void buildAfterWriteFailureBetweenClassesEqualsCleanBuildByGenerateTest(@TempDir Path dir)
            throws Exception {
        assertBuildAfterWriteFailureBetweenClassesEqualsCleanBuild(Goal.GENERATE_TEST, dir);
    }

    // Pins MAVEN-PLUGIN-PRISTINE-2.
    @Test
    @DisplayName(
            "generate: a run that fails after every class is written does not break the next build")
    void buildAfterFailureFollowingAllClassWritesEqualsCleanBuildByGenerate(@TempDir Path dir)
            throws Exception {
        assertBuildAfterFailureFollowingAllClassWritesEqualsCleanBuild(Goal.GENERATE, dir);
    }

    // Pins MAVEN-PLUGIN-PRISTINE-2.
    @Test
    @DisplayName(
            "generate-test: a run that fails after every class is written does not break the next build")
    void buildAfterFailureFollowingAllClassWritesEqualsCleanBuildByGenerateTest(@TempDir Path dir)
            throws Exception {
        assertBuildAfterFailureFollowingAllClassWritesEqualsCleanBuild(Goal.GENERATE_TEST, dir);
    }

    // Pins MAVEN-PLUGIN-PRISTINE-2.
    @Test
    @DisplayName(
            "generate: a process killed between two class writes does not break the next build")
    void buildAfterKillBetweenTwoWritesEqualsCleanBuildByGenerate(@TempDir Path dir)
            throws Exception {
        assertBuildAfterKillBetweenTwoWritesEqualsCleanBuild(Goal.GENERATE, dir);
    }

    // Pins MAVEN-PLUGIN-PRISTINE-2.
    @Test
    @DisplayName(
            "generate-test: a process killed between two class writes does not break the next build")
    void buildAfterKillBetweenTwoWritesEqualsCleanBuildByGenerateTest(@TempDir Path dir)
            throws Exception {
        assertBuildAfterKillBetweenTwoWritesEqualsCleanBuild(Goal.GENERATE_TEST, dir);
    }

    // Pins MAVEN-PLUGIN-PRISTINE-2.
    @Test
    @DisplayName(
            "generate: a failed run over recompiled classes, after a successful build, does not break the next build")
    void buildAfterFailedRunOverRecompiledClassesEqualsCleanBuildByGenerate(@TempDir Path dir)
            throws Exception {
        assertBuildAfterFailedRunOverRecompiledClassesEqualsCleanBuild(Goal.GENERATE, dir);
    }

    // Pins MAVEN-PLUGIN-PRISTINE-2.
    @Test
    @DisplayName(
            "generate-test: a failed run over recompiled classes, after a successful build, does not break the next build")
    void buildAfterFailedRunOverRecompiledClassesEqualsCleanBuildByGenerateTest(@TempDir Path dir)
            throws Exception {
        assertBuildAfterFailedRunOverRecompiledClassesEqualsCleanBuild(Goal.GENERATE_TEST, dir);
    }

    // Pins MAVEN-PLUGIN-PRISTINE-2.
    @Test
    @DisplayName("generate: a failed run over unchanged output of a successful build is repaired")
    void buildAfterFailedRunOverUnchangedOutputEqualsCleanBuildByGenerate(@TempDir Path dir)
            throws Exception {
        assertBuildAfterFailedRunOverUnchangedOutputEqualsCleanBuild(Goal.GENERATE, dir);
    }

    // Pins MAVEN-PLUGIN-PRISTINE-2.
    @Test
    @DisplayName(
            "generate-test: a failed run over unchanged output of a successful build is repaired")
    void buildAfterFailedRunOverUnchangedOutputEqualsCleanBuildByGenerateTest(@TempDir Path dir)
            throws Exception {
        assertBuildAfterFailedRunOverUnchangedOutputEqualsCleanBuild(Goal.GENERATE_TEST, dir);
    }

    // Pins MAVEN-PLUGIN-PRISTINE-2.
    @Test
    @DisplayName("generate: a second build with nothing changed equals the clean build")
    void secondBuildWithoutChangesEqualsCleanBuildByGenerate(@TempDir Path dir) throws Exception {
        assertSecondBuildWithoutChangesEqualsCleanBuild(Goal.GENERATE, dir);
    }

    // Pins MAVEN-PLUGIN-PRISTINE-2.
    @Test
    @DisplayName("generate-test: a second build with nothing changed equals the clean build")
    void secondBuildWithoutChangesEqualsCleanBuildByGenerateTest(@TempDir Path dir)
            throws Exception {
        assertSecondBuildWithoutChangesEqualsCleanBuild(Goal.GENERATE_TEST, dir);
    }

    // Pins MAVEN-PLUGIN-PRISTINE-2.
    @Test
    @DisplayName("generate: a second build after one recompiled class equals the clean build")
    void secondBuildAfterOneChangedSourceEqualsCleanBuildByGenerate(@TempDir Path dir)
            throws Exception {
        assertSecondBuildAfterOneChangedSourceEqualsCleanBuild(Goal.GENERATE, dir);
    }

    // Pins MAVEN-PLUGIN-PRISTINE-2.
    @Test
    @DisplayName("generate-test: a second build after one recompiled class equals the clean build")
    void secondBuildAfterOneChangedSourceEqualsCleanBuildByGenerateTest(@TempDir Path dir)
            throws Exception {
        assertSecondBuildAfterOneChangedSourceEqualsCleanBuild(Goal.GENERATE_TEST, dir);
    }

    private static void assertBuildAfterWriteFailureBetweenClassesEqualsCleanBuild(
            @NotNull Goal goal, @NotNull Path dir) throws Exception {
        Workspace clean = Workspace.of(goal, dir.resolve("clean"));
        compile(clean, false);
        run(clean);
        Workspace failed = Workspace.of(goal, dir.resolve("failed"));
        compile(failed, false);
        Path blocker = blockCompanionPackage(failed);
        assertThatThrownBy(() -> run(failed)).isInstanceOf(EngineException.class);
        assertThat(rewrittenClasses(failed)).as("classes written before the failure").isNotEmpty();
        unblock(blocker);

        run(failed);

        assertSameClassesAsCleanBuild(failed, clean);
    }

    private static void assertBuildAfterFailureFollowingAllClassWritesEqualsCleanBuild(
            @NotNull Goal goal, @NotNull Path dir) throws Exception {
        Workspace clean = Workspace.of(goal, dir.resolve("clean"));
        compile(clean, false);
        run(clean);
        Workspace failed = Workspace.of(goal, dir.resolve("failed"));
        compile(failed, false);
        Path blocker = blockBuildArtifact(failed);
        assertThatThrownBy(() -> run(failed)).isInstanceOf(EngineException.class);
        assertThat(rewrittenClasses(failed)).as("classes written before the failure").hasSize(2);
        unblock(blocker);

        run(failed);

        assertSameClassesAsCleanBuild(failed, clean);
    }

    private static void assertBuildAfterKillBetweenTwoWritesEqualsCleanBuild(
            @NotNull Goal goal, @NotNull Path dir) throws Exception {
        Workspace clean = Workspace.of(goal, dir.resolve("clean"));
        compile(clean, false);
        run(clean);
        Workspace killed = Workspace.of(goal, dir.resolve("killed"));
        compile(killed, false);
        runKilledBetweenWrites(killed, dir.resolve("disk-at-kill"));
        assertThat(rewrittenClasses(killed)).as("classes written before the kill").hasSize(1);

        run(killed);

        assertSameClassesAsCleanBuild(killed, clean);
    }

    private static void assertBuildAfterFailedRunOverRecompiledClassesEqualsCleanBuild(
            @NotNull Goal goal, @NotNull Path dir) throws Exception {
        Workspace clean = Workspace.of(goal, dir.resolve("clean"));
        compile(clean, true);
        run(clean);
        Workspace failed = Workspace.of(goal, dir.resolve("failed"));
        compile(failed, false);
        run(failed);
        compile(failed, true);
        Path blocker = blockBuildArtifact(failed);
        assertThatThrownBy(() -> run(failed)).isInstanceOf(EngineException.class);
        unblock(blocker);

        run(failed);

        assertSameClassesAsCleanBuild(failed, clean);
    }

    private static void assertBuildAfterFailedRunOverUnchangedOutputEqualsCleanBuild(
            @NotNull Goal goal, @NotNull Path dir) throws Exception {
        Workspace clean = Workspace.of(goal, dir.resolve("clean"));
        compile(clean, false);
        run(clean);
        Workspace failed = Workspace.of(goal, dir.resolve("failed"));
        compile(failed, false);
        run(failed);
        Path blocker = blockBuildArtifact(failed);
        assertThatThrownBy(() -> run(failed)).isInstanceOf(EngineException.class);
        unblock(blocker);

        run(failed);

        assertSameClassesAsCleanBuild(failed, clean);
    }

    private static void assertSecondBuildWithoutChangesEqualsCleanBuild(
            @NotNull Goal goal, @NotNull Path dir) throws Exception {
        Workspace clean = Workspace.of(goal, dir.resolve("clean"));
        compile(clean, false);
        run(clean);
        Workspace twice = Workspace.of(goal, dir.resolve("twice"));
        compile(twice, false);
        run(twice);

        run(twice);

        assertSameClassesAsCleanBuild(twice, clean);
    }

    private static void assertSecondBuildAfterOneChangedSourceEqualsCleanBuild(
            @NotNull Goal goal, @NotNull Path dir) throws Exception {
        Workspace clean = Workspace.of(goal, dir.resolve("clean"));
        compileOne(clean, FailedRunFirst.class, true);
        compileOne(clean, FailedRunSecond.class, false);
        run(clean);
        Workspace changed = Workspace.of(goal, dir.resolve("changed"));
        compile(changed, false);
        run(changed);
        compileOne(changed, FailedRunFirst.class, true);

        run(changed);

        assertSameClassesAsCleanBuild(changed, clean);
    }

    /** One working directory: the folders the goal's Mojo wires into the pipeline. */
    record Workspace(
            @NotNull Path target,
            @NotNull Path classesDir,
            @NotNull Path pristineDir,
            @NotNull Path indexFile,
            @NotNull Path handlerService) {

        @NotNull
        static Workspace of(@NotNull Goal goal, @NotNull Path root) throws IOException {
            Path target = root.resolve("target");
            Path kekrop = target.resolve("kekrop");
            Files.createDirectories(kekrop);
            Path serviceFile = root.resolve("handler-registration");
            Files.write(serviceFile, List.of(FailedRunHandler.class.getName()));
            return new Workspace(
                    target,
                    target.resolve(goal.classesFolder),
                    kekrop.resolve(goal.pristineFolder),
                    kekrop.resolve(goal.indexName),
                    serviceFile);
        }
    }

    static void run(@NotNull Workspace workspace) throws Exception {
        run(workspace, null);
    }

    static void run(@NotNull Workspace workspace, @Nullable Runnable atKillPoint) throws Exception {
        ClassLoader pluginRealm =
                new PluginRealm(
                        FailedRunRebuildTest.class.getClassLoader(),
                        workspace.handlerService.toUri().toURL(),
                        atKillPoint);
        KekropGenerationPipeline.run(
                workspace.classesDir,
                workspace.pristineDir,
                workspace.indexFile,
                List.of(workspace.classesDir.toString()),
                new MavenProject(),
                unused(RepositorySystem.class),
                unused(RepositorySystemSession.class),
                pluginRealm,
                new MavenLogBridge(new SystemStreamLog()));
    }

    /**
     * Leaves the working directory as a process killed between two class writes leaves it: the target
     * folder is copied aside while the engine is between those writes and put back after the run, so
     * nothing the run does afterwards, cleanup included, survives.
     */
    static void runKilledBetweenWrites(@NotNull Workspace workspace, @NotNull Path snapshot)
            throws Exception {
        run(workspace, () -> copyTree(workspace.target, snapshot));
        assertThat(snapshot).as("disk state at the kill point").isDirectory();
        deleteTree(workspace.target);
        copyTree(snapshot, workspace.target);
    }

    /** A regular file where the companions' package folder belongs: their write fails. */
    @NotNull
    static Path blockCompanionPackage(@NotNull Workspace workspace) throws IOException {
        String packagePath = FailedRunHandler.class.getPackageName().replace('.', '/');
        Path blocker =
                workspace
                        .classesDir
                        .resolve(packagePath)
                        .resolve(FailedRunHandler.GENERATED_PACKAGE);
        Files.createDirectories(blocker.getParent());
        return Files.createFile(blocker);
    }

    /** A directory where the build artifact belongs: its write, after all classes, fails. */
    @NotNull
    static Path blockBuildArtifact(@NotNull Workspace workspace) throws IOException {
        Path blocker = workspace.target.resolve("kekrop").resolve(FailedRunHandler.ARTIFACT);
        Files.deleteIfExists(blocker);
        // Not empty, so that no way of putting a file there can replace the directory.
        Files.createDirectories(blocker);
        Files.createFile(blocker.resolve("occupied"));
        return blocker;
    }

    /** Removes what {@link #blockCompanionPackage} or {@link #blockBuildArtifact} put in the way. */
    static void unblock(@NotNull Path blocker) throws IOException {
        deleteTree(blocker);
    }

    static void compile(@NotNull Workspace workspace, boolean changedSource) throws IOException {
        for (Class<?> type : HANDLED) {
            compileOne(workspace, type, changedSource);
        }
    }

    /** Writes the unwoven class; a changed source is the same class with one more field. */
    static void compileOne(
            @NotNull Workspace workspace, @NotNull Class<?> type, boolean changedSource)
            throws IOException {
        byte[] bytes = compiledBytes(type);
        if (changedSource) {
            ClassFile classFile = ClassFile.of();
            bytes =
                    classFile.transformClass(
                            classFile.parse(bytes),
                            ClassTransform.endHandler(builder ->
                                    builder.withField(
                                            "changed",
                                            ConstantDescs.CD_int,
                                            ClassFile.ACC_PUBLIC)));
        }
        Path destination = classFileOf(workspace, type);
        Files.createDirectories(destination.getParent());
        Files.write(destination, bytes);
    }

    @NotNull
    static Path classFileOf(@NotNull Workspace workspace, @NotNull Class<?> type) {
        return workspace.classesDir.resolve(type.getName().replace('.', '/') + ".class");
    }

    static byte @NotNull [] compiledBytes(@NotNull Class<?> type) throws IOException {
        String resource = type.getName().replace('.', '/') + ".class";
        try (InputStream in = type.getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).as("compiled class " + resource).isNotNull();
            return in.readAllBytes();
        }
    }

    /** The handled classes whose bytes no longer are the compiler's. */
    @NotNull
    private static List<Class<?>> rewrittenClasses(@NotNull Workspace workspace)
            throws IOException {
        List<Class<?>> rewritten = new java.util.ArrayList<>();
        for (Class<?> type : HANDLED) {
            if (!java.util.Arrays.equals(
                    compiledBytes(type), Files.readAllBytes(classFileOf(workspace, type)))) {
                rewritten.add(type);
            }
        }
        return rewritten;
    }

    static void assertSameClassesAsCleanBuild(
            @NotNull Workspace workspace, @NotNull Workspace clean) throws IOException {
        Map<String, String> actual = describeClasses(workspace);
        assertThat(actual)
                .as("class files (methods and hash), compared with a build after clean")
                .containsExactlyEntriesOf(describeClasses(clean));
        for (String relativePath : actual.keySet()) {
            BytecodeAssertions.assertValid(
                    Files.readAllBytes(workspace.classesDir.resolve(relativePath)),
                    workspace.classesDir);
        }
    }

    @NotNull
    private static Map<String, String> describeClasses(@NotNull Workspace workspace)
            throws IOException {
        Map<String, String> classes = new TreeMap<>();
        try (Stream<Path> walk = Files.walk(workspace.classesDir)) {
            for (Path file : walk.filter(path -> path.toString().endsWith(".class")).toList()) {
                List<String> methods =
                        ClassFile.of().parse(Files.readAllBytes(file)).methods().stream()
                                .map(method -> method.methodName().stringValue())
                                .sorted()
                                .toList();
                classes.put(
                        workspace.classesDir.relativize(file).toString().replace('\\', '/'),
                        methods + " " + PristineStore.sha256(file));
            }
        }
        return classes;
    }

    private static void copyTree(@NotNull Path from, @NotNull Path to) {
        try (Stream<Path> walk = Files.walk(from)) {
            for (Path source : walk.toList()) {
                Path destination = to.resolve(from.relativize(source).toString());
                if (Files.isDirectory(source)) {
                    Files.createDirectories(destination);
                } else {
                    Files.copy(source, destination, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static void deleteTree(@NotNull Path root) throws IOException {
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path path : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(path);
            }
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

    /**
     * The plugin's realm as the test sees it: it registers the oracle's handler only, and reports the
     * first lookup of {@link KillPoint}, which the engine makes between two class writes.
     */
    private static final class PluginRealm extends ClassLoader {

        private static final String KILL_POINT =
                KillPoint.class.getName().replace('.', '/') + ".class";

        @NotNull private final URL serviceUrl;
        @Nullable private Runnable atKillPoint;

        PluginRealm(
                @NotNull ClassLoader parent,
                @NotNull URL serviceUrl,
                @Nullable Runnable atKillPoint) {
            super(parent);
            this.serviceUrl = serviceUrl;
            this.atKillPoint = atKillPoint;
        }

        @Override
        public URL getResource(String name) {
            Runnable action = atKillPoint;
            if (action != null && KILL_POINT.equals(name)) {
                atKillPoint = null;
                action.run();
            }
            return super.getResource(name);
        }

        @Override
        public Enumeration<URL> getResources(String name) throws IOException {
            if (("META-INF/services/" + Handler.class.getName()).equals(name)) {
                return Collections.enumeration(Collections.singletonList(serviceUrl));
            }
            return super.getResources(name);
        }
    }
}
