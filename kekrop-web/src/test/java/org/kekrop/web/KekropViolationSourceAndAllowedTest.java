package org.kekrop.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The optional {@code in}/{@code allowed} components of {@link KekropViolation} and the
 * {@link ParameterSource} value behind {@code in}.
 *
 * <p>Pins {@code WEB-ERROR-15}, {@code WEB-ERROR-19}.
 */
@DisplayName("KekropViolation in/allowed")
class KekropViolationSourceAndAllowedTest {

    @Test
    @DisplayName("the one- and two-argument forms carry neither in nor allowed")
    void legacyFormsCarryNeither() {
        assertThat(KekropViolation.of("X").in()).isNull();
        assertThat(KekropViolation.of("X").allowed()).isNull();
        assertThat(KekropViolation.of("X", "f").in()).isNull();
        assertThat(KekropViolation.of("X", "f").allowed()).isNull();
        assertThat(new KekropViolation("X", "f"))
                .isEqualTo(new KekropViolation("X", "f", null, null));
    }

    @Test
    @DisplayName("of(code, field, in) sets the source and no allowed values")
    void ofWithSource() {
        KekropViolation violation = KekropViolation.of("REQUIRED", "status", ParameterSource.QUERY);

        assertThat(violation.in()).isEqualTo(ParameterSource.QUERY);
        assertThat(violation.allowed()).isNull();
    }

    @Test
    @DisplayName("of(code, field, in, allowed) sets both, allowed in the given order")
    void ofWithSourceAndAllowed() {
        KekropViolation violation =
                KekropViolation.of(
                        "UNKNOWN_VALUE",
                        "status",
                        ParameterSource.HEADER,
                        List.of("ACTIVE", "BLOCKED"));

        assertThat(violation.in()).isEqualTo(ParameterSource.HEADER);
        assertThat(violation.allowed()).containsExactly("ACTIVE", "BLOCKED");
    }

    @Test
    @DisplayName("allowed is defensively copied and immutable")
    void allowedIsDefensivelyCopied() {
        List<String> source = new ArrayList<>(List.of("A", "B"));
        KekropViolation violation =
                KekropViolation.of("UNKNOWN_VALUE", "f", ParameterSource.COOKIE, source);

        source.add("C");

        assertThat(violation.allowed()).containsExactly("A", "B");
        assertThat(violation.allowed()).isUnmodifiable();
    }

    @Test
    @DisplayName("allowed rejects a null entry")
    void allowedRejectsNullEntry() {
        List<String> withNull = new ArrayList<>();
        withNull.add(null);

        assertThatThrownBy(() ->
                        KekropViolation.of("UNKNOWN_VALUE", "f", ParameterSource.QUERY, withNull))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("the UPPER_SNAKE code rule still applies to the extended forms")
    void codeRuleStillApplies() {
        assertThatIllegalArgumentException()
                .isThrownBy(
                        () -> KekropViolation.of("unknown", "f", ParameterSource.QUERY, List.of()));
    }

    @Test
    @DisplayName("ParameterSource wire names are lowercase and round-trip")
    void wireNamesRoundTrip() {
        assertThat(ParameterSource.QUERY.wireName()).isEqualTo("query");
        assertThat(ParameterSource.HEADER.wireName()).isEqualTo("header");
        assertThat(ParameterSource.COOKIE.wireName()).isEqualTo("cookie");
        for (ParameterSource source : ParameterSource.values()) {
            assertThat(ParameterSource.fromWireName(source.wireName())).isEqualTo(source);
        }
        assertThat(ParameterSource.fromWireName("path")).isNull();
        assertThat(ParameterSource.fromWireName("QUERY")).isNull();
    }

    @Test
    @DisplayName("ParameterSource has exactly QUERY, HEADER and COOKIE")
    void parameterSourceHasExactlyThreeConstants() {
        assertThat(ParameterSource.values())
                .containsExactly(
                        ParameterSource.QUERY, ParameterSource.HEADER, ParameterSource.COOKIE);
    }

    @Test
    @DisplayName(
            "the four-argument form accepts a null field, a null source and a null allowed list")
    void optionalComponentsMayBeNull() {
        KekropViolation violation = KekropViolation.of("REQUIRED", null, null, null);

        assertThat(violation.field()).isNull();
        assertThat(violation.in()).isNull();
        assertThat(violation.allowed()).isNull();
    }
}
