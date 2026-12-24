package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.GenericDeclaration;
import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.assertj.core.api.SoftAssertions;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.engine.e4.EditedAlpha;
import org.kekrop.engine.gap3a.IntProducer;
import org.kekrop.engine.gap3b.GenericSource;
import org.kekrop.engine.gap3b.GenericSupertypeAnonDesugarHandler;
import org.kekrop.engine.gap3b.GenericSupertypeAnonDesugarHandler.Argument;
import org.kekrop.engine.gap3b.GenericSupertypeAnonDesugarHandler.Bare;
import org.kekrop.engine.gap3b.GenericSupertypeAnonDesugarHandler.Declaration;
import org.kekrop.engine.gap3b.GenericSupertypeAnonDesugarHandler.Supertype;
import org.kekrop.engine.gap3b.OuterVariableAnonDesugarHandler;
import org.kekrop.engine.gap3b.PlainSource;

/**
 * The type arguments of the supertype of a desugared anonymous class (ENGINE-DESUGAR-5), read back through
 * reflection in the form the source would have. A type variable is rendered as {@code name@declaration}, so the
 * expectation also says where reflection resolves it.
 */
class KekropEngineGenericSupertypeDesugarTest {

    private static final String HOST = "org.kekrop.engine.fixture.nest.GenericDesugarHost";

    @TempDir static Path classesDir;
    @TempDir static Path serviceDir;
    @TempDir static Path nestedClassesDir;
    @TempDir static Path nestedServiceDir;

    private static URLClassLoader loader;
    private static URLClassLoader nestedLoader;

    @BeforeAll
    static void generate() throws Exception {
        loader =
                run(
                        classesDir,
                        serviceDir,
                        GenericSupertypeAnonDesugarHandler.class,
                        EditedAlpha.class.getName(),
                        IntProducer.class.getName(),
                        GenericSource.class.getName(),
                        PlainSource.class.getName());
        nestedLoader =
                run(
                        nestedClassesDir,
                        nestedServiceDir,
                        OuterVariableAnonDesugarHandler.class,
                        HOST,
                        HOST + "$Member",
                        GenericSource.class.getName());
    }

    @AfterAll
    static void close() throws IOException {
        loader.close();
        nestedLoader.close();
    }

    // ENGINE-DESUGAR-5
    @Test
    @DisplayName(
            "an E argument of a class or method E is kept on a class and an interface supertype")
    void variableArgumentIsKept() throws Exception {
        assertKept(Argument.VARIABLE, "E@%s");
    }

    // ENGINE-DESUGAR-5
    @Test
    @DisplayName("a nested List<E> argument is kept")
    void nestedArgumentIsKept() throws Exception {
        assertKept(Argument.NESTED, "java.util.List<E@%s>");
    }

    // ENGINE-DESUGAR-5
    @Test
    @DisplayName("a wildcard inside an argument is kept")
    void wildcardInsideArgumentIsKept() throws Exception {
        assertKept(Argument.WILDCARD, "java.util.List<? extends E@%s>");
    }

    // ENGINE-DESUGAR-5
    @Test
    @DisplayName("an E[] argument is kept")
    void arrayArgumentIsKept() throws Exception {
        assertKept(Argument.ARRAY, "E@%s[]");
    }

    // ENGINE-DESUGAR-5
    @Test
    @DisplayName("a concrete argument is kept")
    void concreteArgumentIsKept() throws Exception {
        assertKept(Argument.CONCRETE, "java.lang.String");
    }

    // ENGINE-DESUGAR-5
    @Test
    @DisplayName("a type variable only the supertype names is declared on the satellite, unbounded")
    void namedVariableIsDeclaredWithoutBounds() throws Exception {
        SoftAssertions softly = new SoftAssertions();
        for (Supertype supertype : Supertype.values()) {
            for (Argument argument : Argument.values()) {
                for (Declaration declaration : Declaration.values()) {
                    String outer =
                            GenericSupertypeAnonDesugarHandler.outer(
                                    supertype, argument, declaration);

                    Class<?> satellite = make(outer).getClass();

                    softly.assertThat(
                                    Arrays.stream(satellite.getTypeParameters())
                                            .map(p -> p.getName() + Arrays.toString(p.getBounds()))
                                            .toList())
                            .as(outer)
                            .isEqualTo(
                                    argument == Argument.CONCRETE
                                            ? List.of()
                                            : List.of("E[class java.lang.Object]"));
                }
            }
        }
        softly.assertAll();
    }

    // ENGINE-DESUGAR-5, BYTECODE-BRIDGES-12
    @Test
    @DisplayName("every generic satellite verifies and is called through its supertype")
    void genericSatelliteIsCalledThroughTheSupertype() throws Exception {
        verify(classesDir);
        for (Supertype supertype : Supertype.values()) {
            for (Argument argument : Argument.values()) {
                for (Declaration declaration : Declaration.values()) {
                    String outer =
                            GenericSupertypeAnonDesugarHandler.outer(
                                    supertype, argument, declaration);

                    Object produced = get(loader, supertype.qName(), make(outer));

                    assertThat(produced)
                            .as(outer)
                            .isEqualTo(argument == Argument.VARIABLE ? null : "produced");
                }
            }
        }
    }

