package org.kekrop.web.core.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Exercises {@link SocketAddressTable}'s selection algorithm — the socket half's counterpart to {@link
 * RouteTableTest}. The handler type is a plain {@link String} throughout — selection never
 * inspects or invokes the handler, only stores and returns it.
 *
 * <p>Pins {@code WEB-CORE-ROUTE-13}, {@code WEB-CORE-ROUTE-14}.
 */
class SocketAddressTableTest {

    @Test
    void pathNormalizationVariantsAllResolveToTheSameRegisteredAddress() {
        SocketAddressTable<String> table =
                SocketAddressTable.<String>builder().address("/lobby", "lobby-socket").build();

        assertThat(matched(table, "lobby").handler()).isEqualTo("lobby-socket");
        assertThat(matched(table, "/lobby").handler()).isEqualTo("lobby-socket");
        assertThat(matched(table, "/lobby/").handler()).isEqualTo("lobby-socket");
        assertThat(matched(table, "//lobby///").handler()).isEqualTo("lobby-socket");
    }

    @Test
    void anAddressWithNoTemplatesBindsNoPathVariablesAndResolvesToItself() {
        SocketAddressTable<String> table =
                SocketAddressTable.<String>builder().address("/lobby", "lobby-socket").build();

        SocketMatch.Matched<String> matched = matched(table, "/lobby");
        assertThat(matched.pathVariables()).isEmpty();
        assertThat(matched.address()).isEqualTo("/lobby");
    }

    @Test
    void aTemplateSegmentBindsItsNameAndTheResolvedAddressCarriesTheRealValue() {
        SocketAddressTable<String> table =
                SocketAddressTable.<String>builder()
                        .address("/game/{campaignId}", "game-socket")
                        .build();

        SocketMatch.Matched<String> matched = matched(table, "/game/42");
        assertThat(matched.pathVariables()).isEqualTo(Map.of("campaignId", "42"));
        assertThat(matched.address()).isEqualTo("/game/42");
    }

    @Test
    void twoDifferentTemplateValuesResolveToTwoDifferentAddresses() {
        SocketAddressTable<String> table =
                SocketAddressTable.<String>builder()
                        .address("/game/{campaignId}", "game-socket")
                        .build();

        assertThat(matched(table, "/game/42").address()).isEqualTo("/game/42");
        assertThat(matched(table, "/game/43").address()).isEqualTo("/game/43");
    }

    @Test
    void aLiteralSegmentBeatsATemplateSegmentAtTheSamePosition() {
        SocketAddressTable<String> table =
                SocketAddressTable.<String>builder()
                        .address("/game/lobby", "literal-socket")
                        .address("/game/{campaignId}", "template-socket")
                        .build();

        assertThat(matched(table, "/game/lobby").handler()).isEqualTo("literal-socket");
        assertThat(matched(table, "/game/42").handler()).isEqualTo("template-socket");
    }

    @Test
    void anUnregisteredPathIsNotFound() {
        SocketAddressTable<String> table =
                SocketAddressTable.<String>builder().address("/lobby", "lobby-socket").build();

        assertThat(table.match("/no-such-socket")).isInstanceOf(SocketMatch.NotFound.class);
    }

    @Test
    void anIntermediateNodeWithNoRegisteredEntryIsNotFoundEvenThoughItHasChildren() {
        SocketAddressTable<String> table =
                SocketAddressTable.<String>builder()
                        .address("/game/{campaignId}/chat", "chat-socket")
                        .build();

        // "/game/42" has a child ("/game/42/chat") but is not itself registered.
        assertThat(table.match("/game/42")).isInstanceOf(SocketMatch.NotFound.class);
        assertThat(matched(table, "/game/42/chat").handler()).isEqualTo("chat-socket");
    }

    @Test
    void registeringTheSameAddressTwiceThrows() {
        SocketAddressTable.Builder<String> builder =
                SocketAddressTable.<String>builder().address("/lobby", "first");

        assertThatThrownBy(() -> builder.address("/lobby", "second"))
                .isInstanceOf(DuplicateSocketAddressException.class)
                .hasMessageContaining("/lobby");
    }

    @Test
    void aPathNamingTheSameTemplatePlaceholderTwiceThrows() {
        SocketAddressTable.Builder<String> builder = SocketAddressTable.builder();

        assertThatThrownBy(() -> builder.address("/a/{id}/b/{id}", "handler"))
                .isInstanceOf(DuplicatePathVariableException.class)
                .hasMessageContaining("id");
    }

    @Test
    void canonicalAddressNormalizesIndependentlyOfAnyRegistration() {
        assertThat(SocketAddressTable.canonicalAddress("game/42")).isEqualTo("/game/42");
        assertThat(SocketAddressTable.canonicalAddress("/game/42/")).isEqualTo("/game/42");
        assertThat(SocketAddressTable.canonicalAddress("//game///42//")).isEqualTo("/game/42");
        assertThat(SocketAddressTable.canonicalAddress("")).isEqualTo("/");
        assertThat(SocketAddressTable.canonicalAddress("/")).isEqualTo("/");
    }

    private static <H> SocketMatch.Matched<H> matched(SocketAddressTable<H> table, String path) {
        SocketMatch<H> match = table.match(path);
        assertThat(match).isInstanceOf(SocketMatch.Matched.class);
        return (SocketMatch.Matched<H>) match;
    }

    @Test
    void aLiteralBranchThatDeadEndsFallsBackToTheTemplateBranch() {
        SocketAddressTable<String> table =
                SocketAddressTable.<String>builder()
                        .address("/a/{x}/c", "template-socket")
                        .address("/a/b/d", "literal-socket")
                        .build();

        SocketMatch.Matched<String> matched = matched(table, "/a/b/c");
        assertThat(matched.handler()).isEqualTo("template-socket");
        assertThat(matched.pathVariables()).isEqualTo(Map.of("x", "b"));
    }

    @Test
    void twoPatternsOfTheSameShapeWithDifferentPlaceholderNamesAreTheSameAddress() {
        SocketAddressTable.Builder<String> builder =
                SocketAddressTable.<String>builder().address("/g/{a}", "first");

        assertThatThrownBy(() -> builder.address("/g/{b}", "second"))
                .isInstanceOf(DuplicateSocketAddressException.class);
    }

    @Test
    @SuppressWarnings("DataFlowIssue")
    void aNullRegistrationArgumentIsANullPointerException() {
        SocketAddressTable.Builder<String> builder = SocketAddressTable.builder();

        assertThatThrownBy(() -> builder.address(null, "h"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> builder.address("/x", null))
                .isInstanceOf(NullPointerException.class);
    }
}
