package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.BytecodeMapper;
import org.kekrop.engine.member.MethodMarkedTarget;
import org.kekrop.engine.member.TriggerReadingHandler;
import org.kekrop.engine.member.TypeMarkedTarget;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;

/**
 * The execution oracle for the member-trigger SPI on {@link Context}: {@code triggeringMethods()}
 * (returning the new public {@link org.kekrop.engine.MethodTrigger} pairs) exposed to a handler in
 * {@link KekropEngine#run(EngineInput)}.
 * <p>
 * The engine <b>selects</b> a handler for an annotation on a method. The trigger SPI hands that already-selected
 * handler its member target: <b>which</b> declared method carried the running handler's annotation, paired with
 * the matched annotation instance so its parameters are readable. This is what body-wrapping needs to
 * locate and wrap the right method. {@link TriggerReadingHandler} reads
 * {@code ctx.triggeringMethods()} and the public {@code MethodTrigger} type, so this test exercises the
 * member-level SPI end to end.
 * <p>
 * Both scenarios run the same {@link TriggerReadingHandler} (owns {@code @MethodMarked}; echoes what it read
 * from the trigger SPI into generated methods), supplied through an isolated {@code ServiceLoader}
 * registration (the {@link IsolatingServiceClassLoader} idiom shared with {@code KekropEngineMemberDispatchTest}
 * / {@code KekropEngineChainTest}), so the real test-classpath registrations never leak in:
 * <ul>
 *   <li><b>Member-level (the SPI under test).</b> {@link MethodMarkedTarget} carries {@code @MethodMarked} on a
 *       method with {@code magic = }{@value MethodMarkedTarget#MAGIC} (and a second, un-annotated method). The
 *       handler must see <b>exactly one</b> trigger — the annotated method — and read its {@code magic}
 *       parameter, echoing both into {@code triggerCount() == 1} and {@code seen_existing() == 42}.</li>
 *   <li><b>Class-level control.</b> {@link TypeMarkedTarget} carries {@code @MethodMarked} at class level only;
 *       {@code triggeringMethods()} must be <b>empty</b>, echoed as {@code triggerCount() == 0} and no
 *       {@code seen_*} method at all.</li>
 * </ul>
 */
@DisplayName("Context.triggeringMethods() hands the handler its triggering member + annotation")
class KekropEngineTriggeringMethodsTest {

    private static final String HANDLER_SERVICE = "META-INF/services/" + Handler.class.getName();

    // --- Member-level: the handler is handed exactly the annotated method and its annotation param
    // ----

    // Pins ENGINE-DISPATCH-5.
    // Pins FRAMEWORK-MATCHING-6
    @Test
    @DisplayName(
            "member trigger: triggeringMethods() yields exactly the annotated method with its magic param")
    void memberTriggerExposesTheAnnotatedMethodAndItsAnnotationParameter(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        // Arrange: a class carrying @MethodMarked(magic=42) on ONE method (plus a second
        // un-annotated method),
        // with only the trigger-reading handler loaded.
        Path targetFile = copyCompiledClassInto(classesDir, MethodMarkedTarget.class);
        ClassLoader handlers = isolatedHandlers(serviceDir, TriggerReadingHandler.class.getName());

        // Act.
        new KekropEngine().run(new EngineInput(classesDir, handlers));

        // Assert (structure): the handler echoed EXACTLY the annotated method — a count echo and a
        // single
        // per-trigger echo named after "existing", and NOT after the un-annotated "untouched".
        List<String> names = declaredMethodNames(targetFile);
        String seenExisting = TriggerReadingHandler.SEEN_PREFIX + "existing";
        String seenUntouched = TriggerReadingHandler.SEEN_PREFIX + "untouched";
        assertThat(names).contains(TriggerReadingHandler.COUNT_METHOD, seenExisting);
        assertThat(names).doesNotContain(seenUntouched);

        // Assert (execution oracle): reload + reflect. Exactly one trigger, and its echoed magic
        // parameter.
        Object instance =
                freshlyLoad(classesDir, MethodMarkedTarget.class.getName())
                        .getDeclaredConstructor()
                        .newInstance();
        Method count = instance.getClass().getDeclaredMethod(TriggerReadingHandler.COUNT_METHOD);
        assertThat(count.invoke(instance)).isEqualTo(1);
        Method seen = instance.getClass().getDeclaredMethod(seenExisting);
        assertThat(seen.invoke(instance)).isEqualTo(MethodMarkedTarget.MAGIC);
    }

    // --- Class-level control: no member triggers, so triggeringMethods() is empty
    // --------------------

