package org.kekrop.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.annotation.Annotation;
import java.lang.annotation.ElementType;
import java.lang.annotation.Repeatable;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Bucket-A contract oracle shared by every HTTP-verb route annotation ({@link Get @Get}, {@link
 * Post @Post}, {@link Put @Put}, {@link Patch @Patch}, {@link Delete @Delete}, {@link Options
 * @Options}, {@link Head @Head}): all seven share the identical structural shape, so one
 * data-driven loop covers all seven rather than duplicating the same assertions
 * seven times over across seven near-identical files.
 *
 * <p>Pins {@code WEB-ROUTE-1}.
 */
@DisplayName("HTTP-verb route annotations, shared contract")
class HttpVerbAnnotationsContractTest {

    /**
     * The {@code @KekropTrigger} marker's JVM type descriptor — matched against raw {@code .class}
     * bytes rather than read via reflection, since {@link RetentionPolicy#CLASS} is by definition
     * invisible to {@code isAnnotationPresent} (the same technique {@code kekrop-database}'s
     * {@code TableSuperclassContractTest} uses for its own {@code @KekropTrigger} check).
     */
    private static final String KEKROP_TRIGGER_DESCRIPTOR = "Lorg/kekrop/api/KekropTrigger;";

    private static final List<Class<? extends Annotation>> VERBS =
            List.of(
                    Get.class,
                    Post.class,
                    Put.class,
                    Patch.class,
                    Delete.class,
                    Options.class,
                    Head.class);

    @Test
    @DisplayName("each is targeted only at METHOD")
    void isTargetedOnlyAtMethod() {
        for (Class<? extends Annotation> verb : VERBS) {
            Target target = verb.getAnnotation(Target.class);

            assertThat(target).as("@Target on %s", verb.getSimpleName()).isNotNull();
            assertThat(target.value())
                    .as("@Target value on %s", verb.getSimpleName())
                    .containsExactly(ElementType.METHOD);
        }
    }

    @Test
    @DisplayName("each has CLASS retention")
    void hasClassRetention() {
        for (Class<? extends Annotation> verb : VERBS) {
            Retention retention = verb.getAnnotation(Retention.class);

            assertThat(retention).as("@Retention on %s", verb.getSimpleName()).isNotNull();
            assertThat(retention.value())
                    .as("@Retention value on %s", verb.getSimpleName())
                    .isEqualTo(RetentionPolicy.CLASS);
        }
    }

    @Test
    @DisplayName("each carries @KekropTrigger")
    void carriesKekropTrigger() {
        for (Class<? extends Annotation> verb : VERBS) {
            assertThat(readRawClassBytes(verb))
                    .as("@KekropTrigger on %s", verb.getSimpleName())
                    .contains(KEKROP_TRIGGER_DESCRIPTOR);
        }
    }

    @Test
    @DisplayName("each value() defaults to \"\"")
    void valueDefaultsToEmpty() throws NoSuchMethodException {
        for (Class<? extends Annotation> verb : VERBS) {
            Method value = verb.getDeclaredMethod("value");

            assertThat(value.getDefaultValue())
                    .as("value() default on %s", verb.getSimpleName())
                    .isEqualTo("");
        }
    }

    @Test
    @DisplayName("each is @Repeatable via its own nested List container")
    void isRepeatableViaOwnListContainer() {
        for (Class<? extends Annotation> verb : VERBS) {
            Repeatable repeatable = verb.getAnnotation(Repeatable.class);

            assertThat(repeatable).as("@Repeatable on %s", verb.getSimpleName()).isNotNull();
            Class<? extends Annotation> container = repeatable.value();
            assertThat(container.getEnclosingClass())
                    .as("container's enclosing class for %s", verb.getSimpleName())
                    .isEqualTo(verb);
            assertThat(container.getSimpleName())
                    .as("container name for %s", verb.getSimpleName())
                    .isEqualTo("List");
            assertThat(container.getDeclaredMethods())
                    .as("container members for %s", verb.getSimpleName())
                    .hasSize(1);
            assertThat(container.getDeclaredMethods()[0].getReturnType())
                    .as("container value() return type for %s", verb.getSimpleName())
                    .isEqualTo(verb.arrayType());
        }
    }

    /**
     * Reads a class's own compiled {@code .class} bytes off the test classpath, decoded as ISO-8859-1
     * (a lossless byte-to-char mapping, since the search target is pure ASCII) so the result can be
     * searched with a plain {@code String} substring check. Used only to probe for a
     * {@link RetentionPolicy#CLASS}-retained annotation's presence, which reflection cannot see.
     */
    private static String readRawClassBytes(Class<?> type) {
        String resourceName = type.getSimpleName() + ".class";
        try (InputStream in = type.getResourceAsStream(resourceName)) {
            if (in == null) {
                throw new IllegalStateException(
                        "Could not locate class-file resource: " + resourceName);
            }
            return new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
        } catch (IOException e) {
            throw new UncheckedIOException(
                    "Failed to read class-file resource: " + resourceName, e);
        }
    }

    @Test
    @DisplayName("each nested List container is METHOD-targeted and CLASS-retained")
    void listContainerIsMethodTargetedAndClassRetained() {
        for (Class<? extends Annotation> verb : VERBS) {
            Class<? extends Annotation> container = verb.getAnnotation(Repeatable.class).value();
            Target target = container.getAnnotation(Target.class);
            Retention retention = container.getAnnotation(Retention.class);

            assertThat(target).as("@Target on %s.List", verb.getSimpleName()).isNotNull();
            assertThat(target.value())
                    .as("@Target value on %s.List", verb.getSimpleName())
                    .containsExactly(ElementType.METHOD);
            assertThat(retention).as("@Retention on %s.List", verb.getSimpleName()).isNotNull();
            assertThat(retention.value())
                    .as("@Retention value on %s.List", verb.getSimpleName())
                    .isEqualTo(RetentionPolicy.CLASS);
        }
    }
}
