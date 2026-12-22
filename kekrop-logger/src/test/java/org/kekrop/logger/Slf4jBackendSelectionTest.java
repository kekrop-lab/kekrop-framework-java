package org.kekrop.logger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Backend selection when SLF4J is on the classpath, with and without a provider.
 * <p>
 * The module's own test classpath holds no logging library (LOGGER-TESTING-1), so each case builds the
 * classpath it needs in isolation: a class loader over the compiled {@link KekropLogger} and the
 * pinned SLF4J jars the build copied under {@code target/slf4j-classpaths} (no network, no floating
 * version). The platform class loader is the parent, so nothing of the test classpath leaks in.
 * <p>
 * Pins LOGGER-FACADE-2 (SLF4J counts only with a provider, one choice per facade) and LOGGER-FACADE-3
 * (the JUL fallback, a failed recognition moves on, a call never throws).
 */
class Slf4jBackendSelectionTest {

    private static final String API_ONLY_PROPERTY = "kekrop.test.slf4j.api-only";
    private static final String WITH_PROVIDER_PROPERTY = "kekrop.test.slf4j.with-provider";
    private static final String API_WITH_LOG4J2_PROPERTY = "kekrop.test.slf4j.api-with-log4j2";
    private static final String STUB_FACTORY_NAME = "org.slf4j.LoggerFactory";

    /** The facade is created for this class, so the JUL logger of the fallback carries its name. */
    private static final Class<?> LOGGED_CLASS = Runnable.class;

    /** Handler that records every {@link LogRecord} it publishes for later assertion. */
    private static final class CapturingHandler extends Handler {
        private final List<LogRecord> records = new ArrayList<>();

        @Override
        public void publish(LogRecord record) {
            records.add(record);
        }

        @Override
        public void flush() {
            // No buffering: nothing to flush.
        }

        @Override
        public void close() {
            // No resources to release.
        }
    }

    /**
     * A class loader holding the compiled facade plus the given jars, and optionally one generated class
     * that stands in for {@code org.slf4j.LoggerFactory}. It reaches the facade only by reflection, since
     * the facade it loads is a different class from the one this test is compiled against.
     */
    private static final class IsolatedFacade extends URLClassLoader {
        private final byte[] stubFactory;

        private IsolatedFacade(URL[] urls, byte[] stubFactory) {
            super(urls, ClassLoader.getPlatformClassLoader());
            this.stubFactory = stubFactory;
        }

        static IsolatedFacade overJarsIn(String directoryProperty) throws MalformedURLException {
            File directory = new File(System.getProperty(directoryProperty));
            File[] jars =
                    Objects.requireNonNull(
                            directory.listFiles((dir, name) -> name.endsWith(".jar")));
            List<URL> urls = new ArrayList<>();
            urls.add(compiledFacadeLocation());
            for (File jar : jars) {
                urls.add(jar.toURI().toURL());
            }
            return new IsolatedFacade(urls.toArray(new URL[0]), null);
        }

        static IsolatedFacade withStubFactory(byte[] stubFactory) {
            return new IsolatedFacade(new URL[] {compiledFacadeLocation()}, stubFactory);
        }

        private static URL compiledFacadeLocation() {
            return KekropLogger.class.getProtectionDomain().getCodeSource().getLocation();
        }

        @Override
        protected Class<?> findClass(String name) throws ClassNotFoundException {
            if (stubFactory != null && STUB_FACTORY_NAME.equals(name)) {
                return defineClass(name, stubFactory, 0, stubFactory.length);
            }
            return super.findClass(name);
        }

        Object newFacade() throws ReflectiveOperationException {
            Method getLogger =
                    loadClass(KekropLogger.class.getName()).getMethod("getLogger", Class.class);
            return getLogger.invoke(null, LOGGED_CLASS);
        }

        static void info(Object facade, String message) throws ReflectiveOperationException {
            facade.getClass().getMethod("info", String.class).invoke(facade, message);
        }

        static void error(Object facade, String message) throws ReflectiveOperationException {
            facade.getClass().getMethod("error", String.class).invoke(facade, message);
        }

        int stubGetLoggerCalls() throws ReflectiveOperationException {
            return loadClass(STUB_FACTORY_NAME).getField("calls").getInt(null);
        }
    }

    private Logger julLogger;
    private CapturingHandler capturingHandler;
    private Level originalLevel;
    private boolean originalUseParentHandlers;
    private PrintStream originalErr;

    @BeforeEach
    void attachCapturingHandler() {
        julLogger = Logger.getLogger(LOGGED_CLASS.getName());
        originalLevel = julLogger.getLevel();
        originalUseParentHandlers = julLogger.getUseParentHandlers();
        originalErr = System.err;

        capturingHandler = new CapturingHandler();
        capturingHandler.setLevel(Level.ALL);
        julLogger.setLevel(Level.ALL);
        julLogger.setUseParentHandlers(false);
        julLogger.addHandler(capturingHandler);
    }

    @AfterEach
    void restoreSharedState() {
        System.setErr(originalErr);
        julLogger.removeHandler(capturingHandler);
        julLogger.setLevel(originalLevel);
        julLogger.setUseParentHandlers(originalUseParentHandlers);
    }

    @Test
    @DisplayName("slf4j-api alone on the classpath: a framework line reaches java.util.logging")
    void slf4jApiAloneFallsBackToJul() throws Exception {
        // Given (slf4j-api and no provider: SLF4J hands out its no-operation logger)
        try (IsolatedFacade classpath = IsolatedFacade.overJarsIn(API_ONLY_PROPERTY)) {
            Object facade = classpath.newFacade();

            // When
            IsolatedFacade.info(facade, "line without a provider");

            // Then
            assertThat(capturingHandler.records)
                    .extracting(LogRecord::getMessage)
                    .containsExactly("line without a provider");
            assertThat(capturingHandler.records.getFirst().getLevel()).isEqualTo(Level.INFO);
        }
    }

