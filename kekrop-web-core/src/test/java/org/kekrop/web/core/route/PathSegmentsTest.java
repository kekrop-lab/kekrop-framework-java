package org.kekrop.web.core.route;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Pins {@code WEB-CORE-ROUTE-2}.
 */
class PathSegmentsTest {

    @Test
    void normalizesRootPathToNoSegments() {
        assertThat(PathSegments.normalize("")).isEmpty();
        assertThat(PathSegments.normalize("/")).isEmpty();
    }

    @Test
    void leadingSlashIsOptional() {
        assertThat(PathSegments.normalize("user/1")).isEqualTo(List.of("user", "1"));
        assertThat(PathSegments.normalize("/user/1")).isEqualTo(List.of("user", "1"));
    }

    @Test
    void trailingSlashIsNotSignificant() {
        assertThat(PathSegments.normalize("/user/1")).isEqualTo(PathSegments.normalize("/user/1/"));
    }

    @Test
    void doubledSlashesAreCollapsed() {
        assertThat(PathSegments.normalize("/user//1")).isEqualTo(List.of("user", "1"));
        assertThat(PathSegments.normalize("//user///1//")).isEqualTo(List.of("user", "1"));
    }

    @Test
    void pathsStayCaseSensitive() {
        assertThat(PathSegments.normalize("/User/1")).isEqualTo(List.of("User", "1"));
        assertThat(PathSegments.normalize("/User/1"))
                .isNotEqualTo(PathSegments.normalize("/user/1"));
    }

    @Test
    void aWholeSegmentBracedNonEmptyNameIsATemplate() {
        assertThat(PathSegments.isTemplate("{id}")).isTrue();
        assertThat(PathSegments.isTemplate("{name}")).isTrue();
    }

    @Test
    void templateNameIsTheTextBetweenTheBraces() {
        assertThat(PathSegments.templateName("{id}")).isEqualTo("id");
        assertThat(PathSegments.templateName("{userName}")).isEqualTo("userName");
    }

    @Test
    void anythingElseIsNotATemplate() {
        assertThat(PathSegments.isTemplate("id")).isFalse();
        assertThat(PathSegments.isTemplate("{}")).isFalse();
        assertThat(PathSegments.isTemplate("{id")).isFalse();
        assertThat(PathSegments.isTemplate("id}")).isFalse();
        assertThat(PathSegments.isTemplate("us{er}")).isFalse();
    }

    @Test
    void aTemplateIsAtLeastThreeCharactersAndThereIsNoWildcardOrPattern() {
        assertThat(PathSegments.isTemplate("{a}")).isTrue();
        assertThat(PathSegments.templateName("{a}")).isEqualTo("a");
        assertThat(PathSegments.isTemplate("{}")).isFalse();
        assertThat(PathSegments.isTemplate("*")).isFalse();
        assertThat(PathSegments.isTemplate("{id}x")).isFalse();
        assertThat(PathSegments.isTemplate("{[0-9]+}")).isTrue();
    }
}
