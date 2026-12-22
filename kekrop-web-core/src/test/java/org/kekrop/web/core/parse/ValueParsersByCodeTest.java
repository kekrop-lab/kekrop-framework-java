package org.kekrop.web.core.parse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The by-code enum parsers: the raw text is matched exactly against the codes the generated code passes
 * in declaration order; a miss lists those codes; a code array that does not fit the enum is a
 * programming error.
 *
 * <p>Pins {@code WEB-CORE-PARSE-5}, {@code WEB-CORE-PARSE-10}, {@code WEB-CORE-PARSE-11}.
 */
@DisplayName("ValueParsers by-code enum parsing")
class ValueParsersByCodeTest {

    /** Stands for an enum whose constants carry {@code @Code("sleightOfHand")}, {@code @Code("skill.athletics")} and none. */
    enum Skill {
        SLEIGHT_OF_HAND,
        ATHLETICS,
        ARCANA
    }

    private static final String[] CODES = {"sleightOfHand", "skill.athletics", "ARCANA"};

    @Test
    @DisplayName("each code and the unannotated name yield their constant")
    void acceptsCodesAndUnannotatedName() {
        assertThat(ValueParsers.parseEnumByCode("skill", "sleightOfHand", Skill.class, CODES))
                .isEqualTo(Skill.SLEIGHT_OF_HAND);
        assertThat(ValueParsers.parseEnumByCode("skill", "skill.athletics", Skill.class, CODES))
                .isEqualTo(Skill.ATHLETICS);
        assertThat(ValueParsers.parseEnumByCode("skill", "ARCANA", Skill.class, CODES))
                .isEqualTo(Skill.ARCANA);
    }

    @Test
    @DisplayName(
            "the Java name of a coded constant is UNKNOWN_VALUE with the codes in declaration order")
    void javaNameOfCodedConstantIsRefused() {
        assertThatThrownBy(() ->
                        ValueParsers.parseEnumByCode(
                                "skill", "SLEIGHT_OF_HAND", Skill.class, CODES))
                .isInstanceOfSatisfying(
                        KekropValueParseException.class,
                        e -> {
                            assertThat(e.reason())
                                    .isEqualTo(KekropValueParseException.Reason.UNKNOWN_VALUE);
                            assertThat(e.allowedValues())
                                    .containsExactly("sleightOfHand", "skill.athletics", "ARCANA");
                            assertThat(e.parameterName()).isEqualTo("skill");
                        });
    }

    @Test
    @DisplayName("an unknown and a wrong-case value are UNKNOWN_VALUE with the codes")
    void unknownAndWrongCaseAreRefused() {
        for (String raw : List.of("nope", "SleightOfHand", "")) {
            assertThatThrownBy(() -> ValueParsers.parseEnumByCode("skill", raw, Skill.class, CODES))
                    .isInstanceOfSatisfying(
                            KekropValueParseException.class,
                            e -> {
                                assertThat(e.reason())
                                        .isEqualTo(KekropValueParseException.Reason.UNKNOWN_VALUE);
                                assertThat(e.allowedValues()).containsExactly(CODES);
                            });
        }
    }

    @Test
    @DisplayName("the list variant parses every entry by code, in order")
    void listParsesEveryEntry() {
        List<Skill> parsed =
                ValueParsers.parseEnumListByCode(
                        "skills",
                        List.of("skill.athletics", "ARCANA", "sleightOfHand"),
                        Skill.class,
                        CODES);

        assertThat(parsed).containsExactly(Skill.ATHLETICS, Skill.ARCANA, Skill.SLEIGHT_OF_HAND);
    }

    @Test
    @DisplayName("the list variant refuses the first bad entry with the codes")
    void listRefusesFirstBadEntry() {
        assertThatThrownBy(() ->
                        ValueParsers.parseEnumListByCode(
                                "skills",
                                List.of("sleightOfHand", "SLEIGHT_OF_HAND", "nope"),
                                Skill.class,
                                CODES))
                .isInstanceOfSatisfying(
                        KekropValueParseException.class,
                        e -> {
                            assertThat(e.reason())
                                    .isEqualTo(KekropValueParseException.Reason.UNKNOWN_VALUE);
                            assertThat(e.allowedValues()).containsExactly(CODES);
                            assertThat(e.parameterName()).isEqualTo("skills");
                        });
    }

    @Test
    @DisplayName(
            "a code array of the wrong size is an IllegalArgumentException, not a parse failure")
    void wrongSizeCodesAreRefused() {
        String[] tooShort = {"sleightOfHand", "skill.athletics"};
        String[] tooLong = {"sleightOfHand", "skill.athletics", "ARCANA", "extra"};

        assertThatThrownBy(() ->
                        ValueParsers.parseEnumByCode("skill", "ARCANA", Skill.class, tooShort))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(
                        () -> ValueParsers.parseEnumByCode("skill", "ARCANA", Skill.class, tooLong))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() ->
                        ValueParsers.parseEnumListByCode(
                                "skills", List.of("ARCANA"), Skill.class, tooShort))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() ->
                        ValueParsers.parseEnumListByCode(
                                "skills", List.of("ARCANA"), Skill.class, tooLong))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("a code array containing null is an IllegalArgumentException, not a parse failure")
    void nullContainingCodesAreRefused() {
        String[] withNull = {"sleightOfHand", null, "ARCANA"};

        assertThatThrownBy(() ->
                        ValueParsers.parseEnumByCode("skill", "ARCANA", Skill.class, withNull))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() ->
                        ValueParsers.parseEnumListByCode(
                                "skills", List.of("ARCANA"), Skill.class, withNull))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("the name-based parseEnum stays unchanged")
    void nameBasedParseEnumUnchanged() {
        assertThat(ValueParsers.parseEnum("skill", "SLEIGHT_OF_HAND", Skill.class))
                .isEqualTo(Skill.SLEIGHT_OF_HAND);
        assertThatThrownBy(() -> ValueParsers.parseEnum("skill", "sleightOfHand", Skill.class))
                .isInstanceOfSatisfying(
                        KekropValueParseException.class,
                        e ->
                                assertThat(e.allowedValues())
                                        .containsExactly("SLEIGHT_OF_HAND", "ATHLETICS", "ARCANA"));
    }
}
