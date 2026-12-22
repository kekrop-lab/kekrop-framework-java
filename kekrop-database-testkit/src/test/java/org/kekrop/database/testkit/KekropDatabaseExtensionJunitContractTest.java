package org.kekrop.database.testkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ParameterContext;
import org.junit.jupiter.api.extension.ParameterResolutionException;
import org.kekrop.database.core.KekropDatabase;

/**
 * The fixture's JUnit-facing contract at the points where no database exists yet, driven through the
 * public extension callbacks with hand-written {@link Proxy} stand-ins for the two JUnit context types.
 *
 * <p>The stand-ins are strict: only the calls the extension is allowed to make are answered, so an
 * unexpected call into JUnit fails the test instead of passing silently. The live half of the same
 * contract (a database really resolved into a test, {@code @BeforeEach} and {@code @AfterEach}
 * parameter) is {@code KekropDatabaseExtensionIT} in {@code kekrop-database-it}.
 */
class KekropDatabaseExtensionJunitContractTest {

    private static final @NotNull String URL_VAR = "MYAPP_IT_JDBC_URL";

    // Pins DATABASE-TESTKIT-FIXTURE-3
    @Test
    @DisplayName("exactly a parameter of type KekropDatabase is supported, any other type is not")
    void onlyAKekropDatabaseParameterIsSupported() throws NoSuchMethodException {
        KekropDatabaseExtension extension = extension();

        assertThat(
                        extension.supportsParameter(
                                parameter("database"), new RecordingContext().context()))
                .isTrue();
        assertThat(extension.supportsParameter(parameter("text"), new RecordingContext().context()))
                .isFalse();
        assertThat(
                        extension.supportsParameter(
                                parameter("connection"), new RecordingContext().context()))
                .isFalse();
    }

    // Pins DATABASE-TESTKIT-FIXTURE-4
    @Test
    @DisplayName(
            "a KekropDatabase parameter where no database is open fails naming both unsupported points")
    void aParameterWhereNoDatabaseIsOpenNamesBothUnsupportedPoints() throws NoSuchMethodException {
        KekropDatabaseExtension extension = extension();
        RecordingContext context = new RecordingContext();

        assertThatThrownBy(
                        () -> extension.resolveParameter(parameter("database"), context.context()))
                .isInstanceOf(ParameterResolutionException.class)
                .hasMessage(
                        "KekropDatabaseExtension has not opened a database at this point: a "
                                + "KekropDatabase parameter is resolvable only on a @Test/@BeforeEach/@AfterEach "
                                + "parameter - not on a test-class constructor and not on @BeforeAll, because the "
                                + "database is opened per test, after the test instance has been constructed.");
    }

    // Pins DATABASE-TESTKIT-FIXTURE-5
    @Test
    @DisplayName(
            "beforeEach without a beforeAll fails with the instruction to declare the field static")
    void beforeEachWithoutBeforeAllInstructsToDeclareTheFieldStatic() {
        KekropDatabaseExtension extension = extension();

        assertThatThrownBy(() -> extension.beforeEach(new RecordingContext().context()))
                .isInstanceOf(KekropTestkitException.class)
                .hasMessageStartingWith(
                        "KekropDatabaseExtension has no database: its beforeAll callback never ran. "
                                + "Declare the field as 'static'");
    }

    // Pins DATABASE-TESTKIT-FIXTURE-5
    @Test
    @DisplayName(
            "settings() before any acquisition throws the same exception with the same message")
    void settingsBeforeAcquisitionThrowsTheSameMessage() {
        KekropDatabaseExtension extension = extension();
        RecordingContext context = new RecordingContext();

        KekropTestkitException fromBeforeEach = catchBeforeEach(extension, context);

        assertThatThrownBy(extension::settings)
                .isInstanceOf(KekropTestkitException.class)
                .hasMessage(fromBeforeEach.getMessage());
    }

