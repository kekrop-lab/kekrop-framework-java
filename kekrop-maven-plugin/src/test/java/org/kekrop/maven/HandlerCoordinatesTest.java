package org.kekrop.maven;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/**
 * Pins the invariants of {@link HandlerCoordinates}.
 *
 * <p>The record's component Javadoc declares all three components "never {@code null} or blank", and the
 * canonical constructor of a <b>public</b> record is itself public: it is reachable without going through
 * {@link HandlerCoordinates#parse(String)}, which is why the guard belongs on the <b>type</b> and not on
 * the caller. {@code parse(...)} remains the descriptor-value path, reporting a blank segment as a
 * {@link HandlerDescriptorException}. These tests pin the invariant so the documented contract and the
 * behavior cannot drift apart.
 *
 * <p>What is pinned here:
 * <ul>
 *   <li>the compact constructor rejects a blank (empty or whitespace-only) component with
 *       {@link IllegalArgumentException}, and a {@code null} one with {@link NullPointerException} — null and
 *       blank are distinct conditions and keep distinct exception types;</li>
 *   <li>the guard does not over-reach: a fully valid GAV still constructs and exposes its components
 *       verbatim;</li>
 *   <li>{@link HandlerCoordinates#parse(String)} reports a malformed or blank segment as a
 *       {@link HandlerDescriptorException} (a broken descriptor — a data condition), never as the
 *       constructor's {@link IllegalArgumentException} (a programming error in an argument check), and
 *       strips each accepted segment before constructing.</li>
 * </ul>
 */
class HandlerCoordinatesTest {

    private static final String VALID_GROUP_ID = "org.kekrop";
    private static final String VALID_ARTIFACT_ID = "kekrop-a-handler";
    private static final String VALID_VERSION = "1.0";

    // --- The canonical constructor rejects a blank component ---

    @Test
    void canonicalConstructorRejectsAnEmptyGroupId() {
        assertThatThrownBy(() -> new HandlerCoordinates("", VALID_ARTIFACT_ID, VALID_VERSION))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("groupId");
    }

    @Test
    void canonicalConstructorRejectsAWhitespaceOnlyGroupId() {
        assertThatThrownBy(() -> new HandlerCoordinates(" ", VALID_ARTIFACT_ID, VALID_VERSION))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("groupId");
    }

    @Test
    void canonicalConstructorRejectsAnEmptyArtifactId() {
        assertThatThrownBy(() -> new HandlerCoordinates(VALID_GROUP_ID, "", VALID_VERSION))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("artifactId");
    }

    @Test
    void canonicalConstructorRejectsAWhitespaceOnlyArtifactId() {
        assertThatThrownBy(() -> new HandlerCoordinates(VALID_GROUP_ID, " ", VALID_VERSION))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("artifactId");
    }

