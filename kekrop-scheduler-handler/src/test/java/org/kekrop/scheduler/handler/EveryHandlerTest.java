package org.kekrop.scheduler.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.engine.EngineException;
import org.kekrop.engine.EngineInput;
import org.kekrop.engine.Handler;
import org.kekrop.engine.HandlerLoader;
import org.kekrop.engine.KekropEngine;
import org.kekrop.scheduler.Every;
import org.kekrop.scheduler.JobBuilderAccess;
import org.kekrop.scheduler.JobBuilderAccess.Job;
import org.kekrop.scheduler.KekropJobBuilder;
import org.kekrop.scheduler.KekropJobRegistrar;
import org.kekrop.scheduler.handler.fixture.AccessLevels;
import org.kekrop.scheduler.handler.fixture.Holder;
import org.kekrop.scheduler.handler.fixture.NoEvery;
import org.kekrop.scheduler.handler.fixture.Rejected;
import org.kekrop.scheduler.handler.fixture.Schedules;
import org.kekrop.scheduler.handler.fixture.Shapes;
import org.kekrop.scheduler.handler.fixture.TwoJobs;

/**
 * The oracle for {@link EveryHandler}: the real {@code KekropEngine} is run over REAL javac-compiled fixture
 * classes staged into a scratch classes directory, with the handler discovered through {@code ServiceLoader}
 * as the plugin does (SCHEDULER-HANDLER-TESTING-1). Nothing is mocked; every generated class is verified with
 * {@code BytecodeAssertions} BEFORE it is loaded, then loaded and invoked against a real builder.
 */
class EveryHandlerTest {

    private static final String REGISTRAR = "$KekropJobRegistrar";

    // Pins SCHEDULER-HANDLER-DISCOVERY-1
    @Test
    @DisplayName("ServiceLoader finds exactly one handler owning @Every, and its after() is empty")
    void handlerOwnsEveryAndDeclaresNoOrdering() {
        List<Handler> owners =
                HandlerLoader.load(getClass().getClassLoader()).stream()
                        .filter(handler -> handler.handles().equals(Every.class))
                        .toList();

        assertThat(owners)
                .singleElement()
                .isInstanceOfSatisfying(
                        EveryHandler.class, handler -> assertThat(handler.after()).isEmpty());
    }

    // Pins SCHEDULER-HANDLER-DISCOVERY-2
    @Test
    @DisplayName(
            "the handler is listed in the META-INF/services/org.kekrop.engine.Handler entry of the module")
    void handlerIsListedInTheServicesEntry() throws IOException {
        try (InputStream in =
                EveryHandler.class.getResourceAsStream(
                        "/META-INF/services/" + Handler.class.getName())) {
            assertThat(in).isNotNull();
            assertThat(
                            new String(in.readAllBytes(), StandardCharsets.UTF_8)
                                    .lines()
                                    .map(String::strip)
                                    .toList())
                    .contains(EveryHandler.class.getName());
        }
    }

    // Pins SCHEDULER-HANDLER-VALIDATION-1, SCHEDULER-HANDLER-VALIDATION-2
    @Test
    @DisplayName("an instance method fails the build, naming the class, the method and the rule")
    void notStaticMethodFailsTheBuild(@TempDir Path classesDir) throws IOException {
        assertRejected(classesDir, Rejected.NotStatic.class, "must be static");
    }

    // Pins SCHEDULER-HANDLER-VALIDATION-1, SCHEDULER-HANDLER-VALIDATION-3
    @Test
    @DisplayName(
            "a method returning a primitive fails the build, naming the class, the method and the rule")
    void intReturnFailsTheBuild(@TempDir Path classesDir) throws IOException {
        assertRejected(classesDir, Rejected.ReturnsInt.class, "must return void");
    }

    // Pins SCHEDULER-HANDLER-VALIDATION-1, SCHEDULER-HANDLER-VALIDATION-3
    @Test
    @DisplayName(
            "a method returning a reference fails the build, naming the class, the method and the rule")
    void referenceReturnFailsTheBuild(@TempDir Path classesDir) throws IOException {
        assertRejected(classesDir, Rejected.ReturnsObject.class, "must return void");
    }

    // Pins SCHEDULER-HANDLER-VALIDATION-1, SCHEDULER-HANDLER-VALIDATION-4
    @Test
    @DisplayName(
            "a method taking a parameter fails the build, naming the class, the method and the rule")
    void parameterFailsTheBuild(@TempDir Path classesDir) throws IOException {
        assertRejected(classesDir, Rejected.HasParameter.class, "must take no parameters");
    }

