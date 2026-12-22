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
 * Bucket-A contract oracle shared by {@link OnOpen @OnOpen} and {@link OnClose @OnClose}: both are
 * bare method markers with the identical structural shape, so one
 * data-driven loop covers both rather than duplicating the same assertions twice — the same approach
 * {@link HttpVerbAnnotationsContractTest} uses for the seven HTTP verb annotations. {@link
 * OnMessage @OnMessage} carries a member ({@link OnMessage#value()}) and is covered by its own {@link
 * OnMessageContractTest} instead.
 *
 * <p>Pins {@code WEB-SOCKET-2}.
 */
@DisplayName("@OnOpen / @OnClose contract")
class SocketLifecycleAnnotationsContractTest {

    private static final List<Class<? extends Annotation>> EVENTS =
            List.of(OnOpen.class, OnClose.class);

    @Test
    @DisplayName("each is targeted only at METHOD")
    void isTargetedOnlyAtMethod() {
        for (Class<? extends Annotation> event : EVENTS) {
            Target target = event.getAnnotation(Target.class);

            assertThat(target).as("@Target on %s", event.getSimpleName()).isNotNull();
            assertThat(target.value())
                    .as("@Target value on %s", event.getSimpleName())
                    .containsExactly(ElementType.METHOD);
        }
    }

    @Test
    @DisplayName("each has CLASS retention")
    void hasClassRetention() {
        for (Class<? extends Annotation> event : EVENTS) {
            Retention retention = event.getAnnotation(Retention.class);

            assertThat(retention).as("@Retention on %s", event.getSimpleName()).isNotNull();
            assertThat(retention.value())
                    .as("@Retention value on %s", event.getSimpleName())
                    .isEqualTo(RetentionPolicy.CLASS);
        }
    }

    @Test
    @DisplayName("each carries no members (pure markers)")
    void carriesNoMembers() {
        for (Class<? extends Annotation> event : EVENTS) {
            assertThat(event.getDeclaredMethods())
                    .as("members on %s", event.getSimpleName())
                    .isEmpty();
        }
    }
}