    // ENGINE-DESUGAR-5, BYTECODE-BRIDGES-12
    @Test
    @DisplayName("type arguments change no descriptor or erased supertype and add no bridge")
    void typeArgumentsChangeNoDescriptorOrErasedSupertype() throws Exception {
        for (Supertype supertype : Supertype.values()) {
            for (Argument argument : Argument.values()) {
                for (Declaration declaration : Declaration.values()) {
                    String outer =
                            GenericSupertypeAnonDesugarHandler.outer(
                                    supertype, argument, declaration);

                    Class<?> satellite = make(outer).getClass();

                    assertErasedShape(satellite, supertype, "()V");
                }
            }
        }
    }

    // ENGINE-DESUGAR-5, BYTECODE-BRIDGES-12
    @Test
    @DisplayName("a capturing body with a generic supertype returns the captured value, erased")
    void capturingBodyWithGenericSupertypeKeepsItsBehaviour() throws Exception {
        for (Supertype supertype : Supertype.values()) {
            String outer = GenericSupertypeAnonDesugarHandler.capturing(supertype);
            Object captured = new Object();

            Object satellite =
                    loader.loadClass(outer).getMethod("make", Object.class).invoke(null, captured);

            assertThat(get(loader, supertype.qName(), satellite)).isSameAs(captured);
            assertErasedShape(satellite.getClass(), supertype, "(Ljava/lang/Object;)V");
        }
    }

    // ENGINE-DESUGAR-5
    @Test
    @DisplayName("a raw or non-generic supertype with no variable gives no Signature attribute")
    void rawOrNonGenericSupertypeGivesNoSignature() throws Exception {
        for (Bare bare : Bare.values()) {
            String outer = GenericSupertypeAnonDesugarHandler.outer(bare);

            Object satellite = make(outer);

            String called = bare == Bare.PLAIN_INTERFACE ? "produce" : "get";
            Object expected = bare == Bare.PLAIN_INTERFACE ? 7 : "produced";
            assertThat(loader.loadClass(bare.qName()).getMethod(called).invoke(satellite))
                    .as(outer)
                    .isEqualTo(expected);
            assertThat(
                            model(classesDir, satellite.getClass().getName())
                                    .findAttribute(Attributes.signature()))
                    .as(outer)
                    .isEmpty();
        }
    }

    // ENGINE-DESUGAR-5
    @Test
    @DisplayName("a variable of a declaration around the outer class is written and resolves to it")
    void variableAroundTheOuterClassResolvesToItsDeclaration() throws Exception {
        String arguments = "<java.util.List<T@" + HOST + ">>";

        Object ofInterface = makeNested("makeInterface");
        Object ofClass = makeNested("makeClass");

        assertThat(describe(ofInterface.getClass().getGenericInterfaces()[0]))
                .isEqualTo("java.util.function.Supplier" + arguments);
        assertThat(describe(ofClass.getClass().getGenericSuperclass()))
                .isEqualTo(GenericSource.class.getName() + arguments);
        assertThat(ofInterface.getClass().getTypeParameters()).isEmpty();
        assertThat(ofClass.getClass().getTypeParameters()).isEmpty();
    }

    // ENGINE-DESUGAR-5
    @Test
    @DisplayName("a satellite naming a variable around the outer class verifies and runs")
    void satelliteNamingAVariableAroundTheOuterClassRuns() throws Exception {
        verify(nestedClassesDir);

        Object ofInterface = makeNested("makeInterface");
        Object ofClass = makeNested("makeClass");

        assertThat(((Supplier<?>) ofInterface).get()).isEqualTo("produced");
        assertThat(get(nestedLoader, GenericSource.class.getName(), ofClass)).isEqualTo("produced");
    }

    private static void assertKept(@NotNull Argument argument, @NotNull String form)
            throws Exception {
        SoftAssertions softly = new SoftAssertions();
        for (Supertype supertype : Supertype.values()) {
            for (Declaration declaration : Declaration.values()) {
                String outer =
                        GenericSupertypeAnonDesugarHandler.outer(supertype, argument, declaration);

                Class<?> satellite = make(outer).getClass();
                Type written =
                        supertype == Supertype.CLASS
                                ? satellite.getGenericSuperclass()
                                : satellite.getGenericInterfaces()[0];

                softly.assertThat(describe(written))
                        .as(outer)
                        .isEqualTo(
                                supertype.qName()
                                        + "<"
                                        + form.formatted(satellite.getName())
                                        + ">");
            }
        }
        softly.assertAll();
    }

