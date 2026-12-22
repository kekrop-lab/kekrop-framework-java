package org.kekrop.web.core.problem;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.tuple;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.web.KekropViolation;
import org.kekrop.web.core.json.KekropJson;

/**
 * The path-tracking collector driven by generated body validation.
 *
 * <p>Pins {@code WEB-CORE-VIOLATION-1}, {@code WEB-CORE-PROBLEM-20}, {@code WEB-CORE-PROBLEM-21},
 * {@code WEB-CORE-VIOLATION-2}, {@code WEB-CORE-VIOLATION-3}.
 *
 * <p>The union-discriminator method is expected as {@code unknownValue(List<String> allowed)}; the unknown-member
 * method as {@code unknownMember(String name)}.
 */
@DisplayName("BodyViolationCollector")
class BodyViolationCollectorTest {

    private static KekropViolation required(String path) {
        return KekropViolation.of("REQUIRED", path);
    }

    @Test
    @DisplayName("a fresh collector has no violations")
    void startsEmpty() {
        assertThat(new BodyViolationCollector().violations()).isEmpty();
    }

    @Test
    @DisplayName("a top-level member is recorded under its plain name")
    void topLevelMember() {
        BodyViolationCollector collector = new BodyViolationCollector();

        collector.enter("name");
        collector.required();
        collector.leave();

        assertThat(collector.violations()).containsExactly(required("name"));
    }

    @Test
    @DisplayName("a nested member is recorded as address.city")
    void nestedMember() {
        BodyViolationCollector collector = new BodyViolationCollector();

        collector.enter("address");
        collector.enter("city");
        collector.required();
        collector.leave();
        collector.leave();

        assertThat(collector.violations()).containsExactly(required("address.city"));
    }

    @Test
    @DisplayName("a list element is recorded with its index as a numeric segment: items.2.name")
    void indexedMember() {
        BodyViolationCollector collector = new BodyViolationCollector();

        collector.enter("items");
        collector.enterIndex(2);
        collector.enter("name");
        collector.required();
        collector.leave();
        collector.leave();
        collector.leave();

        assertThat(collector.violations()).containsExactly(required("items.2.name"));
    }

    @Test
    @DisplayName("every violation is reported in encounter order")
    void encounterOrder() {
        BodyViolationCollector collector = new BodyViolationCollector();

        collector.enter("name");
        collector.required();
        collector.leave();
        collector.enter("items");
        collector.enterIndex(0);
        collector.enter("name");
        collector.required();
        collector.leave();
        collector.leave();
        collector.enterIndex(1);
        collector.enter("name");
        collector.required();
        collector.leave();
        collector.leave();
        collector.leave();
        collector.enter("address");
        collector.enter("city");
        collector.required();
        collector.leave();
        collector.leave();

        assertThat(collector.violations())
                .containsExactly(
                        required("name"),
                        required("items.0.name"),
                        required("items.1.name"),
                        required("address.city"));
    }

    @Test
    @DisplayName(
            "each leave undoes exactly one enter, so a sibling does not inherit the previous path")
    void leaveUndoesOneEnter() {
        BodyViolationCollector collector = new BodyViolationCollector();

        collector.enter("address");
        collector.enter("city");
        collector.leave();
        collector.enter("zip");
        collector.required();
        collector.leave();
        collector.leave();

        assertThat(collector.violations()).containsExactly(required("address.zip"));
    }

    @Test
    @DisplayName(
            "the recorded violation has code REQUIRED from ParameterProblem and no in or allowed")
    void violationShape() {
        BodyViolationCollector collector = new BodyViolationCollector();

        collector.enter("name");
        collector.required();

        KekropViolation violation = collector.violations().getFirst();
        assertThat(violation.code()).isEqualTo(ParameterProblem.VIOLATION_CODE_REQUIRED);
        assertThat(violation.field()).isEqualTo("name");
        assertThat(violation.in()).isNull();
        assertThat(violation.allowed()).isNull();
    }

    @Test
    @DisplayName(
            "unknownValue at a nested path records UNKNOWN_VALUE with field and allowed in the given order, no in")
    void unknownValueAtNestedPath() {
        BodyViolationCollector collector = new BodyViolationCollector();

        collector.enter("change");
        collector.enter("item");
        collector.enter("kind");
        collector.unknownValue(List.of("existing", "new"));

        KekropViolation violation = collector.violations().getFirst();
        assertThat(violation.code()).isEqualTo(ParameterProblem.VIOLATION_CODE_UNKNOWN_VALUE);
        assertThat(violation.field()).isEqualTo("change.item.kind");
        assertThat(violation.allowed()).containsExactly("existing", "new");
        assertThat(violation.in()).isNull();
    }

