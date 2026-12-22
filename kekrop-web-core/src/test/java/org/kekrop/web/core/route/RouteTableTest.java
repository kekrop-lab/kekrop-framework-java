package org.kekrop.web.core.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Exercises {@link RouteTable}'s selection algorithm against every behaviour the "Agreed
 * design" states for it. The handler type is a plain {@link String} throughout — selection never
 * inspects or invokes the handler, only stores and returns it.
 *
 * <p>Pins {@code WEB-CORE-ROUTE-1}, {@code WEB-CORE-ROUTE-3}, {@code WEB-CORE-ROUTE-4}, {@code WEB-CORE-ROUTE-5}, {@code WEB-CORE-ROUTE-6}, {@code WEB-CORE-ROUTE-7}, {@code WEB-CORE-ROUTE-8}, {@code WEB-CORE-ROUTE-9}.
 */
class RouteTableTest {

    @Test
    void pathNormalizationVariantsAllResolveToTheSameRegisteredRoute() {
        RouteTable<String> table =
                RouteTable.<String>builder().route("/items", HttpVerb.GET, "get-items").build();

        assertThat(handled(table, "items", HttpVerb.GET).handler()).isEqualTo("get-items");
        assertThat(handled(table, "/items", HttpVerb.GET).handler()).isEqualTo("get-items");
        assertThat(handled(table, "/items/", HttpVerb.GET).handler()).isEqualTo("get-items");
        assertThat(handled(table, "//items///", HttpVerb.GET).handler()).isEqualTo("get-items");
    }

    @Test
    void aRouteWithNoTemplatesBindsNoPathVariables() {
        RouteTable<String> table =
                RouteTable.<String>builder().route("/items", HttpVerb.GET, "get-items").build();

        assertThat(handled(table, "/items", HttpVerb.GET).pathVariables()).isEmpty();
    }

    @Test
    void aSingleTemplateSegmentBindsItsName() {
        RouteTable<String> table =
                RouteTable.<String>builder()
                        .route("/user/{id}", HttpVerb.GET, "get-user-by-id")
                        .build();

        assertThat(handled(table, "/user/42", HttpVerb.GET).pathVariables())
                .isEqualTo(Map.of("id", "42"));
    }

    @Test
    void aTemplateSegmentAtTheLastPositionBindsItsName() {
        RouteTable<String> table =
                RouteTable.<String>builder()
                        .route("/order/{orderId}", HttpVerb.GET, "get-order")
                        .build();

        assertThat(handled(table, "/order/O-9", HttpVerb.GET).pathVariables())
                .isEqualTo(Map.of("orderId", "O-9"));
    }

    @Test
    void severalTemplateSegmentsBindAllTheirNames() {
        RouteTable<String> table =
                RouteTable.<String>builder()
                        .route("/user/{userId}/order/{orderId}", HttpVerb.GET, "get-user-order")
                        .build();

        assertThat(handled(table, "/user/7/order/9", HttpVerb.GET).pathVariables())
                .isEqualTo(Map.of("userId", "7", "orderId", "9"));
    }

    @Test
    void theAutomaticHeadRouteBindsTheSameVariablesAsTheGetRouteItServes() {
        RouteTable<String> table =
                RouteTable.<String>builder()
                        .route("/user/{id}", HttpVerb.GET, "get-user-by-id")
                        .build();

        RouteMatch.Handled<String> handled = handled(table, "/user/42", HttpVerb.HEAD);
        assertThat(handled.bodyDropped()).isTrue();
        assertThat(handled.pathVariables()).isEqualTo(Map.of("id", "42"));
    }

    @Test
    void aDuplicatePathVariableNameInOnePatternFailsFastAtRegistration() {
        RouteTable.Builder<String> builder = RouteTable.builder();

        assertThatThrownBy(() -> builder.route("/a/{id}/b/{id}", HttpVerb.GET, "handler"))
                .isInstanceOf(DuplicatePathVariableException.class)
                .hasMessageContaining("/a/{id}/b/{id}")
                .hasMessageContaining("id");
    }