    // Pins SCHEDULER-HANDLER-VALIDATION-1, SCHEDULER-HANDLER-VALIDATION-5
    @Test
    @DisplayName("a private method fails the build, naming the class, the method and the rule")
    void privateMethodFailsTheBuild(@TempDir Path classesDir) throws IOException {
        assertRejected(classesDir, Rejected.PrivateJob.class, "must not be private");
    }

    // Pins SCHEDULER-HANDLER-VALIDATION-1, SCHEDULER-HANDLER-VALIDATION-6
    @Test
    @DisplayName(
            "a bare @Every, days, hours and minutes all 0 fails the build, naming the class, the method and the rule")
    void emptyPeriodFailsTheBuild(@TempDir Path classesDir) throws IOException {
        assertRejected(classesDir, Rejected.EmptyPeriod.class, "must be greater than 0");
    }

    // Pins SCHEDULER-HANDLER-VALIDATION-1, SCHEDULER-HANDLER-VALIDATION-7
    @Test
    @DisplayName(
            "negative days next to a positive period fails the build, naming the class, the method and the rule")
    void negativeDaysFailTheBuild(@TempDir Path classesDir) throws IOException {
        assertRejected(classesDir, Rejected.NegativeDays.class, "must not be negative");
    }

    // Pins SCHEDULER-HANDLER-VALIDATION-1, SCHEDULER-HANDLER-VALIDATION-7
    @Test
    @DisplayName(
            "negative minutes next to a positive period fails the build, naming the class, the method and the rule")
    void negativeMinutesFailTheBuild(@TempDir Path classesDir) throws IOException {
        assertRejected(classesDir, Rejected.NegativeMinutes.class, "must not be negative");
    }

    // Pins SCHEDULER-HANDLER-VALIDATION-1, SCHEDULER-HANDLER-VALIDATION-8
    @Test
    @DisplayName(
            "atHour with days 0 even when hours and minutes are positive fails the build, naming the class, the method and the rule")
    void atHourWithoutDaysFailsTheBuild(@TempDir Path classesDir) throws IOException {
        assertRejected(
                classesDir,
                Rejected.AtHourWithoutDays.class,
                "atHour is allowed only with days greater than 0");
    }

    // Pins SCHEDULER-HANDLER-VALIDATION-1, SCHEDULER-HANDLER-VALIDATION-9
    @Test
    @DisplayName("atHour 24 fails the build, naming the class, the method and the rule")
    void atHourAboveRangeFailsTheBuild(@TempDir Path classesDir) throws IOException {
        assertRejected(classesDir, Rejected.AtHourTooHigh.class, "atHour must be between 0 and 23");
    }

    // Pins SCHEDULER-HANDLER-VALIDATION-1, SCHEDULER-HANDLER-VALIDATION-9
    @Test
    @DisplayName(
            "atHour -2 (only -1 means unset) fails the build, naming the class, the method and the rule")
    void atHourBelowRangeFailsTheBuild(@TempDir Path classesDir) throws IOException {
        assertRejected(classesDir, Rejected.AtHourTooLow.class, "atHour must be between 0 and 23");
    }

    // Pins SCHEDULER-HANDLER-VALIDATION-1, SCHEDULER-HANDLER-VALIDATION-10
    @Test
    @DisplayName(
            "atMinute without atHour fails the build, naming the class, the method and the rule")
    void atMinuteWithoutAtHourFailsTheBuild(@TempDir Path classesDir) throws IOException {
        assertRejected(
                classesDir,
                Rejected.AtMinuteWithoutAtHour.class,
                "atMinute is allowed only together with atHour");
    }

    // Pins SCHEDULER-HANDLER-VALIDATION-1, SCHEDULER-HANDLER-VALIDATION-11
    @Test
    @DisplayName("atMinute 60 fails the build, naming the class, the method and the rule")
    void atMinuteAboveRangeFailsTheBuild(@TempDir Path classesDir) throws IOException {
        assertRejected(
                classesDir, Rejected.AtMinuteTooHigh.class, "atMinute must be between 0 and 59");
    }

    // Pins SCHEDULER-HANDLER-VALIDATION-1, SCHEDULER-HANDLER-VALIDATION-11
    @Test
    @DisplayName(
            "atMinute -2 (only -1 means unset) fails the build, naming the class, the method and the rule")
    void atMinuteBelowRangeFailsTheBuild(@TempDir Path classesDir) throws IOException {
        assertRejected(
                classesDir, Rejected.AtMinuteTooLow.class, "atMinute must be between 0 and 59");
    }

