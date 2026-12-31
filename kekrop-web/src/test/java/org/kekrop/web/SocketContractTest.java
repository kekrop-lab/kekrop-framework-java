package org.kekrop.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Bucket-A contract oracle for {@code @Socket}.
 *
 * <p>Pins {@code WEB-SOCKET-1} and {@code WEB-SOCKET-23}.
 */
@DisplayName("@Socket contract")
class SocketContractTest {

    /**
     * The {@code @KekropTrigger} marker's JVM type descriptor — see {@link #readRawClassBytes(Class)}
     * for why this is matched against raw {@code .class} bytes rather than read via reflection
     * ({@link RetentionPolicy#CLASS} is invisible to {@code isAnnotationPresent}, the same technique
     * {@link RouteContractTest} and {@link HttpVerbAnnotationsContractTest} already use).
     */
    private static final String KEKROP_TRIGGER_DESCRIPTOR = "Lorg/kekrop/api/KekropTrigger;";

    @Test
    @DisplayName("is targeted only at TYPE")
    void isTargetedOnlyAtType() {
        Target target = Socket.class.getAnnotation(Target.class);

        assertThat(target).isNotNull();
        assertThat(target.value()).containsExactly(ElementType.TYPE);
    }

    @Test
    @DisplayName("has CLASS retention")
    void hasClassRetention() {
        Retention retention = Socket.class.getAnnotation(Retention.class);

        assertThat(retention).isNotNull();
        assertThat(retention.value()).isEqualTo(RetentionPolicy.CLASS);
    }

    @Test
    @DisplayName("carries @KekropTrigger (the single class-level trigger for the socket half)")
    void carriesKekropTrigger() {
        assertThat(readRawClassBytes(Socket.class))
                .as("@Socket must carry @KekropTrigger (see its own javadoc for why)")
                .contains(KEKROP_TRIGGER_DESCRIPTOR);
    }

    @Test
    @DisplayName("value() has no default (a socket class always has an address)")
    void valueHasNoDefault() throws NoSuchMethodException {
        assertThat(Socket.class.getDeclaredMethod("value").getDefaultValue()).isNull();
    }

    // Pins WEB-SOCKET-1, WEB-SOCKET-23.
    @Test
    @DisplayName("declares value() and the three keep-alive members, the keep-alive off by default")
    void declaresTheThreeKeepAliveMembersWithTheirDefaults() throws NoSuchMethodException {
        assertThat(Socket.class.getDeclaredMethods())
                .extracting(Method::getName)
                .containsExactlyInAnyOrder(
                        "value",
                        "pingIntervalSeconds",
                        "pongTimeoutSeconds",
                        "pongTimeoutCloseCode");
        assertIntMember("pingIntervalSeconds", 0);
        assertIntMember("pongTimeoutSeconds", 10);
        assertIntMember("pongTimeoutCloseCode", 4408);
    }

    private static void assertIntMember(String name, int defaultValue)
            throws NoSuchMethodException {
        Method member = Socket.class.getDeclaredMethod(name);
        assertThat(member.getReturnType()).isEqualTo(int.class);
        assertThat(member.getDefaultValue()).isEqualTo(defaultValue);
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
    @DisplayName("value() is a String address")
    void valueIsAString() throws NoSuchMethodException {
        assertThat(Socket.class.getDeclaredMethod("value").getReturnType()).isEqualTo(String.class);
    }
}
