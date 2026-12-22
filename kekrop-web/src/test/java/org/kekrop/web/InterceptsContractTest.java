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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Bucket-A contract oracle for {@code @Intercepts} — the annotation that now carries what
 * {@link Interceptor}'s own {@code appliesTo()}/{@code after()} methods used to, placed on the
 * <b>marker annotation's own declaration</b> rather than on the interceptor implementation (see both
 * types' own javadoc for why the direction matters).
 *
 * <p>Pins {@code WEB-INTERCEPTOR-2}.
 */
@DisplayName("@Intercepts contract")
class InterceptsContractTest {

    /**
     * {@code @Intercepts}'s own JVM type descriptor — matched against raw {@code .class} bytes rather
     * than read via reflection, since {@link RetentionPolicy#CLASS} is invisible to
     * {@code isAnnotationPresent}/{@code getAnnotation} (the same technique {@link RouteContractTest}
     * and siblings already use).
     */
    private static final String INTERCEPTS_DESCRIPTOR = "Lorg/kekrop/web/Intercepts;";

    private static final class FakeSecuredInterceptor implements Interceptor<String> {
        // before(...) is not a literal Interceptor method (see the interface's own javadoc) - it is
        // discovered structurally by the framework, never called directly here.
        @SuppressWarnings("unused")
        public @NotNull String before() {
            return "authenticated-user";
        }
    }

    /**
     * Placed on an annotation-type declaration — legal because {@link ElementType#TYPE} covers it (see
     * {@code @Intercepts}'s own javadoc) — proving the shape actually compiles, not merely that the
     * JLS permits it in the abstract.
     */
    @Target(ElementType.PARAMETER)
    @Retention(RetentionPolicy.RUNTIME)
    @Intercepts(FakeSecuredInterceptor.class)
    @interface FakeSecuredMarker {}

    @Test
    @DisplayName("is targeted only at TYPE")
    void isTargetedOnlyAtType() {
        Target target = Intercepts.class.getAnnotation(Target.class);

        assertThat(target).isNotNull();
        assertThat(target.value()).containsExactly(ElementType.TYPE);
    }

    @Test
    @DisplayName("has CLASS retention")
    void hasClassRetention() {
        Retention retention = Intercepts.class.getAnnotation(Retention.class);

        assertThat(retention).isNotNull();
        assertThat(retention.value()).isEqualTo(RetentionPolicy.CLASS);
    }

    @Test
    @DisplayName("value() is mandatory (no default)")
    void valueHasNoDefault() throws NoSuchMethodException {
        Method value = Intercepts.class.getDeclaredMethod("value");

        assertThat(value.getDefaultValue()).isNull();
        assertThat(value.getReturnType()).isEqualTo(Class.class);
    }

    @Test
    @DisplayName("after() defaults to an empty ordering constraint")
    void afterDefaultsToEmpty() throws NoSuchMethodException {
        Method after = Intercepts.class.getDeclaredMethod("after");

        assertThat((Class<?>[]) after.getDefaultValue()).isEmpty();
        assertThat(after.getReturnType()).isEqualTo(Class[].class);
    }

    @Test
    @DisplayName(
            "compiles and lands in bytecode when placed on a marker annotation's own declaration")
    void compilesOnAnnotationTypeDeclaration() {
        assertThat(FakeSecuredMarker.class.isAnnotation()).isTrue();
        assertThat(readRawClassBytes(FakeSecuredMarker.class))
                .as(
                        "@Intercepts must actually be written into the marker's own compiled bytecode, "
                                + "not merely accepted by the compiler and then silently dropped")
                .contains(INTERCEPTS_DESCRIPTOR);
    }

    /**
     * Reads a class's own compiled {@code .class} bytes off the test classpath, decoded as ISO-8859-1
     * (a lossless byte-to-char mapping, since the search target is pure ASCII) so the result can be
     * searched with a plain {@code String} substring check. The resource name is derived from the
     * class's own binary name (never just {@link Class#getSimpleName()}), so this also works for a
     * nested fixture such as {@link FakeSecuredMarker}, whose compiled file is
     * {@code InterceptsContractTest$FakeSecuredMarker.class}, not {@code FakeSecuredMarker.class}.
     */
    private static String readRawClassBytes(Class<?> type) {
        String binaryName = type.getName();
        String resourceName = binaryName.substring(binaryName.lastIndexOf('.') + 1) + ".class";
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