    @Test
    void pathsStayCaseSensitive() {
        RouteTable<String> table =
                RouteTable.<String>builder().route("/Items", HttpVerb.GET, "get-items").build();

        assertThat(table.match("/items", HttpVerb.GET)).isInstanceOf(RouteMatch.NotFound.class);
        assertThat(handled(table, "/Items", HttpVerb.GET).handler()).isEqualTo("get-items");
    }

    @Test
    void aConcreteSegmentBeatsATemplateSegment() {
        RouteTable<String> table =
                RouteTable.<String>builder()
                        .route("/user/{id}", HttpVerb.GET, "get-user-by-id")
                        .route("/user/me", HttpVerb.GET, "get-current-user")
                        .build();

        RouteMatch.Handled<String> concrete = handled(table, "/user/me", HttpVerb.GET);
        assertThat(concrete.handler()).isEqualTo("get-current-user");
        assertThat(concrete.pathVariables()).isEmpty();

        RouteMatch.Handled<String> template = handled(table, "/user/42", HttpVerb.GET);
        assertThat(template.handler()).isEqualTo("get-user-by-id");
        assertThat(template.pathVariables()).isEqualTo(Map.of("id", "42"));
    }

    @Test
    void multiLevelBacktrackingFallsBackToTheTemplateBranchOnceTheLiteralBranchDeadEnds() {
        // /a/b/c is ambiguous one level deep between two registered routes: the literal child "b"
        // (from /a/b/d) and the template child (from /a/{x}/c). A greedy matcher that commits to
        // the
        // literal "b" branch and never retries the template branch once "b" dead-ends two segments
        // in
        // (there is no "/a/b/c" registered, only "/a/b/d") would 404 here instead of falling back.
        RouteTable<String> table =
                RouteTable.<String>builder()
                        .route("/a/{x}/c", HttpVerb.GET, "get-a-x-c")
                        .route("/a/b/d", HttpVerb.GET, "get-a-b-d")
                        .build();

        RouteMatch.Handled<String> handled = handled(table, "/a/b/c", HttpVerb.GET);
        assertThat(handled.handler()).isEqualTo("get-a-x-c");
        assertThat(handled.pathVariables()).isEqualTo(Map.of("x", "b"));
    }

    @Test
    void twoVerbsSharingOneTemplateSlotMayUseDifferentPlaceholderNames() {
        // The trie has at most one template child per node, shared structurally by every verb
        // registered at that position -- but each verb's own RouteEntry carries its own template
        // names, so GET and POST here may legitimately bind the same matched segment under two
        // different names.
        RouteTable<String> table =
                RouteTable.<String>builder()
                        .route("/a/{id}", HttpVerb.GET, "get-by-id")
                        .route("/a/{name}", HttpVerb.POST, "post-by-name")
                        .build();

        assertThat(handled(table, "/a/7", HttpVerb.GET).pathVariables())
                .isEqualTo(Map.of("id", "7"));
        assertThat(handled(table, "/a/7", HttpVerb.POST).pathVariables())
                .isEqualTo(Map.of("name", "7"));
    }

    @Test
    void pathMatchedButVerbNotIsA405WithTheDeclaredVerbsNeverA404() {
        RouteTable<String> table =
                RouteTable.<String>builder()
                        .route("/items", HttpVerb.GET, "get-items")
                        .route("/items", HttpVerb.POST, "create-item")
                        .build();

        RouteMatch<String> match = table.match("/items", HttpVerb.DELETE);

        assertThat(match).isInstanceOf(RouteMatch.MethodNotAllowed.class);
        RouteMatch.MethodNotAllowed<String> notAllowed =
                (RouteMatch.MethodNotAllowed<String>) match;
        // GET implies an automatic HEAD entry, so the Allow set is GET+HEAD+POST, never just the
        // two
        // verbs registered by hand.
        assertThat(notAllowed.allowedVerbs())
                .containsExactlyInAnyOrder(HttpVerb.GET, HttpVerb.HEAD, HttpVerb.POST);
    }

