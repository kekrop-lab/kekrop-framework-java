package org.kekrop.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.annotation.Annotation;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Bucket-A contract oracle shared by the four parameter-group marker annotations ({@link PathGroup
 * @PathGroup}, {@link QueryGroup @QueryGroup}, {@link HeaderGroup @HeaderGroup}, {@link CookieGroup
 * @CookieGroup}): all four are pure, member-less {@code TYPE} markers of identical shape.
 *
 * <p>Pins {@code WEB-GROUP-1}.
 */
@DisplayName("Parameter-group marker annotations, shared contract")
class GroupMarkerAnnotationsContractTest {

    private static final List<Class<? extends Annotation>> GROUP_MARKERS =
            List.of(PathGroup.class, QueryGroup.class, HeaderGroup.class, CookieGroup.class);

    @Test
    @DisplayName("each is targeted only at TYPE")
    void isTargetedOnlyAtType() {
        for (Class<? extends Annotation> marker : GROUP_MARKERS) {
            Target target = marker.getAnnotation(Target.class);

            assertThat(target).as("@Target on %s", marker.getSimpleName()).isNotNull();
            assertThat(target.value())
                    .as("@Target value on %s", marker.getSimpleName())
                    .containsExactly(ElementType.TYPE);
        }
    }

    @Test
    @DisplayName("each has CLASS retention")
    void hasClassRetention() {
        for (Class<? extends Annotation> marker : GROUP_MARKERS) {
            Retention retention = marker.getAnnotation(Retention.class);

            assertThat(retention).as("@Retention on %s", marker.getSimpleName()).isNotNull();
            assertThat(retention.value())
                    .as("@Retention value on %s", marker.getSimpleName())
                    .isEqualTo(RetentionPolicy.CLASS);
        }
    }

    @Test
    @DisplayName("each declares no members (pure marker)")
    void declaresNoMembers() {
        for (Class<? extends Annotation> marker : GROUP_MARKERS) {
            assertThat(marker.getDeclaredMethods())
                    .as("members of %s", marker.getSimpleName())
                    .isEmpty();
        }
    }

    @Test
    @DisplayName("none of the four carries @KekropTrigger (a verb annotation does, as the control)")
    void noneCarriesKekropTrigger() {
        assertThat(
                        ClassFileAnnotations.find(
                                ClassFileAnnotations.onType(Get.class),
                                org.kekrop.api.KekropTrigger.class))
                .as("control: @Get carries the trigger")
                .isNotNull();
        for (Class<? extends Annotation> marker : GROUP_MARKERS) {
            assertThat(
                            ClassFileAnnotations.find(
                                    ClassFileAnnotations.onType(marker),
                                    org.kekrop.api.KekropTrigger.class))
                    .as("@KekropTrigger on %s", marker.getSimpleName())
                    .isNull();
        }
    }
}
