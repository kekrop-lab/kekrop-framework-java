package org.kekrop.web.core.problem;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.kekrop.web.KekropViolation;
import org.kekrop.web.PageQuery;
import org.kekrop.web.ParameterSource;
import org.kekrop.web.core.parse.KekropValueParseException;

/**
 * Oracle for {@link PageQueryValidator}: {@code page >= 0} and {@code 1 <= size <= maxSize}, every
 * violated rule reported at once, through the one bound-value
 * contract — {@code INVALID_PARAMETER}, {@code in: query}.
 *
 * <p>Pins {@code WEB-CORE-PROBLEM-14}, {@code WEB-CORE-PROBLEM-15}.
 */
class PageQueryValidatorTest {

    private static final int MAX_SIZE = 100;

    private static KekropViolation outOfRange(String field) {
        return KekropViolation.of(
                PageQueryValidator.VIOLATION_CODE_OUT_OF_RANGE, field, ParameterSource.QUERY);
    }

    @Test
    void acceptsTheDefaultPageAndSize() {
        assertThat(PageQueryValidator.validate(0, 25, MAX_SIZE)).isNull();
    }

    @Test
    void acceptsSizeAtTheConfiguredMaximum() {
        assertThat(PageQueryValidator.validate(0, MAX_SIZE, MAX_SIZE)).isNull();
    }

    @Test
    void rejectsANegativePage() {
        ProblemDetails problem = PageQueryValidator.validate(-1, 25, MAX_SIZE);

        assertThat(problem).isNotNull();
        assertThat(problem.status()).isEqualTo(422);
        assertThat(problem.code()).isEqualTo(ParameterProblem.CODE_INVALID_PARAMETER);
        assertThat(problem.errors()).containsExactly(outOfRange("page"));
    }

    @Test
    void rejectsAZeroSize() {
        ProblemDetails problem = PageQueryValidator.validate(0, 0, MAX_SIZE);

        assertThat(problem).isNotNull();
        assertThat(problem.errors()).containsExactly(outOfRange("size"));
    }

    @Test
    void rejectsASizeAboveTheConfiguredMaximum() {
        ProblemDetails problem = PageQueryValidator.validate(0, MAX_SIZE + 1, MAX_SIZE);

        assertThat(problem).isNotNull();
        assertThat(problem.errors()).containsExactly(outOfRange("size"));
    }

    @Test
    void reportsBothViolationsTogetherWhenBothAreOutOfRange() {
        ProblemDetails problem = PageQueryValidator.validate(-1, -5, MAX_SIZE);

        assertThat(problem).isNotNull();
        assertThat(problem.errors())
                .containsExactlyInAnyOrder(outOfRange("page"), outOfRange("size"));
    }

    /** A bound {@code PageQuery} standing in for a generated one: fixed values, or a parse failure. */
    private static final class FixedPageQuery implements PageQuery {

        private final Integer page;
        private final Integer size;

        FixedPageQuery(Integer page, Integer size) {
            this.page = page;
            this.size = size;
        }

        @Override
        public int page() {
            if (page == null) {
                throw new KekropValueParseException("page", "int", "abc");
            }
            return page;
        }

        @Override
        public int size() {
            if (size == null) {
                throw new KekropValueParseException("size", "int", "abc");
            }
            return size;
        }
    }

    @Test
    void collectViolationsAppendsToTheSharedListWithoutReplacingEarlierEntries() {
        List<KekropViolation> shared = new ArrayList<>();
        KekropViolation earlier =
                KekropViolation.of("UNKNOWN_VALUE", "status", ParameterSource.QUERY);
        shared.add(earlier);

        PageQueryValidator.collectViolations(new FixedPageQuery(0, MAX_SIZE + 1), MAX_SIZE, shared);

        assertThat(shared).containsExactly(earlier, outOfRange("size"));
    }

    @Test
    void collectViolationsAppendsNothingForAValidQuery() {
        List<KekropViolation> shared = new ArrayList<>();

        PageQueryValidator.collectViolations(new FixedPageQuery(0, 25), MAX_SIZE, shared);

        assertThat(shared).isEmpty();
    }

    @Test
    void collectViolationsSkipsAMemberThatDidNotParseButStillChecksTheOther() {
        List<KekropViolation> shared = new ArrayList<>();

        PageQueryValidator.collectViolations(new FixedPageQuery(null, 0), MAX_SIZE, shared);

        assertThat(shared).containsExactly(outOfRange("size"));
    }

    @Test
    void bothOutOfRangeFieldsAreReportedPageFirstThenSize() {
        ProblemDetails problem = PageQueryValidator.validate(-1, 0, MAX_SIZE);

        assertThat(problem).isNotNull();
        assertThat(problem.errors()).containsExactly(outOfRange("page"), outOfRange("size"));
    }

    @Test
    void theBoundariesPageZeroSizeOneAndSizeMaxAreValid() {
        assertThat(PageQueryValidator.validate(0, 1, MAX_SIZE)).isNull();
        assertThat(PageQueryValidator.validate(Integer.MAX_VALUE, MAX_SIZE, MAX_SIZE)).isNull();
    }

    @Test
    void anAccessorFailureThatIsNotAParseFailurePropagates() {
        PageQuery broken =
                new PageQuery() {
                    @Override
                    public int page() {
                        throw new IllegalStateException("not a parse failure");
                    }

                    @Override
                    public int size() {
                        return 25;
                    }
                };
        List<KekropViolation> shared = new ArrayList<>();

        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> PageQueryValidator.collectViolations(broken, MAX_SIZE, shared))
                .isInstanceOf(IllegalStateException.class);
    }
}