    // Pins DATABASE-TESTKIT-FIXTURE-13
    @Test
    @DisplayName(
            "database(context) where no database is open throws KekropTestkitException naming the cause")
    void databaseWhereNoneIsOpenNamesTheCause() {
        KekropDatabaseExtension extension = extension();
        RecordingContext context = new RecordingContext();

        // The store holds nothing in a class-level context, before beforeEach, and after afterEach
        // removed the entry: each is the same empty cell, so one empty context stands for all
        // three.
        assertThatThrownBy(() -> openAndClose(extension, context))
                .isInstanceOf(KekropTestkitException.class)
                .hasMessageContaining("has opened no database for this context")
                .hasMessageContaining("only between beforeEach and afterEach")
                .hasMessageContaining("class-level context")
                .hasMessageContaining("after afterEach has closed it");
    }

    // Pins DATABASE-TESTKIT-FIXTURE-13
    @Test
    @DisplayName("database(context) reads the store of its own instance, not another instance's")
    void databaseReadsItsOwnInstancesStore() {
        KekropDatabaseExtension first = extension();
        KekropDatabaseExtension second = extension();
        RecordingContext context = new RecordingContext();

        assertThatThrownBy(() -> openAndClose(first, context))
                .isInstanceOf(KekropTestkitException.class);
        assertThatThrownBy(() -> openAndClose(second, context))
                .isInstanceOf(KekropTestkitException.class);

        assertThat(context.requestedNamespaces).hasSize(2);
        assertThat(context.requestedNamespaces.get(0))
                .isNotEqualTo(context.requestedNamespaces.get(1));
    }

    // Pins DATABASE-TESTKIT-FIXTURE-8
    @Test
    @DisplayName(
            "each instance keeps its own store namespace, keyed on the instance and not on the class alone")
    void eachInstanceKeepsItsOwnStoreNamespace() {
        KekropDatabaseExtension first = extension();
        KekropDatabaseExtension second = extension();
        RecordingContext context = new RecordingContext();

        first.afterEach(context.context());
        second.afterEach(context.context());
        first.afterEach(context.context());

        assertThat(context.requestedNamespaces).hasSize(3);
        ExtensionContext.Namespace firstNamespace = context.requestedNamespaces.get(0);
        assertThat(context.requestedNamespaces.get(2))
                .as("the same instance always reads the same namespace")
                .isEqualTo(firstNamespace);
        assertThat(context.requestedNamespaces.get(1))
                .as("two instances never share a store cell")
                .isNotEqualTo(firstNamespace);
        assertThat(firstNamespace)
                .as("the namespace is not the class alone")
                .isNotEqualTo(ExtensionContext.Namespace.create(KekropDatabaseExtension.class));
    }

    // Pins DATABASE-TESTKIT-FIXTURE-8
    @Test
    @DisplayName(
            "resolveParameter reads the store of the instance that wrote it, not another instance's")
    void resolveParameterReadsItsOwnInstancesStore() throws NoSuchMethodException {
        KekropDatabaseExtension first = extension();
        KekropDatabaseExtension second = extension();
        RecordingContext context = new RecordingContext();

        assertThatThrownBy(() -> first.resolveParameter(parameter("database"), context.context()))
                .isInstanceOf(ParameterResolutionException.class);
        assertThatThrownBy(() -> second.resolveParameter(parameter("database"), context.context()))
                .isInstanceOf(ParameterResolutionException.class);

        assertThat(context.requestedNamespaces).hasSize(2);
        assertThat(context.requestedNamespaces.get(0))
                .isNotEqualTo(context.requestedNamespaces.get(1));
    }

    private static @NotNull KekropTestkitException catchBeforeEach(
            @NotNull KekropDatabaseExtension extension, @NotNull RecordingContext context) {
        try {
            extension.beforeEach(context.context());
        } catch (KekropTestkitException expected) {
            return expected;
        }
        throw new AssertionError("beforeEach must refuse to run before beforeAll");
    }

    // database(...) returns an AutoCloseable; the callers expect it to throw, but if it ever
    // returned
    // a database the handle must not leak, so it is closed in every case.
    private static void openAndClose(
            @NotNull KekropDatabaseExtension extension, @NotNull RecordingContext context) {
        try (KekropDatabase database = extension.database(context.context())) {
            assertThat(database).isNotNull();
        }
    }

