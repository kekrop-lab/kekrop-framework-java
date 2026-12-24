package org.kekrop.logger.handler;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.engine.EngineInput;
import org.kekrop.engine.KekropEngine;
import org.kekrop.logger.KekropLogger;

/** Runs the real engine with {@link LoggableHandler} over javac-compiled generic methods. */
class LoggableGenericArgumentsTest {

    // Pins ENGINE-RELOCATION-4.
    // Pins FRAMEWORK-OPACITY-6
    @Test
    @DisplayName(
            "@Loggable wraps a method whose type variable is only inside type arguments, and it runs")
    void loggableWrapsMethodsWithTypeVariablesInsideTypeArguments(@TempDir Path classesDir)
            throws Exception {
        // Arrange
        String name = LoggableGenericArgumentsTarget.class.getName();
        String resource = name.replace('.', '/') + ".class";
        Path classFile = classesDir.resolve(resource);
        Files.createDirectories(classFile.getParent());
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).isNotNull();
            Files.copy(in, classFile);
        }

        // Act
        new KekropEngine().run(new EngineInput(classesDir, getClass().getClassLoader()));

        // Assert
        URL logger = KekropLogger.class.getProtectionDomain().getCodeSource().getLocation();
        URL[] urls = {classesDir.toUri().toURL(), logger};
        try (URLClassLoader loader =
                new URLClassLoader(urls, ClassLoader.getPlatformClassLoader())) {
            BytecodeAssertions.assertValid(Files.readAllBytes(classFile), loader);
            Class<?> woven = Class.forName(name, true, loader);
            assertThat(Arrays.stream(woven.getDeclaredMethods()).map(Method::getName))
                    .contains(
                            "sizeOf$original",
                            "same$original",
                            "count$original",
                            "nested$original",
                            "wildcard$original");
            Object target = woven.getConstructor().newInstance();
            List<String> items = List.of("a", "b");
            assertThat(invoke(target, "sizeOf", List.class, items)).isEqualTo(2);
            assertThat(invoke(target, "same", List.class, items)).isEqualTo(items);
            assertThat(invoke(target, "count", List.class, items)).isEqualTo(2);
            assertThat(invoke(target, "nested", Map.class, Map.of("k", items))).isEqualTo(1);
            assertThat(invoke(target, "wildcard", List.class, items)).isEqualTo(2);
        }
    }

    private static Object invoke(
            @NotNull Object target,
            @NotNull String method,
            @NotNull Class<?> parameterType,
            @NotNull Object argument)
            throws ReflectiveOperationException {
        return target.getClass().getMethod(method, parameterType).invoke(target, argument);
    }
}