    // Pins SCHEDULER-HANDLER-VALIDATION-1
    @Test
    @DisplayName(
            "with several violations in one class the first method in declaration order is reported and nothing is generated")
    void firstViolationIsReportedAndNothingIsGenerated(@TempDir Path classesDir)
            throws IOException {
        stage(classesDir, Rejected.Several.class.getName());

        assertThatThrownBy(() -> run(classesDir))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining("'" + Rejected.Several.class.getName() + "'")
                .hasMessageContaining("method 'first'")
                .hasMessageContaining("must be static")
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain("method 'second'"));
        assertThat(generatedFiles(classesDir)).isEmpty();
    }

    // Pins SCHEDULER-HANDLER-VALIDATION-12, SCHEDULER-HANDLER-REGISTRAR-3
    @Test
    @DisplayName(
            "every allowed schedule combination builds and reaches the builder with its member values as written")
    void everyAllowedScheduleIsAccepted(@TempDir Path classesDir) throws Exception {
        stage(classesDir, Schedules.class.getName());

        run(classesDir);

        for (Path classFile : generatedFiles(classesDir)) {
            assertJvmValid(classesDir, classFile);
        }
        String id = Schedules.class.getName() + "#";
        try (URLClassLoader loader = isolated(classesDir)) {
            List<Job> jobs = registerAll(loader, Schedules.class.getName() + REGISTRAR);
            assertThat(jobs)
                    .extracting(
                            Job::id,
                            Job::days,
                            Job::hours,
                            Job::minutes,
                            Job::atHour,
                            Job::atMinute)
                    .containsExactly(
                            org.assertj.core.groups.Tuple.tuple(id + "onlyDays", 3, 0, 0, -1, -1),
                            org.assertj.core.groups.Tuple.tuple(id + "onlyHours", 0, 4, 0, -1, -1),
                            org.assertj.core.groups.Tuple.tuple(
                                    id + "onlyMinutes", 0, 0, 15, -1, -1),
                            org.assertj.core.groups.Tuple.tuple(id + "mixed", 1, 2, 3, -1, -1),
                            org.assertj.core.groups.Tuple.tuple(id + "midnight", 1, 0, 0, 0, -1),
                            org.assertj.core.groups.Tuple.tuple(
                                    id + "lastMinuteOfTheDay", 2, 0, 0, 23, 59),
                            org.assertj.core.groups.Tuple.tuple(
                                    id + "explicitMinuteZero", 1, 0, 0, 6, 0),
                            org.assertj.core.groups.Tuple.tuple(
                                    id + "daysWithHoursAndAnchor", 1, 5, 0, 8, -1));
        }
    }

    // Pins SCHEDULER-HANDLER-REGISTRAR-1, SCHEDULER-HANDLER-REGISTRAR-3,
    // SCHEDULER-HANDLER-REGISTRAR-4,
    // SCHEDULER-HANDLER-REGISTRAR-5, SCHEDULER-HANDLER-TESTING-1, SCHEDULER-ANNOTATION-5
    @Test
    @DisplayName(
            "two jobs give one registrar with two descriptors; its Runnables call the annotated methods")
    void twoJobsGiveOneRegistrarWithTwoDescriptors(@TempDir Path classesDir) throws Exception {
        stage(classesDir, TwoJobs.class.getName());

        run(classesDir);

        // ClassFile.verify first, for every generated class, before anything is loaded.
        List<Path> generated = generatedFiles(classesDir);
        assertThat(generated).isNotEmpty();
        for (Path classFile : generated) {
            assertJvmValid(classesDir, classFile);
        }
        try (URLClassLoader loader = isolated(classesDir)) {
            // Exactly one generated class is a job registrar, however many jobs the class declares.
            List<Class<?>> registrars = new ArrayList<>();
            for (Path classFile : generated) {
                Class<?> generatedClass = loader.loadClass(binaryName(classesDir, classFile));
                if (KekropJobRegistrar.class.isAssignableFrom(generatedClass)) {
                    registrars.add(generatedClass);
                }
            }
            // The generated files are exactly the registrar and one Job<N> per method, N from 0 in
            // declaration order; only the registrar is public, each job class is package-private
            // and a Runnable.
            String registrarName = TwoJobs.class.getName() + REGISTRAR;
            assertThat(generated.stream().map(file -> binaryName(classesDir, file)).toList())
                    .containsExactlyInAnyOrder(
                            registrarName, registrarName + "$Job0", registrarName + "$Job1");
            for (String jobName : List.of(registrarName + "$Job0", registrarName + "$Job1")) {
                Class<?> job = loader.loadClass(jobName);
                assertThat(Modifier.isPublic(job.getModifiers()))
                        .as(jobName + " is package-private")
                        .isFalse();
                assertThat(job.getInterfaces()).containsExactly(Runnable.class);
            }
            assertThat(registrars)
                    .singleElement()
                    .satisfies(registrar -> {
                        assertThat(registrar.getName()).isEqualTo(registrarName);
                        // Directly, never through a superclass or an intermediate interface: the
                        // plugin's scan reads
                        // a class's own declared interfaces only.
                        assertThat(registrar.getInterfaces())
                                .containsExactly(KekropJobRegistrar.class);
                        assertThat(registrar.getSuperclass()).isEqualTo(Object.class);
                        assertThat(Modifier.isPublic(registrar.getModifiers())).isTrue();
                        assertThat(Modifier.isAbstract(registrar.getModifiers())).isFalse();
                    });

            List<Job> jobs = registerAll(loader, TwoJobs.class.getName() + REGISTRAR);
            String prefix = TwoJobs.class.getName() + "#";
            assertThat(jobs)
                    .extracting(
                            Job::id,
                            Job::days,
                            Job::hours,
                            Job::minutes,
                            Job::atHour,
                            Job::atMinute)
                    .containsExactly(
                            org.assertj.core.groups.Tuple.tuple(prefix + "daily", 1, 0, 0, 3, 30),
                            org.assertj.core.groups.Tuple.tuple(
                                    prefix + "hourly", 0, 2, 0, -1, -1));

            List<String> calls = calls(loader, TwoJobs.class.getName());
            jobs.get(0).run().run();
            assertThat(calls).containsExactly("daily");
            jobs.get(1).run().run();
            assertThat(calls).containsExactly("daily", "hourly");
        }
    }

    // Pins SCHEDULER-HANDLER-VALIDATION-5
    @Test
    @DisplayName(
            "public, protected and package-private static methods are all accepted and callable")
    void nonPrivateAccessLevelsAreAccepted(@TempDir Path classesDir) throws Exception {
        stage(classesDir, AccessLevels.class.getName());

        run(classesDir);

        for (Path classFile : generatedFiles(classesDir)) {
            assertJvmValid(classesDir, classFile);
        }
        try (URLClassLoader loader = isolated(classesDir)) {
            List<Job> jobs = registerAll(loader, AccessLevels.class.getName() + REGISTRAR);
            assertThat(jobs)
                    .extracting(Job::id)
                    .containsExactly(
                            AccessLevels.class.getName() + "#publicJob",
                            AccessLevels.class.getName() + "#protectedJob",
                            AccessLevels.class.getName() + "#packagePrivateJob");
            jobs.forEach(job -> job.run().run());
            assertThat(calls(loader, AccessLevels.class.getName()))
                    .containsExactly("public", "protected", "package-private");
        }
    }

    // Pins SCHEDULER-HANDLER-REGISTRAR-2
    @Test
    @DisplayName("a nested declaring class gets a registrar named from its binary name, '$' kept")
    void nestedClassRegistrarKeepsTheDollarSeparator(@TempDir Path classesDir) throws Exception {
        stage(classesDir, Holder.Nested.class.getName());

        run(classesDir);

        assertThat(
                        classesDir.resolve(
                                "org/kekrop/scheduler/handler/fixture/Holder$Nested$KekropJobRegistrar.class"))
                .exists();
        for (Path classFile : generatedFiles(classesDir)) {
            assertJvmValid(classesDir, classFile);
        }
        try (URLClassLoader loader = isolated(classesDir)) {
            List<Job> jobs = registerAll(loader, Holder.Nested.class.getName() + REGISTRAR);
            assertThat(jobs)
                    .singleElement()
                    .satisfies(job -> {
                        assertThat(job.id()).isEqualTo(Holder.Nested.class.getName() + "#tick");
                        job.run().run();
                    });
        }
    }

    // Pins SCHEDULER-HANDLER-REGISTRAR-2
    @Test
    @DisplayName("a class already holding the registrar's name fails the build")
    void registrarNameClashFailsTheBuild(@TempDir Path classesDir) throws IOException {
        stage(classesDir, TwoJobs.class.getName());
        byte[] squatter =
                ClassFile.of()
                        .build(
                                ClassDesc.of(TwoJobs.class.getName() + REGISTRAR),
                                builder ->
                                        builder.withVersion(ClassFile.JAVA_21_VERSION, 0)
                                                .withFlags(ClassFile.ACC_PUBLIC));
        write(classesDir, TwoJobs.class.getName() + REGISTRAR, squatter);

        assertThatThrownBy(() -> run(classesDir))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(TwoJobs.class.getName() + REGISTRAR);
    }

    // Pins SCHEDULER-HANDLER-REGISTRAR-6
    @Test
    @DisplayName("a class without @Every gets nothing generated and is not edited")
    void classWithoutEveryGetsNothing(@TempDir Path classesDir) throws IOException {
        stage(classesDir, NoEvery.class.getName());
        byte[] before = Files.readAllBytes(classFile(classesDir, NoEvery.class.getName()));

        run(classesDir);

        assertThat(generatedFiles(classesDir)).isEmpty();
        try (Stream<Path> all = Files.walk(classesDir)) {
            assertThat(all.filter(Files::isRegularFile).count()).isEqualTo(1);
        }
        assertThat(Files.readAllBytes(classFile(classesDir, NoEvery.class.getName())))
                .isEqualTo(before);
    }

    // Pins SCHEDULER-HANDLER-REGISTRAR-1, SCHEDULER-HANDLER-REGISTRAR-5
    @Test
    @DisplayName("a static @Every method in a record gets a working registrar")
    void recordMethodIsSupported(@TempDir Path classesDir) throws Exception {
        stage(classesDir, Shapes.InRecord.class.getName());

        run(classesDir);

        for (Path classFile : generatedFiles(classesDir)) {
            assertJvmValid(classesDir, classFile);
        }
        try (URLClassLoader loader = isolated(classesDir)) {
            List<Job> jobs = registerAll(loader, Shapes.InRecord.class.getName() + REGISTRAR);
            assertThat(jobs)
                    .singleElement()
                    .satisfies(job -> {
                        assertThat(job.id()).isEqualTo(Shapes.InRecord.class.getName() + "#job");
                        job.run().run();
                    });
        }
    }

    // The model reader skips the concrete (default or static) members of an interface and an enum,
    // so no
    // handler ever sees an @Every there; the engine therefore fails the run instead of dropping it
    // silently
    // (SCHEDULER-HANDLER-VALIDATION-13, ENGINE-UNMODELLED-1). The check lives in the engine, so
    // this runs the
    // real engine over the real handler.
    @Test
    @DisplayName(
            "a static @Every method in an interface fails the build: the engine reports the unsupported member")
    void staticEveryInInterfaceFailsTheBuild(@TempDir Path classesDir) throws Exception {
        assertUnsupportedMember(classesDir, Shapes.InInterface.class);
    }

    @Test
    @DisplayName(
            "a static @Every method in an enum fails the build: the engine reports the unsupported member")
    void staticEveryInEnumFailsTheBuild(@TempDir Path classesDir) throws Exception {
        assertUnsupportedMember(classesDir, Shapes.InEnum.class);
    }

    // === helpers
    // ==========================================================================================

    /** Runs the engine over {@code declaring} and expects the unsupported-member failure naming class, member, annotation. */
    private void assertUnsupportedMember(@NotNull Path classesDir, @NotNull Class<?> declaring)
            throws IOException {
        stage(classesDir, declaring.getName());

        assertThatThrownBy(() -> run(classesDir))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(declaring.getSimpleName() + ".class")
                .hasMessageContaining("'job'")
                .hasMessageContaining("@" + Every.class.getName())
                .hasMessageContaining("unsupported");
        assertThat(generatedFiles(classesDir))
                .as("nothing is generated for a failed run")
                .isEmpty();
    }

    /** Runs the engine over {@code declaring} and expects the build error naming it, the method and the rule. */
    private void assertRejected(
            @NotNull Path classesDir, @NotNull Class<?> declaring, @NotNull String ruleText)
            throws IOException {
        stage(classesDir, declaring.getName());

        assertThatThrownBy(() -> run(classesDir))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining("'" + declaring.getName() + "'")
                .hasMessageContaining("method 'job'")
                .hasMessageContaining(ruleText);
        assertThat(generatedFiles(classesDir))
                .as("no registrar is generated for an invalid class")
                .isEmpty();
    }

    /** Runs the production engine over {@code classesDir}, discovering handlers from the test class path. */
    private void run(@NotNull Path classesDir) {
        new KekropEngine().run(new EngineInput(classesDir, getClass().getClassLoader()));
    }

    /** Copies each named type's compiled {@code .class} (the exact bytes javac produced) into {@code classesDir}. */
    private void stage(@NotNull Path classesDir, @NotNull String... binaryNames)
            throws IOException {
        for (String binaryName : binaryNames) {
            String resource = binaryName.replace('.', '/') + ".class";
            try (InputStream in = getClass().getClassLoader().getResourceAsStream(resource)) {
                assertThat(in).as("compiled fixture " + resource).isNotNull();
                Path target = classesDir.resolve(resource);
                Files.createDirectories(target.getParent());
                Files.copy(in, target);
            }
        }
    }

    private static void write(
            @NotNull Path classesDir, @NotNull String binaryName, byte @NotNull [] bytes)
            throws IOException {
        Path target = classFile(classesDir, binaryName);
        Files.createDirectories(target.getParent());
        Files.write(target, bytes);
    }

    @NotNull
    private static Path classFile(@NotNull Path classesDir, @NotNull String binaryName) {
        return classesDir.resolve(binaryName.replace('.', '/') + ".class");
    }

    /** Every {@code .class} the run generated: those whose name holds the registrar marker. */
    @NotNull
    private static List<Path> generatedFiles(@NotNull Path classesDir) throws IOException {
        try (Stream<Path> all = Files.walk(classesDir)) {
            return all.filter(path -> path.getFileName().toString().contains(REGISTRAR))
                    .sorted()
                    .toList();
        }
    }

    @NotNull
    private static String binaryName(@NotNull Path classesDir, @NotNull Path classFile) {
        String relative = classesDir.relativize(classFile).toString().replace('\\', '/');
        return relative.substring(0, relative.length() - ".class".length()).replace('/', '.');
    }

    /**
     * A loader that prefers the scratch output and falls back to the test class path for everything else.
     * Child-first for what was staged, so a declaring class and its generated registrar share ONE runtime
     * package, as they do in a real application: a package-private method depends on that.
     */
    @NotNull
    private URLClassLoader isolated(@NotNull Path classesDir) throws IOException {
        return new URLClassLoader(
                new URL[] {classesDir.toUri().toURL()}, getClass().getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve)
                    throws ClassNotFoundException {
                synchronized (getClassLoadingLock(name)) {
                    Class<?> loaded = findLoadedClass(name);
                    if (loaded == null) {
                        try {
                            loaded = findClass(name);
                        } catch (ClassNotFoundException notStaged) {
                            return super.loadClass(name, resolve);
                        }
                    }
                    if (resolve) {
                        resolveClass(loaded);
                    }
                    return loaded;
                }
            }
        };
    }

    /** Instantiates the named registrar and lets it register on a real builder. */
    @NotNull
    private static List<Job> registerAll(@NotNull ClassLoader loader, @NotNull String registrarName)
            throws ReflectiveOperationException {
        KekropJobRegistrar registrar =
                (KekropJobRegistrar) loader.loadClass(registrarName).getConstructor().newInstance();
        KekropJobBuilder builder = JobBuilderAccess.newBuilder();
        registrar.register(builder);
        return JobBuilderAccess.jobs(builder);
    }

    /** The live {@code CALLS} list of the fixture class as loaded by {@code loader}. */
    @SuppressWarnings("unchecked")
    @NotNull
    private static List<String> calls(@NotNull ClassLoader loader, @NotNull String fixtureName)
            throws ReflectiveOperationException {
        return (List<String>) loader.loadClass(fixtureName).getField("CALLS").get(null);
    }

    /**
     * Runs {@code BytecodeAssertions} over one generated class. The verifier resolves the types the
     * class mentions (the registrar names its job classes), so it gets a throwaway loader over the scratch
     * output; the class under check is itself only read, never loaded, and the loader the test later runs
     * the class in stays untouched.
     */
    private void assertJvmValid(@NotNull Path classesDir, @NotNull Path classFile)
            throws IOException {
        try (URLClassLoader resolver = isolated(classesDir)) {
            BytecodeAssertions.assertValid(Files.readAllBytes(classFile), resolver);
        }
    }
}