    @Test
    void optionsIsAnsweredDirectlyFromTheTableWhenNoConsumerHandlerIsRegistered() {
        RouteTable<String> table =
                RouteTable.<String>builder()
                        .route("/items", HttpVerb.GET, "get-items")
                        .route("/items", HttpVerb.POST, "create-item")
                        .build();

        RouteMatch<String> match = table.match("/items", HttpVerb.OPTIONS);

        assertThat(match).isInstanceOf(RouteMatch.OptionsHandled.class);
        RouteMatch.OptionsHandled<String> options = (RouteMatch.OptionsHandled<String>) match;
        assertThat(options.allowedVerbs())
                .containsExactlyInAnyOrder(HttpVerb.GET, HttpVerb.HEAD, HttpVerb.POST);
    }

    @Test
    void aConsumersOwnOptionsHandlerCancelsTheAutomaticOne() {
        RouteTable<String> table =
                RouteTable.<String>builder()
                        .route("/items", HttpVerb.GET, "get-items")
                        .route("/items", HttpVerb.OPTIONS, "custom-options")
                        .build();

        RouteMatch.Handled<String> handled = handled(table, "/items", HttpVerb.OPTIONS);
        assertThat(handled.handler()).isEqualTo("custom-options");
        assertThat(handled.bodyDropped()).isFalse();
    }

    @Test
    void headIsServedFromTheGetHandlerWithTheBodyDropped() {
        RouteTable<String> table =
                RouteTable.<String>builder().route("/items", HttpVerb.GET, "get-items").build();

        RouteMatch.Handled<String> handled = handled(table, "/items", HttpVerb.HEAD);
        assertThat(handled.handler()).isEqualTo("get-items");
        assertThat(handled.bodyDropped()).isTrue();
    }

    @Test
    void aConsumersOwnHeadHandlerCancelsTheAutomaticOne() {
        RouteTable<String> table =
                RouteTable.<String>builder()
                        .route("/items", HttpVerb.GET, "get-items")
                        .route("/items", HttpVerb.HEAD, "custom-head")
                        .build();

        RouteMatch.Handled<String> handled = handled(table, "/items", HttpVerb.HEAD);
        assertThat(handled.handler()).isEqualTo("custom-head");
        assertThat(handled.bodyDropped()).isFalse();
    }

    @Test
    void noMatchAtAllIsA404() {
        RouteTable<String> table =
                RouteTable.<String>builder().route("/items", HttpVerb.GET, "get-items").build();

        assertThat(table.match("/other", HttpVerb.GET)).isInstanceOf(RouteMatch.NotFound.class);
    }

    @Test
    void allowedVerbsForPathReturnsEveryRegisteredVerbIncludingTheImplicitHead() {
        RouteTable<String> table =
                RouteTable.<String>builder()
                        .route("/items", HttpVerb.GET, "get-items")
                        .route("/items", HttpVerb.POST, "create-item")
                        .build();

        assertThat(table.allowedVerbsForPath("/items"))
                .containsExactlyInAnyOrder(HttpVerb.GET, HttpVerb.POST, HttpVerb.HEAD);
    }

    @Test
    void allowedVerbsForPathIsEmptyWhenNoRouteAtAllIsRegistered() {
        RouteTable<String> table =
                RouteTable.<String>builder().route("/items", HttpVerb.GET, "get-items").build();

        assertThat(table.allowedVerbsForPath("/no-such-path")).isEmpty();
    }

