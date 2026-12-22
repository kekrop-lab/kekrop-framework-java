package org.kekrop.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Bucket-A contract oracle for {@code @Route}.
 *
 * <p>Pins {@code WEB-ROUTE-2}.
 */
@DisplayName("@Route contract")
class RouteContractTest {

    /**
     * The {@code @KekropTrigger} marker's JVM type descriptor — see {@link #readRawClassBytes(Class)}
     * for why this is matched against raw {@code .class} bytes rather than read via reflection
     * ({@link RetentionPolicy#CLASS} is invisible to {@code isAnnotationPresent}, the same reason
     * {@code kekrop-database}'s {@code TableSuperclassContractTest} uses this identical technique).
     */
    private static final String KEKROP_TRIGGER_DESCRIPTOR = "Lorg/kekrop/api/KekropTrigger;";

    @Test
    @DisplayName("is targeted only at TYPE")
    void isTargetedOnlyAtType() {
        Target target = Route.class.getAnnotation(Target.class);

        assertThat(target).isNotNull();
        assertThat(target.value()).containsExactly(ElementType.TYPE);
    }

    @Test
    @DisplayName("has CLASS retention")
    void hasClassRetention() {
        Retention retention = Route.class.getAnnotation(Retention.class);

        assertThat(retention).isNotNull();
        assertThat(retention.value()).isEqualTo(RetentionPolicy.CLASS);
    }

    @Test
    @DisplayName(
            "does not carry @KekropTrigger (see its own javadoc): the descriptor is genuinely "
                    + "absent from its compiled bytecode, not merely invisible to reflection")
    // The CLASS-retention reflection check below is deliberately trivial (see its own .as() message
    // and this method's own @DisplayName) - the real proof is the raw-bytecode check that follows
    // it.
    @SuppressWarnings("ReflectionForUnavailableAnnotation")
    void doesNotCarryKekropTrigger() {
        assertThat(Route.class.isAnnotationPresent(org.kekrop.api.KekropTrigger.class))
                .as(
                        "CLASS retention already makes this assertion trivially true regardless of "
                                + "presence; the real proof is the raw-bytecode check below")
                .isFalse();
        assertThat(readRawClassBytes(Route.class))
                .as("@Route must not carry @KekropTrigger (see its own javadoc for why)")
                .doesNotContain(KEKROP_TRIGGER_DESCRIPTOR);
    }

    @Test
    @DisplayName("value() defaults to \"\" (no prefix)")
    void valueDefaultsToEmpty() {
        assertThat(Route.class.getDeclaredMethods()).hasSize(1);
        assertThat(Route.class.getDeclaredMethods()[0].getDefaultValue()).isEqualTo("");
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
}
