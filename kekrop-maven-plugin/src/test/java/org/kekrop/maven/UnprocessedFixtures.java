package org.kekrop.maven;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;
import javax.tools.ToolProvider;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.artifact.DefaultArtifact;
import org.apache.maven.artifact.handler.DefaultArtifactHandler;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.logging.SystemStreamLog;
import org.apache.maven.project.MavenProject;
import org.jetbrains.annotations.NotNull;
import org.kekrop.api.KekropTrigger;

/**
 * Real compiled jars, output directories and a real {@link MavenProject} for driving the two generation
 * goals. The Mojo parameters are set through reflection, the way Maven injects them.
 */
final class UnprocessedFixtures {

    static final String MARKER_PATH = "META-INF/kekrop/processed.properties";

    static final String PREFIX = "Kekrop found annotated classes that were never processed";

    private final Path root;

    UnprocessedFixtures(@NotNull Path root) {
        this.root = root;
    }

    /** Compiles the sources (keyed by fully qualified name) into a fresh directory. */
    @NotNull
    Path compile(
            @NotNull String name, @NotNull Map<String, String> sources, @NotNull Path... classpath)
            throws IOException {
        Path sourceDir = root.resolve(name + "-src");
        Path classes = Files.createDirectories(root.resolve(name + "-classes"));
        List<String> entries = new ArrayList<>();
        entries.add(locationOf(KekropTrigger.class).toString());
        for (Path entry : classpath) {
            entries.add(entry.toString());
        }
        List<String> arguments =
                new ArrayList<>(
                        List.of(
                                "-d",
                                classes.toString(),
                                "-classpath",
                                String.join(File.pathSeparator, entries)));
        for (Map.Entry<String, String> source : sources.entrySet()) {
            Path file = sourceDir.resolve(source.getKey().replace('.', '/') + ".java");
            Files.createDirectories(file.getParent());
            Files.writeString(file, source.getValue(), StandardCharsets.UTF_8);
            arguments.add(file.toString());
        }

        int result =
                ToolProvider.getSystemJavaCompiler()
                        .run(null, null, null, arguments.toArray(String[]::new));

        assertThat(result).as("fixture '%s' compiles", name).isZero();
        return classes;
    }

    /** Packs every file under the directory into a jar named after it. */
    @NotNull
    Path jar(@NotNull Path directory) throws IOException {
        Path jar = root.resolve(directory.getFileName() + ".jar");
        try (OutputStream out = Files.newOutputStream(jar);
                JarOutputStream jarOut = new JarOutputStream(out)) {
            for (Map.Entry<String, byte[]> file : snapshot(directory).entrySet()) {
                jarOut.putNextEntry(new JarEntry(file.getKey()));
                jarOut.write(file.getValue());
                jarOut.closeEntry();
            }
        }
        return jar;
    }

    /** Every regular file under the directory: relative path to bytes. */
    @NotNull
    static Map<String, byte[]> snapshot(@NotNull Path directory) throws IOException {
        Map<String, byte[]> files = new TreeMap<>();
        try (Stream<Path> walk = Files.walk(directory)) {
            for (Path file : walk.filter(Files::isRegularFile).toList()) {
                files.put(
                        directory.relativize(file).toString().replace('\\', '/'),
                        Files.readAllBytes(file));
            }
        }
        return files;
    }

    @NotNull
    static Path locationOf(@NotNull Class<?> type) {
        try {
            return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI());
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    @NotNull
    static Artifact artifact(
            @NotNull String artifactId, @NotNull Path file, @NotNull String scope) {
        DefaultArtifactHandler handler = new DefaultArtifactHandler("jar");
        handler.setAddedToClasspath(true);
        Artifact artifact =
                new DefaultArtifact("fx.group", artifactId, "1.2.3", scope, "jar", null, handler);
        artifact.setFile(file.toFile());
        return artifact;
    }

    /** The module under build, with {@code target/classes} and {@code target/test-classes}. */
    @NotNull
    Module module(@NotNull Artifact... dependencies) {
        Path build = root.resolve("app").resolve("target");
        MavenProject project = new MavenProject();
        project.getBuild().setDirectory(build.toString());
        project.getBuild().setOutputDirectory(build.resolve("classes").toString());
        project.getBuild().setTestOutputDirectory(build.resolve("test-classes").toString());
        Set<Artifact> artifacts = new LinkedHashSet<>(List.of(dependencies));
        project.setArtifacts(artifacts);
        return new Module(project, build);
    }

    record Module(@NotNull MavenProject project, @NotNull Path build) {

        @NotNull
        Path classes() {
            return build.resolve("classes");
        }

        @NotNull
        Path testClasses() {
            return build.resolve("test-classes");
        }

        /** Runs {@code generate} and returns everything it logged. */
        @NotNull
        List<String> generate() throws MojoExecutionException {
            KekropMojo mojo = new KekropMojo();
            set(mojo, "outputDirectory", classes().toFile());
            set(mojo, "project", project);
            set(mojo, "buildDirectory", build.toFile());
            RecordingLog log = new RecordingLog();
            mojo.setLog(log);
            mojo.execute();
            return log.lines;
        }

        void generateTest(boolean skip) throws MojoExecutionException {
            KekropGenerateTestMojo mojo = new KekropGenerateTestMojo();
            set(mojo, "testOutputDirectory", testClasses().toFile());
            set(mojo, "project", project);
            set(mojo, "buildDirectory", build.toFile());
            set(mojo, "skip", skip);
            mojo.execute();
        }

        private static void set(
                @NotNull AbstractMojo mojo, @NotNull String name, @NotNull Object value) {
            try {
                Field field = mojo.getClass().getDeclaredField(name);
                field.setAccessible(true);
                field.set(mojo, value);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    private static final class RecordingLog extends SystemStreamLog {

        private final List<String> lines = new ArrayList<>();

        @Override
        public void info(CharSequence content) {
            lines.add(content.toString());
        }

        @Override
        public void warn(CharSequence content) {
            lines.add(content.toString());
        }

        @Override
        public void error(CharSequence content) {
            lines.add(content.toString());
        }
    }
}