    @Test
    @DisplayName("unknownValue at a list-index path records the numeric segment in field")
    void unknownValueAtListIndexPath() {
        BodyViolationCollector collector = new BodyViolationCollector();

        collector.enter("changes");
        collector.enterIndex(2);
        collector.enter("type");
        collector.unknownValue(List.of("strength", "name", "inventory.add"));

        KekropViolation violation = collector.violations().getFirst();
        assertThat(violation.code()).isEqualTo(ParameterProblem.VIOLATION_CODE_UNKNOWN_VALUE);
        assertThat(violation.field()).isEqualTo("changes.2.type");
        assertThat(violation.allowed()).containsExactly("strength", "name", "inventory.add");
        assertThat(violation.in()).isNull();
    }

    @Test
    @DisplayName("REQUIRED and UNKNOWN_VALUE violations keep encounter order in one list")
    void requiredAndUnknownValueKeepEncounterOrder() {
        BodyViolationCollector collector = new BodyViolationCollector();

        collector.enter("name");
        collector.required();
        collector.leave();
        collector.enter("changes");
        collector.enterIndex(0);
        collector.enter("type");
        collector.unknownValue(List.of("strength", "name"));
        collector.leave();
        collector.leave();
        collector.leave();
        collector.enter("owner");
        collector.required();
        collector.leave();

        assertThat(collector.violations())
                .extracting(KekropViolation::code, KekropViolation::field)
                .containsExactly(
                        tuple("REQUIRED", "name"),
                        tuple("UNKNOWN_VALUE", "changes.0.type"),
                        tuple("REQUIRED", "owner"));
    }

    @Test
    @DisplayName(
            "the serialised problem body shows code, field and allowed for UNKNOWN_VALUE and never in")
    void serialisedProblemShowsExactKeys() {
        BodyViolationCollector collector = new BodyViolationCollector();
        collector.enter("changes");
        collector.enterIndex(1);
        collector.enter("type");
        collector.unknownValue(List.of("strength", "name", "inventory.add"));
        collector.leave();
        collector.leave();
        collector.leave();
        collector.enter("owner");
        collector.required();

        String json =
                KekropJson.writeValueAsString(BodyProblem.invalidBody(collector.violations()));

        assertThat(json)
                .contains("\"code\":\"UNKNOWN_VALUE\"")
                .contains("\"field\":\"changes.1.type\"")
                .contains("\"allowed\":[\"strength\",\"name\",\"inventory.add\"]")
                .contains("{\"code\":\"REQUIRED\",\"field\":\"owner\"}")
                .doesNotContain("\"in\"");
    }

    @Test
    @DisplayName(
            "unknownMember at the root records UNKNOWN_MEMBER under the plain name, with no in and no allowed")
    void unknownMemberAtRoot() {
        BodyViolationCollector collector = new BodyViolationCollector();

        collector.unknownMember("nmae");

        KekropViolation violation = collector.violations().getFirst();
        assertThat(collector.violations()).hasSize(1);
        assertThat(violation.code()).isEqualTo(ParameterProblem.VIOLATION_CODE_UNKNOWN_MEMBER);
        assertThat(violation.field()).isEqualTo("nmae");
        assertThat(violation.in()).isNull();
        assertThat(violation.allowed()).isNull();
    }

    @Test
    @DisplayName("unknownMember after entering address records the field address.nmae")
    void unknownMemberAtNestedPath() {
        BodyViolationCollector collector = new BodyViolationCollector();

        collector.enter("address");
        collector.unknownMember("nmae");

        assertThat(collector.violations())
                .containsExactly(KekropViolation.of("UNKNOWN_MEMBER", "address.nmae"));
    }

    @Test
    @DisplayName("unknownMember at a list-index path records the numeric segment: items.2.nmae")
    void unknownMemberAtListIndexPath() {
        BodyViolationCollector collector = new BodyViolationCollector();

        collector.enter("items");
        collector.enterIndex(2);
        collector.unknownMember("nmae");

        assertThat(collector.violations())
                .containsExactly(KekropViolation.of("UNKNOWN_MEMBER", "items.2.nmae"));
    }

