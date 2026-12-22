package org.kekrop.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Bucket-A contract oracle for {@code @ClientIp}.
 *
 * <p>Pins {@code WEB-CLIENTIP-1}.
 */
@DisplayName("@ClientIp contract")
class ClientIpContractTest {

    @Test
    @DisplayName("is targeted only at PARAMETER")
    void isTargetedOnlyAtParameter() {
        Target target = ClientIp.class.getAnnotation(Target.class);

        assertThat(target).isNotNull();
        assertThat(target.value()).containsExactly(ElementType.PARAMETER);
    }

    @Test
    @DisplayName("has CLASS retention")
    void hasClassRetention() {
        Retention retention = ClientIp.class.getAnnotation(Retention.class);

        assertThat(retention).isNotNull();
        assertThat(retention.value()).isEqualTo(RetentionPolicy.CLASS);
    }

    @Test
    @DisplayName("declares no members (no configuration, per its own javadoc)")
    void declaresNoMembers() {
        assertThat(ClientIp.class.getDeclaredMethods()).isEmpty();
    }
}
