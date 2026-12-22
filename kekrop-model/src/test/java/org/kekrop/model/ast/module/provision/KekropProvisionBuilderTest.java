package org.kekrop.model.ast.module.provision;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;

@DisplayName("KekropProvisionBuilder Tests")
class KekropProvisionBuilderTest {

    @Test
    @DisplayName("Should build a provision with implementations")
    void shouldBuildWithImplementations() throws KekropStructureException {
        KekropProvision provision =
                new KekropProvisionBuilder()
                        .withServiceName("com.example.Service")
                        .withImplementation("com.example.ServiceImpl")
                        .build();

        assertThat(provision.getServiceName()).isEqualTo("com.example.Service");
    }

    @Test
    @DisplayName("Should throw when the service name is missing")
    void shouldRejectMissingServiceName() {
        assertThatThrownBy(() -> new KekropProvisionBuilder().build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("serviceName must not be null");
    }
}
