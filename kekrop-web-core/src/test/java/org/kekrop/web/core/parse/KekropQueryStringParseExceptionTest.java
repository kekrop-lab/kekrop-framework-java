package org.kekrop.web.core.parse;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.kekrop.web.KekropBadRequestException;

class KekropQueryStringParseExceptionTest {

    @Test
    void carriesTheFixedDetailAndTheCause() {
        IllegalStateException cause = new IllegalStateException("Bad query");

        KekropQueryStringParseException exception = new KekropQueryStringParseException(cause);

        assertThat(exception)
                .isInstanceOf(KekropBadRequestException.class)
                .hasCause(cause)
                .hasMessage("The query string is not validly percent-encoded.");
    }
}