    @Test
    @DisplayName(
            "slf4j-api with a provider: the line goes through SLF4J once and not through java.util.logging")
    void slf4jWithProviderLogsThroughSlf4jOnly() throws Exception {
        // Given (slf4j-simple writes to System.err; capture it for this test only)
        ByteArrayOutputStream providerOutput = new ByteArrayOutputStream();
        System.setErr(new PrintStream(providerOutput, true, StandardCharsets.UTF_8));
        try (IsolatedFacade classpath = IsolatedFacade.overJarsIn(WITH_PROVIDER_PROPERTY)) {
            Object facade = classpath.newFacade();

            // When
            IsolatedFacade.info(facade, "line with a provider");

            // Then
            String printed = providerOutput.toString(StandardCharsets.UTF_8);
            assertThat(printed.split("line with a provider", -1))
                    .as("occurrences in SLF4J output")
                    .hasSize(2);
            assertThat(capturingHandler.records).as("records on java.util.logging").isEmpty();
        }
    }

    @Test
    @DisplayName(
            "slf4j-api without a provider beside Log4j2: the line goes to Log4j2 once and not to"
                    + " java.util.logging")
    void slf4jWithoutProviderFallsThroughToLog4j2() throws Exception {
        // Given (Log4j2 without a configuration file prints errors to System.out; capture it for
        // this test only, before the facade starts Log4j2)
        PrintStream originalOut = System.out;
        ByteArrayOutputStream log4j2Output = new ByteArrayOutputStream();
        System.setOut(new PrintStream(log4j2Output, true, StandardCharsets.UTF_8));
        try (IsolatedFacade classpath = IsolatedFacade.overJarsIn(API_WITH_LOG4J2_PROPERTY)) {
            Object facade = classpath.newFacade();

            // When (error is the level Log4j2 prints without a configuration)
            IsolatedFacade.error(facade, "line beside Log4j2");

            // Then
            String printed = log4j2Output.toString(StandardCharsets.UTF_8);
            assertThat(printed.split("line beside Log4j2", -1))
                    .as("occurrences in Log4j2 output")
                    .hasSize(2);
            assertThat(capturingHandler.records).as("records on java.util.logging").isEmpty();
        } finally {
            System.setOut(originalOut);
        }
    }

    @Test
    @DisplayName(
            "a failure while recognising the no-operation logger moves on to java.util.logging")
    void failedRecognitionMovesOnToNextBackend() throws Exception {
        // Given (an SLF4J whose getLogger hands back no logger at all, so recognising it cannot
        // succeed)
        try (IsolatedFacade classpath =
                IsolatedFacade.withStubFactory(nullReturningLoggerFactory())) {
            Object facade = classpath.newFacade();

            // When
            IsolatedFacade.info(facade, "line after a failed recognition");

            // Then
            assertThat(capturingHandler.records)
                    .extracting(LogRecord::getMessage)
                    .containsExactly("line after a failed recognition");
        }
    }

    @Test
    @DisplayName("the backend is chosen once per facade: later calls do not consult SLF4J again")
    void backendIsChosenOncePerFacade() throws Exception {
        // Given
        try (IsolatedFacade classpath =
                IsolatedFacade.withStubFactory(nullReturningLoggerFactory())) {
            Object facade = classpath.newFacade();

            // When
            Stream.of("first", "second", "third")
                    .forEach(message -> infoUnchecked(facade, message));

            // Then
            assertThat(classpath.stubGetLoggerCalls()).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("a logging call never throws, also after a failed recognition")
    void loggingCallNeverThrowsAfterFailedRecognition() throws Exception {
        // Given
        try (IsolatedFacade classpath =
                IsolatedFacade.withStubFactory(nullReturningLoggerFactory())) {
            Object facade = classpath.newFacade();

            // When / Then
            assertThatCode(() -> IsolatedFacade.info(facade, "never thrown"))
                    .doesNotThrowAnyException();
        }
    }

    private static void infoUnchecked(Object facade, String message) {
        try {
            IsolatedFacade.info(facade, message);
        } catch (InvocationTargetException e) {
            throw new IllegalStateException(
                    "the facade let a failure out of a logging call", e.getCause());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Generates a stand-in for {@code org.slf4j.LoggerFactory}: a public static {@code int calls} that its
     * {@code getLogger(String)} increments on every call, and returns {@code null}.
     */
    private static byte[] nullReturningLoggerFactory() {
        ClassDesc self = ClassDesc.of(STUB_FACTORY_NAME);
        ClassFile classFile = ClassFile.of();
        byte[] bytes =
                classFile.build(
                        self,
                        builder ->
                                builder.withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_SUPER)
                                        .withField(
                                                "calls",
                                                ConstantDescs.CD_int,
                                                ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC)
                                        .withMethodBody(
                                                "getLogger",
                                                MethodTypeDesc.of(
                                                        ConstantDescs.CD_Object,
                                                        ConstantDescs.CD_String),
                                                ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                                                code ->
                                                        code.getstatic(
                                                                        self,
                                                                        "calls",
                                                                        ConstantDescs.CD_int)
                                                                .iconst_1()
                                                                .iadd()
                                                                .putstatic(
                                                                        self,
                                                                        "calls",
                                                                        ConstantDescs.CD_int)
                                                                .aconst_null()
                                                                .areturn()));
        assertThat(classFile.verify(bytes)).as("stand-in LoggerFactory verifies").isEmpty();
        return bytes;
    }
}