    @Test
    void allowedVerbsForPathAnswersTheSameRegardlessOfAConsumersOwnOptionsHandler() {
        RouteTable<String> table =
                RouteTable.<String>builder()
                        .route("/items", HttpVerb.GET, "get-items")
                        .route("/items", HttpVerb.OPTIONS, "custom-options")
                        .build();

        // match(path, OPTIONS) would return Handled here (the consumer's own handler), which
        // carries no
        // allowed-verbs set at all - allowedVerbsForPath is the CORS preflight mechanism's own need
        // for exactly this case: the full set, independent of a registered OPTIONS handler.
        assertThat(table.allowedVerbsForPath("/items"))
                .containsExactlyInAnyOrder(HttpVerb.GET, HttpVerb.OPTIONS, HttpVerb.HEAD);
    }

    @Test
    void aDuplicatePathAndVerbRegistrationFailsFastAtBuildTime() {
        RouteTable.Builder<String> builder =
                RouteTable.<String>builder().route("/items", HttpVerb.GET, "get-items");

        assertThatThrownBy(() -> builder.route("/items", HttpVerb.GET, "another-get-items"))
                .isInstanceOf(DuplicateRouteException.class)
                .hasMessageContaining("/items")
                .hasMessageContaining("GET");
    }

    private static RouteMatch.Handled<String> handled(
            RouteTable<String> table, String path, HttpVerb verb) {
        RouteMatch<String> match = table.match(path, verb);
        assertThat(match).isInstanceOf(RouteMatch.Handled.class);
        return (RouteMatch.Handled<String>) match;
    }

    /**
     * Oracle for the per-route request-body size cap {@link RouteTable.Builder#route(String, HttpVerb,
     * Object, Long)} adds.
     */
    @Test
    void aRouteRegisteredWithNoMaxBodySizeCarriesNullOnMatch() {
        RouteTable<String> table =
                RouteTable.<String>builder().route("/items", HttpVerb.GET, "get-items").build();

        assertThat(handled(table, "/items", HttpVerb.GET).maxBodySizeBytes()).isNull();
    }

    @Test
    void aRouteRegisteredWithAPerRouteMaxBodySizeCarriesItOnMatch() {
        RouteTable<String> table =
                RouteTable.<String>builder()
                        .route("/upload", HttpVerb.POST, "upload", 5_000_000L)
                        .build();

        assertThat(handled(table, "/upload", HttpVerb.POST).maxBodySizeBytes())
                .isEqualTo(5_000_000L);
    }

    @Test
    void theAutomaticHeadRouteCarriesTheSamePerRouteMaxBodySizeAsTheGetRouteItServes() {
        RouteTable<String> table =
                RouteTable.<String>builder()
                        .route("/items", HttpVerb.GET, "get-items", 1_000L)
                        .build();

        assertThat(handled(table, "/items", HttpVerb.HEAD).maxBodySizeBytes()).isEqualTo(1_000L);
    }

    /**
     * Oracle for {@link RouteMatch.Handled#routeTemplate()}: the exact
     * registered {@code pathPattern} is reported back, never the concrete matched path.
     */
    @Test
    void handledCarriesTheRegisteredTemplateNeverTheConcretePath() {
        RouteTable<String> table =
                RouteTable.<String>builder()
                        .route("/user/{id}", HttpVerb.GET, "get-user-by-id")
                        .build();

        assertThat(handled(table, "/user/42", HttpVerb.GET).routeTemplate())
                .isEqualTo("/user/{id}");
    }

    @Test
    void theAutomaticHeadRouteCarriesTheSameRouteTemplateAsTheGetRouteItServes() {
        RouteTable<String> table =
                RouteTable.<String>builder().route("/items", HttpVerb.GET, "get-items").build();

        assertThat(handled(table, "/items", HttpVerb.HEAD).routeTemplate()).isEqualTo("/items");
    }

    @Test
    void rejectsAZeroOrNegativePerRouteMaxBodySize() {
        RouteTable.Builder<String> builder = RouteTable.builder();

        assertThatThrownBy(() -> builder.route("/upload", HttpVerb.POST, "upload", 0L))
                .isInstanceOf(org.kekrop.web.core.KekropWebCoreException.class)
                .hasMessageContaining("maxBodySizeBytes");
        assertThatThrownBy(() -> builder.route("/upload", HttpVerb.POST, "upload", -1L))
                .isInstanceOf(org.kekrop.web.core.KekropWebCoreException.class)
                .hasMessageContaining("-1");
    }

