package org.kekrop.logger;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.lang.annotation.ElementType;
import java.lang.annotation.Target;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Pins LOGGER-ANNOTATION-2 (target and trigger meta-annotation) and LOGGER-ANNOTATION-3 (element defaults). */
class LoggableAnnotationTest {

    @Test
    @DisplayName("@Loggable is applicable to methods only")
    void targetsMethodsOnly() {
        Target target = Loggable.class.getAnnotation(Target.class);

        assertThat(target).isNotNull();
        assertThat(target.value()).containsExactly(ElementType.METHOD);
    }

    @Test
    @DisplayName(
            "@Loggable carries the @KekropTrigger meta-annotation (CLASS retention: read from the class file)")
    void isAKekropTrigger() throws IOException {
        // @KekropTrigger has CLASS retention, so reflection cannot see it: the class file's
        // constant pool is the
        // observable evidence. The descriptor appears there only because @Loggable is annotated
        // with it.
        byte[] classFile;
        try (InputStream in = Loggable.class.getResourceAsStream("Loggable.class")) {
            assertThat(in).isNotNull();
            classFile = in.readAllBytes();
        }

        String constantPoolText = new String(classFile, StandardCharsets.ISO_8859_1);

        assertThat(constantPoolText).contains("Lorg/kekrop/api/KekropTrigger;");
    }

    @Test
    @DisplayName(
            "@Loggable declares exactly args, duration, result and level, with the fixed defaults")
    void declaresFourElementsWithFixedDefaults() throws NoSuchMethodException {
        assertThat(Loggable.class.getDeclaredMethods())
                .extracting(Method::getName)
                .containsExactlyInAnyOrder("args", "duration", "result", "level");

        assertThat(Loggable.class.getDeclaredMethod("args").getDefaultValue()).isEqualTo(false);
        assertThat(Loggable.class.getDeclaredMethod("duration").getDefaultValue()).isEqualTo(true);
        assertThat(Loggable.class.getDeclaredMethod("result").getDefaultValue()).isEqualTo(false);
        assertThat(Loggable.class.getDeclaredMethod("level").getDefaultValue())
                .isEqualTo(LogLevel.INFO);
    }
}
