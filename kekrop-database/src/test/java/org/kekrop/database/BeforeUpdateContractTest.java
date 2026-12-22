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
 * Bucket-A contract oracle for {@code @BeforeUpdate}: target, retention and
 * zero declared members — declarations only, no discovery/validation/codegen. The
 * "exactly one parameter, of the declaring entity's own type" signature constraint is a build-time
 * validation concern of {@code kekrop-database-handler} (a separate module), so it is not — and
 * cannot be — enforced or asserted here at the annotation-declaration level.
 *
 * <p>See {@link TableContractTest} for the note on why the {@code CLASS}-retention assertion reads the
 * {@code @Retention}/{@code @Target} meta-annotations rather than a runtime-visible presence check.
 */
@DisplayName("@BeforeUpdate annotation contract")
class BeforeUpdateContractTest {

    /** A real, genuinely-annotated fixture for {@link #isInvisibleAtRuntimeOnARealAnnotatedMethod()}. */
    private static final class ProbeEntity {
        @BeforeUpdate
        @SuppressWarnings({"EmptyMethod", "unused"}) // intentional: this fixture exists only to
        // carry @BeforeUpdate for the reflection probe above — an empty body is exactly right and
        // the `old` parameter is required by the annotated signature but never read, since neither
        // is called; the inspections are structurally inapplicable here, not describing a defect
        void probeHook(ProbeEntity old) {}
    }

    @Test
    @DisplayName(
            "is genuinely invisible via runtime reflection on a real @BeforeUpdate-annotated "
                    + "method (end-to-end proof, not just the meta-annotation reading)")
    @SuppressWarnings(
            "ReflectionForUnavailableAnnotation") // intentional: probing that a CLASS-retained
    // annotation is unreachable via runtime reflection is the point of this test
    void isInvisibleAtRuntimeOnARealAnnotatedMethod() throws NoSuchMethodException {
        Method probeHook = ProbeEntity.class.getDeclaredMethod("probeHook", ProbeEntity.class);

        assertThat(probeHook.isAnnotationPresent(BeforeUpdate.class))
                .as("CLASS retention must make @BeforeUpdate invisible to isAnnotationPresent")
                .isFalse();
        assertThat(probeHook.getAnnotation(BeforeUpdate.class))
                .as("CLASS retention must make @BeforeUpdate invisible to getAnnotation")
                .isNull();
    }

    @Test
    @DisplayName("is targeted only at METHOD")
    void isTargetedOnlyAtMethod() {
        Target target = BeforeUpdate.class.getAnnotation(Target.class);

        assertThat(target).as("@BeforeUpdate must declare an explicit @Target").isNotNull();
        assertThat(target.value())
                .as("@BeforeUpdate must be placeable only on a method declaration")
                .containsExactly(ElementType.METHOD);
    }

    @Test
    @DisplayName("has CLASS retention (bytecode-visible, no runtime footprint)")
    void hasClassRetention() {
        Retention retention = BeforeUpdate.class.getAnnotation(Retention.class);

        assertThat(retention).as("@BeforeUpdate must declare an explicit @Retention").isNotNull();
        assertThat(retention.value())
                .as("@BeforeUpdate must be retained in bytecode but invisible at runtime")
                .isEqualTo(RetentionPolicy.CLASS);
    }

    @Test
    @DisplayName("declares no members (a pure marker)")
    void declaresNoMembers() {
        assertThat(BeforeUpdate.class.getDeclaredMethods()).isEmpty();
    }
}