    @Test
    @DisplayName(
            "unknownMember does not change the path: the next sibling is recorded at the same level")
    void unknownMemberLeavesPathUnchanged() {
        BodyViolationCollector collector = new BodyViolationCollector();

        collector.enter("address");
        collector.unknownMember("a");
        collector.unknownMember("b");
        collector.leave();
        collector.unknownMember("c");

        assertThat(collector.violations())
                .extracting(KekropViolation::field)
                .containsExactly("address.a", "address.b", "c");
    }

    @Test
    @DisplayName("unknownMember records an empty name as sent, never refused")
    void unknownMemberEmptyNameIsRecorded() {
        BodyViolationCollector collector = new BodyViolationCollector();

        collector.unknownMember("");
        collector.enter("address");
        collector.unknownMember("");

        assertThat(collector.violations())
                .extracting(KekropViolation::code, KekropViolation::field)
                .containsExactly(tuple("UNKNOWN_MEMBER", ""), tuple("UNKNOWN_MEMBER", "address."));
    }

    @Test
    @DisplayName("unknownMember records a blank name as sent, never refused")
    void unknownMemberBlankNameIsRecorded() {
        BodyViolationCollector collector = new BodyViolationCollector();

        collector.enter("address");
        collector.unknownMember("  ");

        assertThat(collector.violations())
                .containsExactly(KekropViolation.of("UNKNOWN_MEMBER", "address.  "));
    }

    @Test
    @DisplayName("unknownMember records a dotted name as sent, never refused")
    void unknownMemberDottedNameIsRecorded() {
        BodyViolationCollector collector = new BodyViolationCollector();

        collector.unknownMember("a.b");
        collector.enter("address");
        collector.unknownMember("a.b");

        assertThat(collector.violations())
                .extracting(KekropViolation::field)
                .containsExactly("a.b", "address.a.b");
    }

    @Test
    @DisplayName(
            "REQUIRED, UNKNOWN_VALUE and UNKNOWN_MEMBER keep encounter order in one invalidBody result")
    void unknownMemberKeepsEncounterOrderWithOtherViolations() {
        BodyViolationCollector collector = new BodyViolationCollector();

        collector.enter("name");
        collector.required();
        collector.leave();
        collector.enter("address");
        collector.unknownMember("nmae");
        collector.leave();
        collector.enter("changes");
        collector.enterIndex(0);
        collector.enter("type");
        collector.unknownValue(List.of("strength", "name"));
        collector.leave();
        collector.leave();
        collector.leave();
        collector.unknownMember("extra");
        collector.enter("owner");
        collector.required();
        collector.leave();

        assertThat(BodyProblem.invalidBody(collector.violations()).errors())
                .extracting(KekropViolation::code, KekropViolation::field)
                .containsExactly(
                        tuple("REQUIRED", "name"),
                        tuple("UNKNOWN_MEMBER", "address.nmae"),
                        tuple("UNKNOWN_VALUE", "changes.0.type"),
                        tuple("UNKNOWN_MEMBER", "extra"),
                        tuple("REQUIRED", "owner"));
    }

    @Test
    @DisplayName("the serialised problem body shows exactly code and field for UNKNOWN_MEMBER")
    void unknownMemberSerialisedExactly() {
        BodyViolationCollector collector = new BodyViolationCollector();
        collector.enter("address");
        collector.unknownMember("nmae");

        String json =
                KekropJson.writeValueAsString(BodyProblem.invalidBody(collector.violations()));

        assertThat(json)
                .contains("{\"code\":\"UNKNOWN_MEMBER\",\"field\":\"address.nmae\"}")
                .doesNotContain("\"in\"")
                .doesNotContain("\"allowed\"");
    }

    @Test
    @DisplayName(
            "invalidValue at a nested path records INVALID_VALUE with field only, serialised exactly")
    void invalidValueAtNestedPath() {
        BodyViolationCollector collector = new BodyViolationCollector();

        collector.enter("abilityScores");
        collector.enter("strength");
        collector.invalidValue();

        KekropViolation violation = collector.violations().getFirst();
        assertThat(violation.code()).isEqualTo(ParameterProblem.VIOLATION_CODE_INVALID_VALUE);
        assertThat(violation.field()).isEqualTo("abilityScores.strength");
        assertThat(violation.in()).isNull();
        assertThat(violation.allowed()).isNull();
        assertThat(KekropJson.writeValueAsString(violation))
                .isEqualTo("{\"code\":\"INVALID_VALUE\",\"field\":\"abilityScores.strength\"}");
    }