    /** Renders a generic type, resolving every part of it down to the type variables' declarations. */
    @NotNull
    private static String describe(@NotNull Type type) {
        return switch (type) {
            case Class<?> raw -> raw.getName();
            case ParameterizedType parameterized ->
                    describe(parameterized.getRawType())
                            + Arrays.stream(parameterized.getActualTypeArguments())
                                    .map(KekropEngineGenericSupertypeDesugarTest::describe)
                                    .collect(Collectors.joining(", ", "<", ">"));
            case WildcardType wildcard ->
                    wildcard.getLowerBounds().length > 0
                            ? "? super " + describe(wildcard.getLowerBounds()[0])
                            : "? extends " + describe(wildcard.getUpperBounds()[0]);
            case GenericArrayType array -> describe(array.getGenericComponentType()) + "[]";
            case TypeVariable<?> variable ->
                    variable.getName() + "@" + declaration(variable.getGenericDeclaration());
            default -> throw new AssertionError("unexpected type " + type);
        };
    }

    @NotNull
    private static String declaration(@NotNull GenericDeclaration declaration) {
        return declaration instanceof Member member
                ? member.getDeclaringClass().getName() + "." + member.getName()
                : ((Class<?>) declaration).getName();
    }

    /** The satellite's erased supertypes, and its constructor and {@code get} with no bridge beside them. */
    private static void assertErasedShape(
            @NotNull Class<?> satellite, @NotNull Supertype supertype, @NotNull String constructor)
            throws IOException {
        ClassModel model = model(classesDir, satellite.getName());
        boolean isClass = supertype == Supertype.CLASS;
        String internal = supertype.qName().replace('.', '/');

        assertThat(model.superclass().orElseThrow().asInternalName())
                .as(satellite.getName())
                .isEqualTo(isClass ? internal : "java/lang/Object");
        assertThat(model.interfaces().stream().map(ClassEntry::asInternalName).toList())
                .as(satellite.getName())
                .isEqualTo(isClass ? List.of() : List.of(internal));
        assertThat(
                        model.methods().stream()
                                .map(m ->
                                        m.methodName().stringValue() + m.methodType().stringValue())
                                .toList())
                .as(satellite.getName())
                .containsExactlyInAnyOrder("<init>" + constructor, "get()Ljava/lang/Object;");
        assertThat(Arrays.stream(satellite.getDeclaredMethods()).filter(Method::isBridge))
                .as(satellite.getName())
                .isEmpty();
    }

    /** Calls {@code get()} as declared by the supertype. */
    private static Object get(
            @NotNull ClassLoader from, @NotNull String supertype, @NotNull Object satellite)
            throws Exception {
        return from.loadClass(supertype).getMethod("get").invoke(satellite);
    }

    @NotNull
    private static Object make(@NotNull String outer) throws Exception {
        return loader.loadClass(outer).getMethod("make").invoke(null);
    }

    @NotNull
    private static Object makeNested(@NotNull String factory) throws Exception {
        Class<?> host = nestedLoader.loadClass(HOST);
        Class<?> member = nestedLoader.loadClass(HOST + "$Member");
        Object outer = member.getConstructor(host).newInstance(host.getConstructor().newInstance());
        return member.getMethod(factory).invoke(outer);
    }

    @NotNull
    private static ClassModel model(@NotNull Path directory, @NotNull String name)
            throws IOException {
        return ClassFile.of()
                .parse(Files.readAllBytes(directory.resolve(name.replace('.', '/') + ".class")));
    }

    private static void verify(@NotNull Path directory) throws IOException {
        try (Stream<Path> files = Files.walk(directory)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".class")).toList()) {
                BytecodeAssertions.assertValid(Files.readAllBytes(file), directory);
            }
        }
    }

    @NotNull
    private static URLClassLoader run(
            @NotNull Path classes,
            @NotNull Path services,
            @NotNull Class<? extends Handler> handler,
            @NotNull String... compiled)
            throws Exception {
        for (String name : compiled) {
            String resource = name.replace('.', '/') + ".class";
            Path target = classes.resolve(resource);
            Files.createDirectories(target.getParent());
            try (InputStream in =
                    KekropEngineGenericSupertypeDesugarTest.class
                            .getClassLoader()
                            .getResourceAsStream(resource)) {
                Files.copy(Objects.requireNonNull(in), target);
            }
        }
        Path service = services.resolve("handler-registration");
        Files.write(service, List.of(handler.getName()));
        ClassLoader handlers =
                new IsolatingServiceClassLoader(
                        KekropEngineGenericSupertypeDesugarTest.class.getClassLoader(),
                        "META-INF/services/" + Handler.class.getName(),
                        service.toUri().toURL());
        new KekropEngine().run(new EngineInput(classes, handlers));
        return new URLClassLoader(
                new URL[] {classes.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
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