    // Pins ENGINE-DISPATCH-5.
    @Test
    @DisplayName(
            "class-level trigger: triggeringMethods() is empty (no member echo, count is zero)")
    void classLevelTriggerYieldsNoMemberTriggers(@TempDir Path classesDir, @TempDir Path serviceDir)
            throws Exception {
        // Arrange: a class carrying @MethodMarked at CLASS level only, with only the
        // trigger-reading handler.
        Path targetFile = copyCompiledClassInto(classesDir, TypeMarkedTarget.class);
        ClassLoader handlers = isolatedHandlers(serviceDir, TriggerReadingHandler.class.getName());

        // Act.
        new KekropEngine().run(new EngineInput(classesDir, handlers));

        // Assert (structure): the count echo is present, but there is NO per-trigger echo at all.
        List<String> names = declaredMethodNames(targetFile);
        assertThat(names).contains(TriggerReadingHandler.COUNT_METHOD);
        assertThat(names).noneMatch(name -> name.startsWith(TriggerReadingHandler.SEEN_PREFIX));

        // Assert (execution oracle): reload + reflect. The trigger list was empty, so the count is
        // zero.
        Object instance =
                freshlyLoad(classesDir, TypeMarkedTarget.class.getName())
                        .getDeclaredConstructor()
                        .newInstance();
        Method count = instance.getClass().getDeclaredMethod(TriggerReadingHandler.COUNT_METHOD);
        assertThat(count.invoke(instance)).isEqualTo(0);
    }

    // --- Fixture helpers (mirrors KekropEngineMemberDispatchTest)
    // -------------------------------------

    /**
     * Builds a class loader that exposes <b>exactly</b> the given handler FQNs to {@code ServiceLoader}
     * and nothing else, writing a one-provider-per-line service file into {@code serviceDir}.
     */
    @NotNull
    private ClassLoader isolatedHandlers(@NotNull Path serviceDir, @NotNull String... handlerFqns)
            throws IOException {
        Path serviceFile = serviceDir.resolve("handler-registration");
        Files.write(serviceFile, List.of(handlerFqns));
        return new IsolatingServiceClassLoader(
                getClass().getClassLoader(), HANDLER_SERVICE, serviceFile.toUri().toURL());
    }

    /**
     * Reads {@code classFile} back through {@code kekrop-bytecode} and returns its declared-method names in
     * declaration order.
     */
    @NotNull
    private static List<String> declaredMethodNames(@NotNull Path classFile) throws IOException {
        KekropPlainClass regenerated =
                (KekropPlainClass) new BytecodeMapper().read(Files.readAllBytes(classFile));
        List<String> names = new ArrayList<>();
        for (KekropPlainMethod method : regenerated.getDeclaredMethods()) {
            names.add(method.getName());
        }
        return names;
    }

    /**
     * Copies the already-compiled {@code .class} of {@code type} from the test classpath into
     * {@code classesDir}, preserving its package path, and returns the written file.
     */
    @NotNull
    private Path copyCompiledClassInto(@NotNull Path classesDir, @NotNull Class<?> type)
            throws IOException {
        String resource = type.getName().replace('.', '/') + ".class";
        Path target = classesDir.resolve(resource);
        Files.createDirectories(target.getParent());
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).as("compiled .class for " + type.getName()).isNotNull();
            Files.copy(in, target);
        }
        return target;
    }

    /**
     * Loads {@code binaryName} from {@code classesDir} through a fresh loader whose parent is the platform
     * loader, so the (possibly modified) class is taken from disk rather than delegated to the original
     * copy on the test classpath.
     */
    @NotNull
    private Class<?> freshlyLoad(@NotNull Path classesDir, @NotNull String binaryName)
            throws Exception {
        URL[] urls = {classesDir.toUri().toURL()};
        try (URLClassLoader loader =
                new URLClassLoader(urls, ClassLoader.getPlatformClassLoader())) {
            return Class.forName(binaryName, true, loader);
        }
    }

    /**
     * A class loader that serves a single caller-supplied URL for one service-registration resource and
     * otherwise delegates. Class loading itself delegates to the parent (standard delegation), so the
     * listed handler classes resolve against the real test classpath and share the engine's
     * {@link Handler} type; only the {@code META-INF/services} lookup is overridden, isolating this
     * test's handler set from the registrations on the shared test classpath.
     */
    private static final class IsolatingServiceClassLoader extends ClassLoader {
        @NotNull private final String serviceResourceName;
        @NotNull private final URL serviceUrl;

        IsolatingServiceClassLoader(
                @NotNull ClassLoader parent,
                @NotNull String serviceResourceName,
                @NotNull URL serviceUrl) {
            super(parent);
            this.serviceResourceName = serviceResourceName;
            this.serviceUrl = serviceUrl;
        }

        @Override
        public Enumeration<URL> getResources(String name) throws IOException {
            if (serviceResourceName.equals(name)) {
                return Collections.enumeration(Collections.singletonList(serviceUrl));
            }
            return super.getResources(name);
        }
    }
}
