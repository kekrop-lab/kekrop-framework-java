package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.engine.e4.EditedAlpha;
import org.kekrop.engine.gap3a.IntProducer;
import org.kekrop.engine.gap3b.BoundedSupertypeAnonDesugarHandler;
import org.kekrop.engine.gap3b.NumberSink;

/**
 * An anonymous body naming a bounded type variable of the enclosing class or method, called through the supertype
 * it implements: the framework generates no bridge (BYTECODE-BRIDGES-12), so the satellite's members erase the
 * variable to {@code java.lang.Object}.
 */
class KekropEngineBoundedSupertypeDesugarTest {

    @TempDir static Path classesDir;
    @TempDir static Path serviceDir;

    private static URLClassLoader loader;

    @BeforeAll
    static void generate() throws Exception {
        copy(EditedAlpha.class);
        copy(IntProducer.class);
        copy(NumberSink.class);
        Path service = serviceDir.resolve("handler-registration");
        Files.write(service, List.of(BoundedSupertypeAnonDesugarHandler.class.getName()));
        ClassLoader handlers =
                new IsolatingServiceClassLoader(
                        KekropEngineBoundedSupertypeDesugarTest.class.getClassLoader(),
                        "META-INF/services/" + Handler.class.getName(),
                        service.toUri().toURL());

        new KekropEngine().run(new EngineInput(classesDir, handlers));

        loader =
                new URLClassLoader(
                        new URL[] {classesDir.toUri().toURL()},
                        ClassLoader.getPlatformClassLoader());
    }

    @AfterAll
    static void close() throws IOException {
        loader.close();
    }

    // Pins ENGINE-DESUGAR-5, BYTECODE-BRIDGES-12.
    @Test
    @DisplayName("a Supplier<E> of a bounded E is called through the interface")
    void supplierOfBoundedVariableIsCalledThroughTheInterface() throws Exception {
        for (String outer :
                List.of(
                        BoundedSupertypeAnonDesugarHandler.SUPPLIER_CLASS,
                        BoundedSupertypeAnonDesugarHandler.SUPPLIER_METHOD)) {
            Object produced = make(outer, Number.class, 5);

            assertThat(((Supplier<?>) produced).get()).as(outer).isEqualTo(5);
            assertThat(produced.getClass().getGenericInterfaces()).containsExactly(Supplier.class);
            assertThat(produced.getClass().getMethod("get").getReturnType())
                    .isEqualTo(Object.class);
        }
    }

    // Pins ENGINE-DESUGAR-5.
    @Test
    @DisplayName("a Supplier<E> of an unbounded E, or one that captures nothing, is called too")
    void otherSuppliersAreCalledThroughTheInterface() throws Exception {
        assertThat(
                        supplied(
                                BoundedSupertypeAnonDesugarHandler.FREE_SUPPLIER_CLASS,
                                Object.class,
                                "a"))
                .isEqualTo("a");
        assertThat(
                        supplied(
                                BoundedSupertypeAnonDesugarHandler.FREE_SUPPLIER_METHOD,
                                Object.class,
                                "b"))
                .isEqualTo("b");
        assertThat(
                        supplied(
                                BoundedSupertypeAnonDesugarHandler.NULL_SUPPLIER_CLASS,
                                Number.class,
                                1))
                .isNull();
        assertThat(
                        supplied(
                                BoundedSupertypeAnonDesugarHandler.NULL_SUPPLIER_METHOD,
                                Number.class,
                                2))
                .isNull();
    }

    private static Object supplied(
            @NotNull String outer, @NotNull Class<?> erasure, @NotNull Object value)
            throws Exception {
        return ((Supplier<?>) make(outer, erasure, value)).get();
    }

    // Pins ENGINE-DESUGAR-5, BYTECODE-BRIDGES-12.
    @Test
    @DisplayName("a Comparator<T> of a self-bounded T is called through the interface")
    @SuppressWarnings("unchecked")
    void comparatorOfSelfBoundedVariableIsCalledThroughTheInterface() throws Exception {
        for (String outer :
                List.of(
                        BoundedSupertypeAnonDesugarHandler.COMPARATOR_CLASS,
                        BoundedSupertypeAnonDesugarHandler.COMPARATOR_METHOD)) {
            Object produced = make(outer, Comparable.class, "v");

            assertThat(((Comparator<Object>) produced).compare("a", "b")).as(outer).isEqualTo(7);
            assertThat(produced.getClass().getGenericInterfaces())
                    .containsExactly(Comparator.class);
        }
    }

    // Pins ENGINE-DESUGAR-5.
    @Test
    @DisplayName(
            "a captured E passed on to a method that wants a Number fails verification, as before")
    void capturedVariablePassedAsNumberIsRejectedByTheVerifier() {
        for (String outer :
                List.of(
                        BoundedSupertypeAnonDesugarHandler.PASSING_CLASS,
                        BoundedSupertypeAnonDesugarHandler.PASSING_METHOD)) {
            assertThatThrownBy(() -> ((IntProducer) make(outer, Number.class, 5)).produce())
                    .as(outer)
                    .rootCause()
                    .isInstanceOf(VerifyError.class);
        }
    }

    @NotNull
    private static Object make(
            @NotNull String outer, @NotNull Class<?> erasure, @NotNull Object value)
            throws Exception {
        return Class.forName(outer, true, loader)
                .getDeclaredMethod("make", erasure)
                .invoke(null, value);
    }

    private static void copy(@NotNull Class<?> type) throws IOException {
        String resource = type.getName().replace('.', '/') + ".class";
        Path target = classesDir.resolve(resource);
        Files.createDirectories(target.getParent());
        try (InputStream in = type.getClassLoader().getResourceAsStream(resource)) {
            Files.copy(Objects.requireNonNull(in), target);
        }
    }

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
