package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.TypeVariable;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.engine.e4.EditedAlpha;
import org.kekrop.engine.gap3b.UnboundedWildcardAnonDesugarHandler;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.array.KekropArrayTypeBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.variable.KekropTypeVariableBuilder;
import org.kekrop.model.ast.type.wildcard.KekropWildcardTypeBuilder;
import org.kekrop.model.ast.typearg.KekropTypeArgumentBuilder;
import org.kekrop.model.ast.typearg.list.KekropTypeArgumentList;
import org.kekrop.model.ast.typeparam.KekropTypeParameterBuilder;

/** An anonymous class naming {@code ?} inside a generic class or method is desugared and runs. */
class KekropEngineUnboundedWildcardDesugarTest {

    @NotNull
    private static final String HANDLER_SERVICE = "META-INF/services/org.kekrop.engine.Handler";

    // Pins ENGINE-DESUGAR-5.
    @Test
    @DisplayName(
            "an unbounded wildcard names no type variable; ? extends T and ? super U still name theirs")
    void unboundedWildcardInGenericClassAndMethodBuildsAndRuns(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        copyCompiledClassInto(classesDir, EditedAlpha.class);
        Path serviceFile = serviceDir.resolve("handler-registration");
        Files.write(serviceFile, List.of(UnboundedWildcardAnonDesugarHandler.class.getName()));
        ClassLoader handlers =
                new IsolatingServiceClassLoader(
                        getClass().getClassLoader(), serviceFile.toUri().toURL());

        new KekropEngine().run(new EngineInput(classesDir, handlers));

        try (Stream<Path> files = Files.walk(classesDir)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".class")).toList()) {
                BytecodeAssertions.assertValid(Files.readAllBytes(file));
            }
        }
        URL[] urls = {classesDir.toUri().toURL()};
        try (URLClassLoader loader =
                new URLClassLoader(urls, ClassLoader.getPlatformClassLoader())) {
            assertRuns(loader, UnboundedWildcardAnonDesugarHandler.IN_CLASS);
            assertRuns(loader, UnboundedWildcardAnonDesugarHandler.IN_METHOD);
        }
    }

    // Pins ENGINE-DESUGAR-5.
    @Test
    @DisplayName("a supertype naming ? is walked, and a variable nested beside it is still named")
    void unboundedWildcardInSupertypeNamesNoVariable() {
        KekropType variable =
                new KekropTypeVariableBuilder()
                        .withParameter(new KekropTypeParameterBuilder("T").build())
                        .build();
        KekropType array = new KekropArrayTypeBuilder().withType(variable).build();
        KekropType wildcard = new KekropWildcardTypeBuilder().build();
        KekropPlainClassBuilder satellite =
                new KekropPlainClassBuilder()
                        .withQName("com.example.Outer$anon1")
                        .withSuperClass(complex("com.example.Base", wildcard))
                        .withInterface(complex("java.util.Map", wildcard, array));

        EnclosingTypeVariables.declareNamed(
                satellite,
                List.of(
                        new KekropTypeParameterBuilder("T").build(),
                        new KekropTypeParameterBuilder("U").build()));

        assertThat(satellite.build().getTypeParameterList())
                .containsExactly(new KekropTypeParameterBuilder("T").build());
    }

    @NotNull
    private static KekropComplexType complex(@NotNull String qName, KekropType... arguments) {
        KekropTypeArgumentList list = KekropTypeArgumentList.of();
        for (KekropType argument : arguments) {
            list.add(new KekropTypeArgumentBuilder(argument).build());
        }
        return new KekropComplexTypeBuilder().withQName(qName).withArgumentList(list).build();
    }

    private static void assertRuns(@NotNull URLClassLoader loader, @NotNull String outerQName)
            throws Exception {
        Class<?> outer = Class.forName(outerQName, true, loader);
        Object produced = outer.getDeclaredMethod("make", Object.class).invoke(null, "held");
        Class<?> satellite = produced.getClass();

        assertThat(((Supplier<?>) produced).get()).isEqualTo("held");
        assertThat(satellite.getTypeParameters())
                .extracting(TypeVariable::getName)
                .containsExactly("T", "U");
        assertFieldType(satellite, "plain", "java.util.List<?>");
        assertFieldType(satellite, "nested", "java.util.Map<java.lang.String, java.util.List<?>>");
        assertFieldType(satellite, "array", "java.util.List<?>[]");
        assertFieldType(satellite, "upper", "java.util.List<? extends T>");
        assertFieldType(satellite, "lower", "java.util.List<? super U>");

        List<?> list = List.of(1);
        var echo = satellite.getMethod("echo", List.class);
        assertThat(echo.getGenericReturnType().getTypeName()).isEqualTo("java.util.List<?>");
        assertThat(echo.invoke(produced, list)).isSameAs(list);
        List<?>[] array = {list};
        assertThat(
                        satellite
                                .getMethod("echoArray", List[].class)
                                .invoke(produced, new Object[] {array}))
                .isSameAs(array);
        var echoOwn = satellite.getMethod("echoOwn", Comparable.class);
        assertThat(echoOwn.getTypeParameters()[0].getBounds()[0].getTypeName())
                .isEqualTo("java.lang.Comparable<?>");
        assertThat(echoOwn.invoke(produced, "own")).isEqualTo("own");
    }

    private static void assertFieldType(
            @NotNull Class<?> satellite, @NotNull String field, @NotNull String type)
            throws NoSuchFieldException {
        assertThat(satellite.getDeclaredField(field).getGenericType().getTypeName())
                .isEqualTo(type);
    }

    private void copyCompiledClassInto(@NotNull Path classesDir, @NotNull Class<?> type)
            throws IOException {
        String resource = type.getName().replace('.', '/') + ".class";
        Path target = classesDir.resolve(resource);
        Files.createDirectories(target.getParent());
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).as("compiled .class for " + type.getName()).isNotNull();
            Files.copy(in, target);
        }
    }

    /** Serves one caller-supplied handler registration and otherwise delegates. */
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
}