    @Test
    void httpVerbIsTheClosedSetOfSeven() {
        assertThat(HttpVerb.values())
                .containsExactly(
                        HttpVerb.GET,
                        HttpVerb.POST,
                        HttpVerb.PUT,
                        HttpVerb.PATCH,
                        HttpVerb.DELETE,
                        HttpVerb.OPTIONS,
                        HttpVerb.HEAD);
    }

    @Test
    void anIntermediateNodeWithOnlyChildrenIsNotARoute() {
        RouteTable<String> table =
                RouteTable.<String>builder().route("/a/b/c", HttpVerb.GET, "deep").build();

        assertThat(table.match("/a/b", HttpVerb.GET)).isInstanceOf(RouteMatch.NotFound.class);
        assertThat(table.match("/a", HttpVerb.GET)).isInstanceOf(RouteMatch.NotFound.class);
        assertThat(table.allowedVerbsForPath("/a/b")).isEmpty();
    }

    @Test
    void onlyTheAutomaticHeadEntryIsMarkedBodyDropped() {
        RouteTable<String> table =
                RouteTable.<String>builder()
                        .route("/items", HttpVerb.GET, "get-items")
                        .route("/items", HttpVerb.POST, "create-item")
                        .build();

        assertThat(handled(table, "/items", HttpVerb.GET).bodyDropped()).isFalse();
        assertThat(handled(table, "/items", HttpVerb.POST).bodyDropped()).isFalse();
        assertThat(handled(table, "/items", HttpVerb.HEAD).bodyDropped()).isTrue();
    }

    @Test
    void theThreeNonHandledOutcomesCarryNoBindings() {
        assertThat(RouteMatch.OptionsHandled.class.getRecordComponents())
                .extracting(java.lang.reflect.RecordComponent::getName)
                .containsExactly("allowedVerbs");
        assertThat(RouteMatch.MethodNotAllowed.class.getRecordComponents())
                .extracting(java.lang.reflect.RecordComponent::getName)
                .containsExactly("allowedVerbs");
        assertThat(RouteMatch.NotFound.class.getRecordComponents()).isEmpty();
        assertThat(RouteMatch.Handled.class.getRecordComponents())
                .extracting(java.lang.reflect.RecordComponent::getName)
                .containsExactly(
                        "handler",
                        "bodyDropped",
                        "pathVariables",
                        "maxBodySizeBytes",
                        "routeTemplate");
    }

    @Test
    void twoPatternsOfTheSameShapeWithDifferentPlaceholderNamesAreTheSameSlotForOneVerb() {
        RouteTable.Builder<String> builder =
                RouteTable.<String>builder().route("/a/{id}", HttpVerb.GET, "first");

        assertThatThrownBy(() -> builder.route("/a/{name}", HttpVerb.GET, "second"))
                .isInstanceOf(DuplicateRouteException.class);
    }

    @Test
    @SuppressWarnings("DataFlowIssue")
    void aNullRegistrationArgumentIsANullPointerException() {
        RouteTable.Builder<String> builder = RouteTable.builder();

        assertThatThrownBy(() -> builder.route(null, HttpVerb.GET, "h"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> builder.route("/x", null, "h"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> builder.route("/x", HttpVerb.GET, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void theTableKeepsNoGlobalState() {
        RouteTable<String> first =
                RouteTable.<String>builder().route("/only-first", HttpVerb.GET, "1").build();
        RouteTable<String> second =
                RouteTable.<String>builder().route("/only-second", HttpVerb.GET, "2").build();

        assertThat(first.match("/only-second", HttpVerb.GET))
                .isInstanceOf(RouteMatch.NotFound.class);
        assertThat(second.match("/only-first", HttpVerb.GET))
                .isInstanceOf(RouteMatch.NotFound.class);
    }
}
