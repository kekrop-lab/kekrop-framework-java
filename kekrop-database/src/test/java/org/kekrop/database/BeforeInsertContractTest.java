package org.kekrop.database;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.Method;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

// Pins DATABASE-ANNOTATION-1, DATABASE-ANNOTATION-3, DATABASE-HOOKS-1.
/**
 * Bucket-A contract oracle for {@code @BeforeInsert}: target, retention and
 * zero declared members — declarations only, no discovery/validation/codegen.
 *
 * <p>See {@link TableContractTest} for the note on why the {@code CLASS}-retention assertion reads the
 * {@code @Retention}/{@code @Target} meta-annotations rather than a runtime-visible presence check.
 */
@DisplayName("@BeforeInsert annotation contract")
class BeforeInsertContractTest {

    /** A real, genuinely-annotated fixture for {@link #isInvisibleAtRuntimeOnARealAnnotatedMethod()}. */
    private static final class ProbeEntity {
        @BeforeInsert
        @SuppressWarnings("EmptyMethod") // intentional: this fixture exists only to carry
        // @BeforeInsert for the reflection probe above — an empty body is exactly right, the
        // inspection is structurally inapplicable here, not describing a defect
        void probeHook() {}
    }

    @Test
    @DisplayName(
            "is genuinely invisible via runtime reflection on a real @BeforeInsert-annotated "
                    + "method (end-to-end proof, not just the meta-annotation reading)")
    @SuppressWarnings(
            "ReflectionForUnavailableAnnotation") // intentional: probing that a CLASS-retained
    // annotation is unreachable via runtime reflection is the point of this test
    void isInvisibleAtRuntimeOnARealAnnotatedMethod() throws NoSuchMethodException {
        Method probeHook = ProbeEntity.class.getDeclaredMethod("probeHook");

        assertThat(probeHook.isAnnotationPresent(BeforeInsert.class))
                .as("CLASS retention must make @BeforeInsert invisible to isAnnotationPresent")
                .isFalse();
        assertThat(probeHook.getAnnotation(BeforeInsert.class))
                .as("CLASS retention must make @BeforeInsert invisible to getAnnotation")
                .isNull();
    }

    @Test
    @DisplayName("is targeted only at METHOD")
    void isTargetedOnlyAtMethod() {
        Target target = BeforeInsert.class.getAnnotation(Target.class);

        assertThat(target).as("@BeforeInsert must declare an explicit @Target").isNotNull();
        assertThat(target.value())
                .as("@BeforeInsert must be placeable only on a method declaration")
                .containsExactly(ElementType.METHOD);
    }

    @Test
    @DisplayName("has CLASS retention (bytecode-visible, no runtime footprint)")
    void hasClassRetention() {
        Retention retention = BeforeInsert.class.getAnnotation(Retention.class);

        assertThat(retention).as("@BeforeInsert must declare an explicit @Retention").isNotNull();
        assertThat(retention.value())
                .as("@BeforeInsert must be retained in bytecode but invisible at runtime")
                .isEqualTo(RetentionPolicy.CLASS);
    }

    @Test
    @DisplayName("declares no members (a pure marker)")
    void declaresNoMembers() {
        assertThat(BeforeInsert.class.getDeclaredMethods()).isEmpty();
    }
}
