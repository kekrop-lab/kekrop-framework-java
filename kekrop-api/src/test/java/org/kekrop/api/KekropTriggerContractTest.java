package org.kekrop.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Bucket-A contract oracle for the public marker meta-annotation {@code @KekropTrigger}.
 *
 * <p>{@code @KekropTrigger} is a meta-annotation placed on a Kekrop feature annotation to mark it as
 * a build-time codegen trigger. Its meta-annotation surface is part of its public contract:
 * <ul>
 *     <li>{@code @Target(ANNOTATION_TYPE)} — placeable only on annotation declarations;</li>
 *     <li>{@code @Retention(CLASS)} — readable from bytecode (RuntimeInvisible), no runtime footprint;</li>
 *     <li>{@code @Documented} — surfaced in generated API documentation;</li>
 *     <li>no members — a pure marker, so a trigger annotation is marked by presence alone.</li>
 * </ul>
 *
 * <p>Note on the {@code CLASS} retention assertion: {@link RetentionPolicy#CLASS} is, by definition,
 * NOT visible via runtime reflection. The assertions therefore read the {@code @Retention} and
 * {@code @Target} meta-annotations declared on {@code KekropTrigger.class} itself (both are
 * {@code @Retention(RUNTIME)} JDK meta-annotations, hence reflectively readable) and inspect their
 * values, rather than asking for {@code KekropTrigger} via {@code getAnnotation} on a runtime mirror.
 */
@DisplayName("@KekropTrigger meta-annotation contract")
class KekropTriggerContractTest {

    /** Pins API-TRIGGER-1. */
    @Test
    @DisplayName("is targeted only at ANNOTATION_TYPE")
    void isTargetedOnlyAtAnnotationType() {
        Target target = KekropTrigger.class.getAnnotation(Target.class);

        assertThat(target).as("@KekropTrigger must declare an explicit @Target").isNotNull();
        assertThat(target.value())
                .as("@KekropTrigger must be placeable only on annotation declarations")
                .containsExactly(ElementType.ANNOTATION_TYPE);
    }

    /** Pins API-TRIGGER-2. */
    @Test
    @DisplayName("has CLASS retention (bytecode-visible, no runtime footprint)")
    void hasClassRetention() {
        Retention retention = KekropTrigger.class.getAnnotation(Retention.class);

        assertThat(retention).as("@KekropTrigger must declare an explicit @Retention").isNotNull();
        assertThat(retention.value())
                .as("@KekropTrigger must be retained in bytecode but invisible at runtime")
                .isEqualTo(RetentionPolicy.CLASS);
    }

    /** Pins API-TRIGGER-3. */
    @Test
    @DisplayName("is @Documented")
    void isDocumented() {
        assertThat(KekropTrigger.class.isAnnotationPresent(Documented.class))
                .as("@KekropTrigger must be @Documented")
                .isTrue();
    }

    /** Pins API-TRIGGER-4. */
    @Test
    @DisplayName("declares no members (pure marker)")
    void declaresNoMembers() {
        assertThat(KekropTrigger.class.getDeclaredMethods())
                .as("@KekropTrigger must be a pure marker: adding a member is a public API break")
                .isEmpty();
    }
}