    private static @NotNull KekropDatabaseExtension extension() {
        return KekropDatabaseExtension.builder()
                .jdbcUrlVariable(URL_VAR)
                .environment(Map.<String, String>of()::get)
                .build();
    }

    /** Sample signatures whose parameters stand in for what JUnit would hand the extension. */
    @SuppressWarnings("unused") // read reflectively by parameter(...)
    private void sample(KekropDatabase database, String text, java.sql.Connection connection) {
        throw new UnsupportedOperationException("a signature carrier, never invoked");
    }

    private static @NotNull ParameterContext parameter(@NotNull String name)
            throws NoSuchMethodException {
        Method sample = null;
        for (Method candidate :
                KekropDatabaseExtensionJunitContractTest.class.getDeclaredMethods()) {
            if (candidate.getName().equals("sample")) {
                sample = candidate;
            }
        }
        if (sample == null) {
            throw new NoSuchMethodException("sample");
        }
        Parameter chosen =
                switch (name) {
                    case "database" -> sample.getParameters()[0];
                    case "text" -> sample.getParameters()[1];
                    default -> sample.getParameters()[2];
                };
        return (ParameterContext)
                Proxy.newProxyInstance(
                        KekropDatabaseExtensionJunitContractTest.class.getClassLoader(),
                        new Class<?>[] {ParameterContext.class},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "getParameter" -> chosen;
                                    case "toString" -> "ParameterContext[" + name + "]";
                                    case "hashCode" -> System.identityHashCode(proxy);
                                    case "equals" -> proxy == args[0];
                                    default ->
                                            throw new UnsupportedOperationException(
                                                    "the extension must not call ParameterContext."
                                                            + method.getName()
                                                            + "()");
                                });
    }

    /**
     * A strict {@link ExtensionContext} stand-in that answers only {@code getStore(Namespace)}, with an
     * empty per-namespace store, and records which namespaces were asked for.
     */
    private static final class RecordingContext {

        private final @NotNull List<ExtensionContext.Namespace> requestedNamespaces =
                new ArrayList<>();
        private final @NotNull Map<ExtensionContext.Namespace, Map<Object, Object>> stores =
                new HashMap<>();

        private @NotNull ExtensionContext context() {
            return (ExtensionContext)
                    Proxy.newProxyInstance(
                            KekropDatabaseExtensionJunitContractTest.class.getClassLoader(),
                            new Class<?>[] {ExtensionContext.class},
                            (proxy, method, args) ->
                                    switch (method.getName()) {
                                        case "getStore" ->
                                                store((ExtensionContext.Namespace) args[0]);
                                        case "toString" -> "RecordingContext";
                                        case "hashCode" -> System.identityHashCode(proxy);
                                        case "equals" -> proxy == args[0];
                                        default ->
                                                throw new UnsupportedOperationException(
                                                        "the extension must not call ExtensionContext."
                                                                + method.getName()
                                                                + "()");
                                    });
        }

        private @NotNull ExtensionContext.Store store(
                @NotNull ExtensionContext.Namespace namespace) {
            requestedNamespaces.add(namespace);
            Map<Object, Object> content = stores.computeIfAbsent(namespace, key -> new HashMap<>());
            return (ExtensionContext.Store)
                    Proxy.newProxyInstance(
                            KekropDatabaseExtensionJunitContractTest.class.getClassLoader(),
                            new Class<?>[] {ExtensionContext.Store.class},
                            (proxy, method, args) ->
                                    switch (method.getName()) {
                                        case "get" -> content.get(args[0]);
                                        case "remove" -> content.remove(args[0]);
                                        case "put" -> content.put(args[0], args[1]);
                                        case "toString" -> "RecordingStore";
                                        case "hashCode" -> System.identityHashCode(proxy);
                                        case "equals" -> proxy == args[0];
                                        default ->
                                                throw new UnsupportedOperationException(
                                                        "the extension must not call ExtensionContext.Store."
                                                                + method.getName()
                                                                + "()");
                                    });
        }
    }
}
