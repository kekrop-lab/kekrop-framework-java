package org.kekrop.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Bucket-A contract oracle for {@link KekropViolation} — the one violation type of the framework.
 *
 * <p>Pins {@code WEB-ERROR-14}.
 */
@DisplayName("KekropViolation contract")
class KekropViolationContractTest {

    @Test
    @DisplayName("accepts a well-formed UPPER_SNAKE code with a null field")
    void acceptsNullField() {
        KekropViolation violation = new KekropViolation("TOO_SHORT", null);

        assertThat(violation.code()).isEqualTo("TOO_SHORT");
        assertThat(violation.field()).isNull();
    }

    @Test
    @DisplayName("accepts a well-formed UPPER_SNAKE code with a dot-path field")
    void acceptsDotPathField() {
        KekropViolation violation = new KekropViolation("REQUIRED", "address.city");

        assertThat(violation.code()).isEqualTo("REQUIRED");
        assertThat(violation.field()).isEqualTo("address.city");
    }

    @Test
    @DisplayName("of(code) creates a violation with no attributable field")
    void ofSingleArgHasNullField() {
        assertThat(KekropViolation.of("COMMON").field()).isNull();
    }

    @Test
    @DisplayName("rejects a null code")
    @SuppressWarnings("DataFlowIssue")
    void rejectsNullCode() {
        assertThatNullPointerException().isThrownBy(() -> new KekropViolation(null, null));
    }

    @Test
    @DisplayName("rejects a blank code")
    void rejectsBlankCode() {
        assertThatIllegalArgumentException().isThrownBy(() -> new KekropViolation("", null));
    }

    @Test
    @DisplayName("rejects a malformed (non-UPPER_SNAKE) code")
    void rejectsMalformedCode() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new KekropViolation("tooShort", null));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new KekropViolation("TOO-SHORT", null));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new KekropViolation("1_TOO_SHORT", null));
    }

    @Test
    @DisplayName("is a record of code, field, in and allowed, and CODE_PATTERN is [A-Z][A-Z0-9_]*")
    void isARecordWithTheFourComponentsAndTheDocumentedPattern() {
        assertThat(KekropViolation.class.isRecord()).isTrue();
        assertThat(KekropViolation.class.getRecordComponents())
                .extracting(java.lang.reflect.RecordComponent::getName)
                .containsExactly("code", "field", "in", "allowed");
        assertThat(KekropViolation.CODE_PATTERN.pattern()).isEqualTo("[A-Z][A-Z0-9_]*");
    }

    @Test
    @DisplayName(
            "rejects a lower-case, hyphenated, blank or digit-leading code but accepts digits and underscores inside")
    void patternBoundaries() {
        assertThat(new KekropViolation("A", null).code()).isEqualTo("A");
        assertThat(new KekropViolation("A1_B2", null).code()).isEqualTo("A1_B2");
        assertThatIllegalArgumentException().isThrownBy(() -> new KekropViolation("_A", null));
        assertThatIllegalArgumentException().isThrownBy(() -> new KekropViolation(" ", null));
        assertThatIllegalArgumentException().isThrownBy(() -> new KekropViolation("A B", null));
    }
}