    @Test
    void canonicalConstructorRejectsAnEmptyVersion() {
        assertThatThrownBy(() -> new HandlerCoordinates(VALID_GROUP_ID, VALID_ARTIFACT_ID, ""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("version");
    }

    @Test
    void canonicalConstructorRejectsAWhitespaceOnlyVersion() {
        assertThatThrownBy(() -> new HandlerCoordinates(VALID_GROUP_ID, VALID_ARTIFACT_ID, " "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("version");
    }

    // --- The guard must not over-reach: a fully valid GAV still constructs ---

    @Test
    void canonicalConstructorAcceptsNonBlankComponentsAndExposesThemVerbatim() {
        HandlerCoordinates coordinates =
                new HandlerCoordinates(VALID_GROUP_ID, VALID_ARTIFACT_ID, VALID_VERSION);

        assertThat(coordinates.groupId()).isEqualTo(VALID_GROUP_ID);
        assertThat(coordinates.artifactId()).isEqualTo(VALID_ARTIFACT_ID);
        assertThat(coordinates.version()).isEqualTo(VALID_VERSION);
    }

    // --- Existing null-rejection: unchanged by the non-blank guard ---

    // Deliberately passing null to a @NotNull parameter to verify the constructor's null-rejection
    // guard.
    @SuppressWarnings("DataFlowIssue")
    @Test
    void canonicalConstructorRejectsANullGroupId() {
        assertThatThrownBy(() -> new HandlerCoordinates(null, VALID_ARTIFACT_ID, VALID_VERSION))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("groupId");
    }

    // Deliberately passing null to a @NotNull parameter to verify the constructor's null-rejection
    // guard.
    @SuppressWarnings("DataFlowIssue")
    @Test
    void canonicalConstructorRejectsANullArtifactId() {
        assertThatThrownBy(() -> new HandlerCoordinates(VALID_GROUP_ID, null, VALID_VERSION))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("artifactId");
    }

    // Deliberately passing null to a @NotNull parameter to verify the constructor's null-rejection
    // guard.
    @SuppressWarnings("DataFlowIssue")
    @Test
    void canonicalConstructorRejectsANullVersion() {
        assertThatThrownBy(() -> new HandlerCoordinates(VALID_GROUP_ID, VALID_ARTIFACT_ID, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("version");
    }

    // --- parse(String): the happy path splits and strips ---

    @Test
    void parseAcceptsAWellFormedGav() {
        assertThatCode(() -> HandlerCoordinates.parse("org.kekrop:kekrop-a-handler:1.0"))
                .doesNotThrowAnyException();
    }

    // Pins MAVEN-PLUGIN-DISCOVERY-5
    @Test
    void parseSplitsTheGavIntoItsThreeComponents() {
        HandlerCoordinates coordinates =
                HandlerCoordinates.parse("org.kekrop:kekrop-a-handler:1.0");

        assertThat(coordinates.groupId()).isEqualTo("org.kekrop");
        assertThat(coordinates.artifactId()).isEqualTo("kekrop-a-handler");
        assertThat(coordinates.version()).isEqualTo("1.0");
    }

    // Pins MAVEN-PLUGIN-DISCOVERY-5
    @Test
    void parseStripsSurroundingWhitespaceFromEachSegment() {
        // Each segment carries leading/trailing whitespace but is non-blank, so it survives the
        // blank
        // check and reaches the strip: the record MUST expose the bare values, never the padded
        // ones.
        HandlerCoordinates coordinates =
                HandlerCoordinates.parse("  org.kekrop : kekrop-a-handler \t: \n1.0  ");

        assertThat(coordinates.groupId()).isEqualTo(VALID_GROUP_ID);
        assertThat(coordinates.artifactId()).isEqualTo(VALID_ARTIFACT_ID);
        assertThat(coordinates.version()).isEqualTo(VALID_VERSION);
    }

    // --- Existing parse(String) fail-fast: unchanged by the non-blank guard ---

    // Pins MAVEN-PLUGIN-DISCOVERY-5
    @Test
    void parseRejectsAnEmptySegmentAsABrokenDescriptorNotAsAnArgumentError() {
        assertThatThrownBy(() -> HandlerCoordinates.parse("org.kekrop::1.0"))
                .isInstanceOf(HandlerDescriptorException.class)
                .hasMessageContaining("blank segment");
    }

    // Pins MAVEN-PLUGIN-DISCOVERY-5
    @Test
    void parseRejectsAWhitespaceOnlySegmentAsABrokenDescriptorNotAsAnArgumentError() {
        assertThatThrownBy(() -> HandlerCoordinates.parse("org.kekrop: :1.0"))
                .isInstanceOf(HandlerDescriptorException.class)
                .hasMessageContaining("blank segment");
    }

    // Pins MAVEN-PLUGIN-DISCOVERY-5
    @Test
    void parseRejectsATrailingEmptySegment() {
        assertThatThrownBy(() -> HandlerCoordinates.parse("org.kekrop:kekrop-a-handler:"))
                .isInstanceOf(HandlerDescriptorException.class)
                .hasMessageContaining("blank segment");
    }

    // Pins MAVEN-PLUGIN-DISCOVERY-5
    @Test
    void parseRejectsAGavWithTooManySegments() {
        assertThatThrownBy(() -> HandlerCoordinates.parse("org.kekrop:kekrop-a-handler:1.0:extra"))
                .isInstanceOf(HandlerDescriptorException.class)
                .hasMessageContaining("expected exactly three");
    }

    // Pins MAVEN-PLUGIN-DISCOVERY-5
    @Test
    void parseRejectsAGavWithTooFewSegments() {
        assertThatThrownBy(() -> HandlerCoordinates.parse("org.kekrop:kekrop-a-handler"))
                .isInstanceOf(HandlerDescriptorException.class)
                .hasMessageContaining("expected exactly three");
    }

    // Deliberately passing null to a @NotNull parameter to verify parse's null-rejection guard.
    @SuppressWarnings("DataFlowIssue")
    // Pins MAVEN-PLUGIN-DISCOVERY-5
    @Test
    void parseRejectsANullGav() {
        assertThatThrownBy(() -> HandlerCoordinates.parse(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("gav");
    }
}
