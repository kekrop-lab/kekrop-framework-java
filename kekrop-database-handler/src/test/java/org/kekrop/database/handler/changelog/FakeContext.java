package org.kekrop.database.handler.changelog;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.engine.ClasspathResource;
import org.kekrop.engine.Context;
import org.kekrop.engine.EngineException;
import org.kekrop.engine.EngineLog;
import org.kekrop.engine.MethodTrigger;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.KekropClassBuilder;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;

/**
 * A minimal, in-memory {@link Context} test double for the unit suite
 * ({@code SchemaChangeLogGeneratorTest}): {@link #readResource}/{@link #listResourceNames} are backed by
 * a plain {@code path -> bytes} map the test populates directly (no real filesystem, no
 * {@code process-resources} step), and {@link #createClass} tracks every qualified name it was asked to
 * create — enough for {@link SchemaChangeLogGenerator#generateAll} to run end-to-end, including its
 * codegen path, without a real {@link org.kekrop.engine.KekropEngine} run. Every other {@link Context}
 * method is unreachable from that entry point and throws {@link UnsupportedOperationException} if ever
 * called — a defensive "this test double covers less than the real thing" signal, never a silent no-op.
 */
final class FakeContext implements Context {

    @NotNull private final Map<String, byte[]> resources = new LinkedHashMap<>();

    @NotNull
    private final Map<String, List<ClasspathResource>> classpathResources = new LinkedHashMap<>();

    @NotNull private final Set<String> createdClassNames = new LinkedHashSet<>();
    @NotNull private final Map<String, byte[]> registeredResources = new LinkedHashMap<>();
    @NotNull private final Map<String, byte[]> registeredBuildArtifacts = new LinkedHashMap<>();
    @NotNull private final List<String> infoMessages = new ArrayList<>();
    @NotNull private final List<String> warnMessages = new ArrayList<>();

    /**
     * Registers one resource's content, exactly as if a Maven {@code process-resources} step had already
     * copied it into {@code classesDir}.
     *
     * @param path the resource's path, relative to the (simulated) compiled-output folder
     * @param yaml the resource's own text content, encoded UTF-8
     */
    void putResource(@NotNull String path, @NotNull String yaml) {
        resources.put(path, yaml.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * @return every qualified name {@link #createClass} was asked to create, in call order
     */
    @NotNull
    Set<String> createdClassNames() {
        return createdClassNames;
    }

    /**
     * @return every resource {@link #registerResource} was asked to register, keyed by its raw
     *         caller-supplied path, in registration order
     */
    @NotNull
    Map<String, byte[]> registeredResources() {
        return registeredResources;
    }

    @Override
    public void registerResource(@NotNull String path, byte @NotNull [] content) {
        if (registeredResources.containsKey(path)) {
            throw new EngineException(
                    "FakeContext: a resource was already registered this run at " + path);
        }
        registeredResources.put(path, content);
    }

    /**
     * @return every build-time-only artifact {@link #registerBuildArtifact} was asked to register, keyed
     *         by its raw caller-supplied relative path, in registration order
     */
    @NotNull
    Map<String, byte[]> registeredBuildArtifacts() {
        return registeredBuildArtifacts;
    }

    @Override
    public void registerBuildArtifact(@NotNull String relativePath, byte @NotNull [] content) {
        // Mirrors the real ClassWorld's own "no collision guard beyond overwrite-own-output"
        // contract
        // (Context#registerBuildArtifact's own javadoc) — a plain put, last write wins, never a
        // collision.
        registeredBuildArtifacts.put(relativePath, content);
    }

    @Override
    public byte @Nullable [] readResource(@NotNull String path) {
        return resources.get(path);
    }

    /**
     * Registers one resource as if a dependency classpath entry named {@code origin} held it.
     *
     * @param path    the resource's class-loader name
     * @param origin  the simulated classpath entry
     * @param content the resource's own text content, encoded UTF-8
     */
    void putClasspathResource(
            @NotNull String path, @NotNull String origin, @NotNull String content) {
        classpathResources
                .computeIfAbsent(path, ignored -> new ArrayList<>())
                .add(new ClasspathResource(origin, content.getBytes(StandardCharsets.UTF_8)));
    }

    @NotNull
    @Override
    public List<ClasspathResource> readClasspathResources(@NotNull String path) {
        return classpathResources.getOrDefault(path, List.of());
    }

    @NotNull
    @Override
    public List<String> listResourceNames(@NotNull String directoryPath) {
        String prefix = directoryPath.endsWith("/") ? directoryPath : directoryPath + "/";
        TreeSet<String> names = new TreeSet<>();
        for (String path : resources.keySet()) {
            if (!path.startsWith(prefix)) {
                continue;
            }
            String rest = path.substring(prefix.length());
            int slash = rest.indexOf('/');
            names.add(slash < 0 ? rest : rest.substring(0, slash));
        }
        return new ArrayList<>(names);
    }

    @NotNull
    @Override
    public KekropPlainClassBuilder createClass(@NotNull String qName) {
        if (!createdClassNames.add(qName)) {
            throw new EngineException(
                    "FakeContext: a class named " + qName + " was already created this run");
        }
        return new KekropPlainClassBuilder(qName);
    }

    @NotNull
    @Override
    public KekropClass<?> currentClass() {
        throw new UnsupportedOperationException(
                "not needed for the change-log generator unit suite");
    }

    @NotNull
    @Override
    public KekropClassBuilder<?, ?, ?> editClass() {
        throw new UnsupportedOperationException(
                "not needed for the change-log generator unit suite");
    }

    @NotNull
    @Override
    public KekropClass<?> neighbor(@NotNull String qName) {
        throw new UnsupportedOperationException(
                "not needed for the change-log generator unit suite");
    }

    @NotNull
    @Override
    public KekropClassBuilder<?, ?, ?> editNeighbor(@NotNull String qName) {
        throw new UnsupportedOperationException(
                "not needed for the change-log generator unit suite");
    }

    @NotNull
    @Override
    public List<MethodTrigger> triggeringMethods() {
        return List.of();
    }

    @Override
    public void relocateBodyToHelper(
            @NotNull KekropPlainMethod method, @NotNull String helperName) {
        throw new UnsupportedOperationException(
                "not needed for the change-log generator unit suite");
    }

    /**
     * Every message {@link EngineLog#info} was called with this run, in call order — own
     * vacuous-check oracle asserts on this directly, rather than intercepting a real console/{@code
     * System.Logger} sink.
     */
    @NotNull
    List<String> infoMessages() {
        return infoMessages;
    }

    /** {@link #infoMessages}'s {@code warn} counterpart — unused by/today, kept symmetric. */
    @NotNull
    List<String> warnMessages() {
        return warnMessages;
    }

    @NotNull
    @Override
    public EngineLog log() {
        return new EngineLog() {
            @Override
            public void info(@NotNull String message) {
                infoMessages.add(message);
            }

            @Override
            public void warn(@NotNull String message) {
                warnMessages.add(message);
            }
        };
    }
}
