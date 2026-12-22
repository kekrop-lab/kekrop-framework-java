package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.engine.unmodelled.Members;
import org.kekrop.engine.unmodelled.MethodTrigger;

/**
 * The black-box oracle for the build failure on a trigger annotation placed on a member the model does not
 * represent (a concrete method or constructor of an interface, an enum or an annotation type).
 * <p>
 * Every scenario runs with <b>no handler loaded</b>, which also pins that the check does not depend on a
 * handler owning the annotation (ENGINE-UNMODELLED-2). Fixtures are real compiled classes.
 */
@DisplayName("KekropEngine.run fails on a trigger annotation on an unmodelled member")
class UnmodelledMemberTest {

    private static final String HANDLER_SERVICE = "META-INF/services/" + Handler.class.getName();

    // Pins ENGINE-UNMODELLED-1.
    // Pins ENGINE-UNMODELLED-2.
    @Test
    @DisplayName(
            "a trigger on a static interface method fails the run naming class, member and annotation")
    void triggerOnStaticInterfaceMethodFails(@TempDir Path classesDir, @TempDir Path serviceDir)
            throws Exception {
        assertRejected(classesDir, serviceDir, Members.StaticTrigger.class, "job");
    }

    // Pins ENGINE-UNMODELLED-1.
    @Test
    @DisplayName("a trigger on a default interface method fails the run")
    void triggerOnDefaultInterfaceMethodFails(@TempDir Path classesDir, @TempDir Path serviceDir)
            throws Exception {
        assertRejected(classesDir, serviceDir, Members.DefaultTrigger.class, "job");
    }

    // Pins ENGINE-UNMODELLED-1.
    @Test
    @DisplayName("a trigger on an enum method fails the run")
    void triggerOnEnumMethodFails(@TempDir Path classesDir, @TempDir Path serviceDir)
            throws Exception {
        assertRejected(classesDir, serviceDir, Members.EnumMethodTrigger.class, "job");
    }

    // Pins ENGINE-UNMODELLED-1.
    @Test
    @DisplayName("a trigger on an enum constructor fails the run")
    void triggerOnEnumConstructorFails(@TempDir Path classesDir, @TempDir Path serviceDir)
            throws Exception {
        assertRejected(classesDir, serviceDir, Members.EnumConstructorTrigger.class, "<init>");
    }

    // Pins ENGINE-UNMODELLED-3.
    @Test
    @DisplayName("a non-trigger annotation on such a member does not fail the run")
    void nonTriggerAnnotationIsIgnored(@TempDir Path classesDir, @TempDir Path serviceDir)
            throws Exception {
        stage(classesDir, Members.NonTrigger.class);

        assertThatCode(() -> run(classesDir, noHandlers(serviceDir))).doesNotThrowAnyException();
    }

    // Pins ENGINE-UNMODELLED-3.
    @Test
    @DisplayName(
            "a trigger annotation type absent from the classpath on such a member does not fail the run")
    void absentTriggerTypeIsIgnored(@TempDir Path classesDir, @TempDir Path serviceDir)
            throws Exception {
        stage(classesDir, Members.StaticTrigger.class);
        String hidden = MethodTrigger.class.getName().replace('.', '/') + ".class";
        ClassLoader loader = new HidingResourceClassLoader(noHandlers(serviceDir), hidden);

        assertThatCode(() -> run(classesDir, loader)).doesNotThrowAnyException();
    }

    // Pins ENGINE-UNMODELLED-4.
    @Test
    @DisplayName(
            "an abstract interface method, a plain-class member and a record member are not covered")
    void modelledMembersAreUntouched(@TempDir Path classesDir, @TempDir Path serviceDir)
            throws Exception {
        stage(classesDir, Members.AbstractTrigger.class);
        stage(classesDir, Members.PlainTrigger.class);
        stage(classesDir, Members.RecordTrigger.class);

        assertThatCode(() -> run(classesDir, noHandlers(serviceDir))).doesNotThrowAnyException();
    }

    // Pins ENGINE-UNMODELLED-1.
    @Test
    @DisplayName("the run stops with an EngineException that says such members are unsupported")
    void messageSaysUnsupported(@TempDir Path classesDir, @TempDir Path serviceDir)
            throws Exception {
        stage(classesDir, Members.StaticTrigger.class);

        assertThatThrownBy(() -> run(classesDir, noHandlers(serviceDir)))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining("unsupported");
    }

    private void assertRejected(
            @NotNull Path classesDir,
            @NotNull Path serviceDir,
            @NotNull Class<?> declaring,
            @NotNull String member)
            throws IOException {
        stage(classesDir, declaring);
        ClassLoader loader = noHandlers(serviceDir);

        assertThatThrownBy(() -> run(classesDir, loader))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(declaring.getSimpleName() + ".class")
                .hasMessageContaining("'" + member + "'")
                .hasMessageContaining("@" + MethodTrigger.class.getName())
                .hasMessageContaining("unsupported");
    }

    private static void run(@NotNull Path classesDir, @NotNull ClassLoader loader) {
        new KekropEngine(new SilentLog()).run(new EngineInput(classesDir, loader));
    }

    private void stage(@NotNull Path classesDir, @NotNull Class<?> type) throws IOException {
        String resource = type.getName().replace('.', '/') + ".class";
        Path target = classesDir.resolve(resource);
        Files.createDirectories(target.getParent());
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).as("compiled .class for " + type.getName()).isNotNull();
            Files.copy(in, target);
        }
    }

    /** A loader exposing an empty handler registration, so no handler is loaded; classes still resolve normally. */
    @NotNull
    private ClassLoader noHandlers(@NotNull Path serviceDir) throws IOException {
        Path serviceFile = serviceDir.resolve("handler-registration");
        Files.write(serviceFile, List.of());
        return new IsolatingServiceClassLoader(
                getClass().getClassLoader(), serviceFile.toUri().toURL());
    }

    private static final class SilentLog implements EngineLog {
        @Override
        public void info(@NotNull String message) {}

        @Override
        public void warn(@NotNull String message) {}
    }

    private static final class IsolatingServiceClassLoader extends ClassLoader {
        @NotNull private final URL serviceUrl;

        IsolatingServiceClassLoader(@NotNull ClassLoader parent, @NotNull URL serviceUrl) {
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

    /** Hides one resource, modelling an annotation type absent from the run's classpath. */
    private static final class HidingResourceClassLoader extends ClassLoader {
        @NotNull private final String hiddenResource;

        HidingResourceClassLoader(@NotNull ClassLoader parent, @NotNull String hiddenResource) {
            super(parent);
            this.hiddenResource = hiddenResource;
        }

        @Override
        public InputStream getResourceAsStream(String name) {
            return hiddenResource.equals(name) ? null : super.getResourceAsStream(name);
        }
    }
}
