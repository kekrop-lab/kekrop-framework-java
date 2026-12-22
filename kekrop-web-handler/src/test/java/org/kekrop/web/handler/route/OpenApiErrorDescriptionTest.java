package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.problem.ProblemDetails;

/**
 * The generator keeps its own status table (kekrop-web-core is only a test dependency of this module,
 * by design), so agreement with the runtime problem title is enforced here.
 */
class OpenApiErrorDescriptionTest {

    @Test
    @DisplayName(
            "WEB-HANDLER-OPENAPI-10: the error response description equals ProblemDetails.titleFor for every "
                    + "status from 100 to 599")
    void errorDescriptionEqualsProblemTitleForEveryStatus() {
        for (int status = 100; status <= 599; status++) {
            assertThat(OpenApiFragmentGenerator.errorDescription(status))
                    .as("description of status %d", status)
                    .isEqualTo(ProblemDetails.titleFor(status));
        }
    }
}
