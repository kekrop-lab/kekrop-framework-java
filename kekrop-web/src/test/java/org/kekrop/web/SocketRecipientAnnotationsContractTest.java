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
 * Bucket-A contract oracle shared by {@link ToSender @ToSender} and {@link ToAddress @ToAddress}:
 * both are bare method markers with the identical structural shape, differing only in which
 * connection(s) receive the sent value (each one's own javadoc) — the same
 * approach {@link HttpVerbAnnotationsContractTest} uses for the seven HTTP verb annotations.
 *
 * <p>Pins {@code WEB-SOCKET-4}.
 */
@DisplayName("@ToSender / @ToAddress contract")
class SocketRecipientAnnotationsContractTest {

    private static final List<Class<? extends Annotation>> RECIPIENTS =
            List.of(ToSender.class, ToAddress.class);

    @Test
    @DisplayName("each is targeted only at METHOD")
    void isTargetedOnlyAtMethod() {
        for (Class<? extends Annotation> recipient : RECIPIENTS) {
            Target target = recipient.getAnnotation(Target.class);

            assertThat(target).as("@Target on %s", recipient.getSimpleName()).isNotNull();
            assertThat(target.value())
                    .as("@Target value on %s", recipient.getSimpleName())
                    .containsExactly(ElementType.METHOD);
        }
    }

    @Test
    @DisplayName("each has CLASS retention")
    void hasClassRetention() {
        for (Class<? extends Annotation> recipient : RECIPIENTS) {
            Retention retention = recipient.getAnnotation(Retention.class);

            assertThat(retention).as("@Retention on %s", recipient.getSimpleName()).isNotNull();
            assertThat(retention.value())
                    .as("@Retention value on %s", recipient.getSimpleName())
                    .isEqualTo(RetentionPolicy.CLASS);
        }
    }

    @Test
    @DisplayName("each carries no members (pure markers)")
    void carriesNoMembers() {
        for (Class<? extends Annotation> recipient : RECIPIENTS) {
            assertThat(recipient.getDeclaredMethods())
                    .as("members on %s", recipient.getSimpleName())
                    .isEmpty();
        }
    }

    @Test
    @DisplayName(
            "only @Socket carries @KekropTrigger: no event or recipient annotation of the socket half does")
    void onlySocketIsATrigger() {
        assertThat(
                        ClassFileAnnotations.find(
                                ClassFileAnnotations.onType(Socket.class),
                                org.kekrop.api.KekropTrigger.class))
                .as("control: @Socket")
                .isNotNull();
        for (Class<? extends Annotation> annotation :
                List.of(
                        OnOpen.class,
                        OnMessage.class,
                        OnClose.class,
                        ToSender.class,
                        ToAddress.class)) {
            assertThat(
                            ClassFileAnnotations.find(
                                    ClassFileAnnotations.onType(annotation),
                                    org.kekrop.api.KekropTrigger.class))
                    .as("@KekropTrigger on %s", annotation.getSimpleName())
                    .isNull();
        }
    }
}