    @Test
    @DisplayName("invalidValue at a list-index path records the numeric segment: items.2.qty")
    void invalidValueAtListIndexPath() {
        BodyViolationCollector collector = new BodyViolationCollector();

        collector.enter("items");
        collector.enterIndex(2);
        collector.enter("qty");
        collector.invalidValue();

        assertThat(collector.violations())
                .containsExactly(KekropViolation.of("INVALID_VALUE", "items.2.qty"));
    }

    @Test
    @DisplayName(
            "invalidValue on a list element itself, entered through enterIndex, is recorded: items.1")
    void invalidValueOnListElement() {
        BodyViolationCollector collector = new BodyViolationCollector();

        collector.enter("items");
        collector.enterIndex(1);
        collector.invalidValue();

        assertThat(collector.violations())
                .containsExactly(KekropViolation.of("INVALID_VALUE", "items.1"));
    }

    @Test
    @DisplayName("invalidValue at the root is refused")
    void invalidValueAtRootIsRefused() {
        assertThatIllegalStateException()
                .isThrownBy(() -> new BodyViolationCollector().invalidValue());
    }

    @Test
    @DisplayName("REQUIRED, INVALID_VALUE and UNKNOWN_VALUE keep encounter order in one list")
    void allThreeCodesKeepEncounterOrder() {
        BodyViolationCollector collector = new BodyViolationCollector();

        collector.enter("name");
        collector.required();
        collector.leave();
        collector.enter("age");
        collector.invalidValue();
        collector.leave();
        collector.enter("type");
        collector.unknownValue(List.of("a"));
        collector.leave();
        collector.enter("height");
        collector.invalidValue();

        assertThat(collector.violations())
                .extracting(KekropViolation::code, KekropViolation::field)
                .containsExactly(
                        tuple("REQUIRED", "name"),
                        tuple("INVALID_VALUE", "age"),
                        tuple("UNKNOWN_VALUE", "type"),
                        tuple("INVALID_VALUE", "height"));
    }

    @Test
    @DisplayName(
            "the serialised problem body shows code and field for INVALID_VALUE and never in or allowed")
    void serialisedInvalidValueShowsExactKeys() {
        BodyViolationCollector collector = new BodyViolationCollector();
        collector.enter("abilityScores");
        collector.enter("strength");
        collector.invalidValue();

        String json =
                KekropJson.writeValueAsString(BodyProblem.invalidBody(collector.violations()));

        assertThat(json)
                .contains("{\"code\":\"INVALID_VALUE\",\"field\":\"abilityScores.strength\"}")
                .doesNotContain("\"in\"")
                .doesNotContain("\"allowed\"");
    }

    @Test
    @DisplayName("unknownValue at the root is refused")
    void unknownValueAtRootIsRefused() {
        assertThatIllegalStateException()
                .isThrownBy(() -> new BodyViolationCollector().unknownValue(List.of("a")));
    }

    @Test
    @DisplayName("leave at the root is refused")
    void leaveAtRootIsRefused() {
        assertThatIllegalStateException().isThrownBy(() -> new BodyViolationCollector().leave());
    }

    @Test
    @DisplayName("required at the root is refused")
    void requiredAtRootIsRefused() {
        assertThatIllegalStateException().isThrownBy(() -> new BodyViolationCollector().required());
    }

    @Test
    @DisplayName("a negative index is refused")
    void negativeIndexIsRefused() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new BodyViolationCollector().enterIndex(-1));
    }

    @Test
    @DisplayName("an empty member name is refused")
    void emptyNameIsRefused() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new BodyViolationCollector().enter(""));
    }

    @Test
    @DisplayName("a blank member name is refused")
    void blankNameIsRefused() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new BodyViolationCollector().enter("  "));
    }

    @Test
    @DisplayName("a member name containing a dot is refused")
    void dottedNameIsRefused() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new BodyViolationCollector().enter("a.b"));
    }

    @Test
    @DisplayName("the collected violations feed the INVALID_BODY factory directly")
    void feedsTheFactory() {
        BodyViolationCollector collector = new BodyViolationCollector();
        collector.enter("name");
        collector.required();
        collector.leave();

        List<KekropViolation> violations = collector.violations();

        assertThat(BodyProblem.invalidBody(violations).errors())
                .containsExactlyElementsOf(violations);
    }
}
