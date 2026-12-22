package org.kekrop.web.core.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Exercises {@link FragmentMerger} against hand-written fragments, proving the four merge
 * rules ({@code WEB-CORE-DOCUMENT-2}) directly, with no classpath or {@link ClassLoader}
 * involved at all.
 *
 * <p>Pins {@code WEB-CORE-DOCUMENT-3}, {@code WEB-CORE-DOCUMENT-4}, {@code WEB-CORE-DOCUMENT-5},
 * {@code WEB-CORE-DOCUMENT-6}, {@code WEB-CORE-DOCUMENT-21}.
 */
class FragmentMergerTest {

    private static final String TITLE = "Shop";
    private static final String VERSION = "2.0";

    @Test
    void twoFragmentsSharingAPathUnderDifferentVerbsMergeIntoOneNode() {
        Fragment getFragment =
                fragment(
                        "get-fragment",
                        """
                        {"paths": {"/users": {"get": {"operationId": "list-users"}}}}\
                        """);
        Fragment postFragment =
                fragment(
                        "post-fragment",
                        """
                        {"paths": {"/users": {"post": {"operationId": "create-user"}}}}\
                        """);

        ObjectNode merged = mergeOpenApi(List.of(getFragment, postFragment));

        assertThat(merged.get("paths").get("/users").get("get").get("operationId").asText())
                .isEqualTo("list-users");
        assertThat(merged.get("paths").get("/users").get("post").get("operationId").asText())
                .isEqualTo("create-user");
    }

    @Test
    void theSameDtoSchemaInTwoFragmentsCollapsesToOneSchema() {
        String schema =
                """
                {"type": "object", "properties": {"id": {"type": "integer"}}}\
                """;
        Fragment first =
                fragment(
                        "first",
                        """
                        {"paths": {"/a": {"get": {}}},
                         "components": {"schemas": {"com.example.a.UserDto": %s}}}\
                        """
                                .formatted(schema));
        Fragment second =
                fragment(
                        "second",
                        """
                        {"paths": {"/b": {"get": {}}},
                         "components": {"schemas": {"com.example.a.UserDto": %s}}}\
                        """
                                .formatted(schema));

        ObjectNode merged = mergeOpenApi(List.of(first, second));

        ObjectNode schemas = (ObjectNode) merged.get("components").get("schemas");
        assertThat(schemas.properties()).hasSize(1);
        assertThat(schemas.has("com.example.a.UserDto")).isTrue();
    }

    @Test
    void twoDifferentDtosWithTheSameSimpleNameInDifferentPackagesStayDistinct() {
        Fragment first =
                fragment(
                        "first",
                        """
                        {"paths": {"/a": {"get": {}}},
                         "components": {"schemas": {"com.example.a.UserDto":
                             {"type": "object", "properties": {"id": {"type": "integer"}}}}}}\
                        """);
        Fragment second =
                fragment(
                        "second",
                        """
                        {"paths": {"/b": {"get": {}}},
                         "components": {"schemas": {"com.example.b.UserDto":
                             {"type": "object", "properties": {"email": {"type": "string"}}}}}}\
                        """);

        ObjectNode merged = mergeOpenApi(List.of(first, second));

        ObjectNode schemas = (ObjectNode) merged.get("components").get("schemas");
        assertThat(schemas.properties()).hasSize(2);
        assertThat(schemas.has("com.example.a.UserDto")).isTrue();
        assertThat(schemas.has("com.example.b.UserDto")).isTrue();
    }

    @Test
    void aSameNameDifferentContentSchemaCollisionFailsNamingBothFragments() {
        Fragment first =
                fragment(
                        "fragment-a",
                        """
                        {"paths": {"/a": {"get": {}}},
                         "components": {"schemas": {"com.example.UserDto":
                             {"type": "object", "properties": {"id": {"type": "integer"}}}}}}\
                        """);
        Fragment second =
                fragment(
                        "fragment-b",
                        """
                        {"paths": {"/b": {"get": {}}},
                         "components": {"schemas": {"com.example.UserDto":
                             {"type": "object", "properties": {"id": {"type": "string"}}}}}}\
                        """);

        assertThatThrownBy(() -> mergeOpenApi(List.of(first, second)))
                .isInstanceOf(ApiDocumentMergeException.class)
                .hasMessageContaining("com.example.UserDto")
                .hasMessageContaining("fragment-a")
                .hasMessageContaining("fragment-b");
    }

    @Test
    void anEmptyFragmentListProducesAValidEmptyDocument() {
        ObjectNode merged = mergeOpenApi(List.of());

        assertThat(merged.has("paths")).isTrue();
        assertThat(merged.get("paths").isEmpty()).isTrue();
        assertThat(merged.has("tags")).isFalse();
        assertThat(merged.has("components")).isFalse();
    }

    @Test
    void aDuplicatePathAndVerbAcrossTwoFragmentsFailsNamingBothFragments() {
        Fragment first =
                fragment(
                        "fragment-a",
                        """
                        {"paths": {"/users": {"get": {"operationId": "one"}}}}\
                        """);
        Fragment second =
                fragment(
                        "fragment-b",
                        """
                        {"paths": {"/users": {"get": {"operationId": "two"}}}}\
                        """);

        assertThatThrownBy(() -> mergeOpenApi(List.of(first, second)))
                .isInstanceOf(ApiDocumentMergeException.class)
                .hasMessageContaining("/users")
                .hasMessageContaining("GET")
                .hasMessageContaining("fragment-a")
                .hasMessageContaining("fragment-b");
    }

    @Test
    void tagsForTheSameControllerAcrossSeveralFragmentsDedupeByName() {
        Fragment getFragment =
                fragment(
                        "get-fragment",
                        """
                        {"paths": {"/users": {"get": {}}},
                         "tags": [{"name": "UserController", "description": "Manages users."}]}\
                        """);
        Fragment postFragment =
                fragment(
                        "post-fragment",
                        """
                        {"paths": {"/users": {"post": {}}},
                         "tags": [{"name": "UserController", "description": "Manages users."}]}\
                        """);

        ObjectNode merged = mergeOpenApi(List.of(getFragment, postFragment));

        assertThat(merged.get("tags")).hasSize(1);
        assertThat(merged.get("tags").get(0).get("name").asText()).isEqualTo("UserController");
    }

    @Test
    void twoDifferentControllersSharingTheSameSimpleTagNameFailNamingBothFragments() {
        Fragment first =
                fragment(
                        "fragment-a",
                        """
                        {"paths": {"/a": {"get": {}}},
                         "tags": [{"name": "UserController", "description": "Manages users in package a."}]}\
                        """);
        Fragment second =
                fragment(
                        "fragment-b",
                        """
                        {"paths": {"/b": {"get": {}}},
                         "tags": [{"name": "UserController", "description": "Manages users in package b."}]}\
                        """);

        assertThatThrownBy(() -> mergeOpenApi(List.of(first, second)))
                .isInstanceOf(ApiDocumentMergeException.class)
                .hasMessageContaining("UserController")
                .hasMessageContaining("fragment-a")
                .hasMessageContaining("fragment-b");
    }

    // ------------------------------------------------------------------------------------------------
    // mergeAsyncApi(List) - the AsyncAPI merge, sharing the tag/schema dedup rules above
    // verbatim (same FragmentMerger private helpers) and diverging only in the channel/message
    // rules
    // exercised below.
    // ------------------------------------------------------------------------------------------------

    @Test
    void twoAsyncApiFragmentsFromDifferentSocketClassesMergeIntoOneDocument() {
        Fragment chatFragment =
                fragment("chat-fragment", socketFragment("com.example.ChatSocket", "/chat"));
        Fragment gameFragment =
                fragment("game-fragment", socketFragment("com.example.GameSocket", "/game"));

        ObjectNode merged = mergeAsyncApi(List.of(chatFragment, gameFragment));

        assertThat(merged.get("channels").get("com.example.ChatSocket").get("address").asText())
                .isEqualTo("/chat");
        assertThat(merged.get("channels").get("com.example.GameSocket").get("address").asText())
                .isEqualTo("/game");
        assertThat(merged.get("operations").properties()).hasSize(2);
        assertThat(merged.get("operations").has("com.example.ChatSocket:send")).isTrue();
        assertThat(merged.get("operations").has("com.example.GameSocket:send")).isTrue();
    }

    @Test
    void
            aDuplicateChannelAddressAcrossTwoFragmentsFailsNamingBothFragmentsEvenWithIdenticalContent() {
        // Different channel and operation ids, identical address and content: only the address rule
        // fires.
        Fragment first = fragment("fragment-a", socketFragment("com.example.ChatSocket", "/chat"));
        Fragment second =
                fragment("fragment-b", socketFragment("com.example.OtherChatSocket", "/chat"));

        assertThatThrownBy(() -> mergeAsyncApi(List.of(first, second)))
                .isInstanceOf(ApiDocumentMergeException.class)
                .hasMessageContaining("/chat")
                .hasMessageContaining("fragment-a")
                .hasMessageContaining("fragment-b");
    }

    // Pins WEB-CORE-DOCUMENT-17.
    @Test
    void aChannelIdDeclaredByTwoFragmentsFailsNamingTheIdAndBothFragments() {
        // Same id, different addresses: the id rule fires, independently of the address rule.
        Fragment first =
                fragment(
                        "fragment-a",
                        """
                        {"channels": {"shared-id": {"address": "/a"}}}\
                        """);
        Fragment second =
                fragment(
                        "fragment-b",
                        """
                        {"channels": {"shared-id": {"address": "/b"}}}\
                        """);

        assertThatThrownBy(() -> mergeAsyncApi(List.of(first, second)))
                .isInstanceOf(ApiDocumentMergeException.class)
                .hasMessageContaining("channel id 'shared-id'")
                .hasMessageContaining("fragment-a")
                .hasMessageContaining("fragment-b");
    }

    // Pins WEB-CORE-DOCUMENT-17.
    @Test
    void anOperationIdDeclaredByTwoFragmentsFailsEvenWhenIdenticalNamingTheIdAndBothFragments() {
        String operation =
                """
                {"action": "send", "channel": {"$ref": "#/channels/x"}}\
                """;
        Fragment first =
                fragment(
                        "fragment-a",
                        """
                        {"channels": {"x": {"address": "/a"}}, "operations": {"op-1": %s}}\
                        """
                                .formatted(operation));
        Fragment second =
                fragment(
                        "fragment-b",
                        """
                        {"channels": {"y": {"address": "/b"}}, "operations": {"op-1": %s}}\
                        """
                                .formatted(operation));

        assertThatThrownBy(() -> mergeAsyncApi(List.of(first, second)))
                .isInstanceOf(ApiDocumentMergeException.class)
                .hasMessageContaining("operation id 'op-1'")
                .hasMessageContaining("fragment-a")
                .hasMessageContaining("fragment-b");
    }

    // Pins WEB-CORE-DOCUMENT-18.
    @Test
    void aFragmentInTheAsyncApi2xShapeFailsNamingTheFragmentAndIsNeverMerged() {
        String legacyOperation =
                "{\"publish\": {\"message\": {\"$ref\": \"#/components/messages/E\"}}}";
        String legacyOther = "{\"subscribe\": {}}";

        assertThatThrownBy(() ->
                        mergeAsyncApi(
                                List.of(
                                        fragment(
                                                "legacy-fragment",
                                                "{\"channels\": {\"/chat\": "
                                                        + legacyOperation
                                                        + "}}"))))
                .isInstanceOf(ApiDocumentMergeException.class)
                .hasMessageContaining("legacy-fragment")
                .hasMessageContaining("2.x");
        assertThatThrownBy(() ->
                        mergeAsyncApi(
                                List.of(
                                        fragment(
                                                "legacy-other",
                                                "{\"channels\": {\"/chat\": "
                                                        + legacyOther
                                                        + "}}"))))
                .isInstanceOf(ApiDocumentMergeException.class)
                .hasMessageContaining("legacy-other")
                .hasMessageContaining("2.x");
    }

    // Pins WEB-CORE-DOCUMENT-19.
    @Test
    void anOperationsSectionOrOperationThatIsNotAnObjectFailsNamingTheFragmentAndTheField() {
        assertThatThrownBy(() ->
                        mergeAsyncApi(
                                List.of(
                                        fragment(
                                                "bad-ops",
                                                "{\"channels\": {}, \"operations\": []}"))))
                .isInstanceOf(ApiDocumentMergeException.class)
                .hasMessageContaining("bad-ops")
                .hasMessageContaining("operations");
        assertThatThrownBy(() ->
                        mergeAsyncApi(
                                List.of(
                                        fragment(
                                                "bad-op",
                                                "{\"channels\": {}, \"operations\": {\"op-1\": \"x\"}}"))))
                .isInstanceOf(ApiDocumentMergeException.class)
                .hasMessageContaining("bad-op")
                .hasMessageContaining("op-1");
    }

    @Test
    void anAsyncApiDocumentCarriesOperationsOnlyWhenNonEmpty() {
        ObjectNode withoutOperations =
                mergeAsyncApi(
                        List.of(
                                fragment(
                                        "f",
                                        """
                                        {"channels": {"x": {"address": "/a"}}}\
                                        """)));

        assertThat(withoutOperations.has("operations")).isFalse();
        assertThat(withoutOperations.has("channels")).isTrue();
    }

    private static String socketFragment(String socketClass, String address) {
        return """
        {"channels": {"%1$s": {"address": "%2$s", "messages": {"SocketError": {"$ref": "#/components/messages/SocketError"}}}},
         "operations": {"%1$s:send": {"action": "send", "channel": {"$ref": "#/channels/%1$s"},
           "messages": [{"$ref": "#/channels/%1$s/messages/SocketError"}]}}}\
        """
                .formatted(socketClass, address);
    }

    @Test
    void theSameMessageIdInTwoAsyncApiFragmentsCollapsesToOneMessage() {
        String errorMessage =
                """
                {"name": "error", "payload": {"type": "object"}}\
                """;
        Fragment first =
                fragment(
                        "chat-fragment",
                        """
                        {"channels": {"/chat": {"address": "/chat"}},
                         "components": {"messages": {"SocketError": %s}}}\
                        """
                                .formatted(errorMessage));
        Fragment second =
                fragment(
                        "game-fragment",
                        """
                        {"channels": {"/game": {"address": "/game"}},
                         "components": {"messages": {"SocketError": %s}}}\
                        """
                                .formatted(errorMessage));

        ObjectNode merged = mergeAsyncApi(List.of(first, second));

        ObjectNode messages = (ObjectNode) merged.get("components").get("messages");
        assertThat(messages.properties()).hasSize(1);
        assertThat(messages.has("SocketError")).isTrue();
    }

    @Test
    void aSameMessageIdDifferentContentCollisionFailsNamingBothFragments() {
        Fragment first =
                fragment(
                        "chat-fragment",
                        """
                        {"channels": {"/chat": {"address": "/chat"}},
                         "components": {"messages": {"in:join": {"name": "join", "payload": {"type": "object"}}}}}\
                        """);
        Fragment second =
                fragment(
                        "game-fragment",
                        """
                        {"channels": {"/game": {"address": "/game"}},
                         "components": {"messages": {"in:join": {"name": "join", "payload": {"type": "string"}}}}}\
                        """);

        assertThatThrownBy(() -> mergeAsyncApi(List.of(first, second)))
                .isInstanceOf(ApiDocumentMergeException.class)
                .hasMessageContaining("in:join")
                .hasMessageContaining("chat-fragment")
                .hasMessageContaining("game-fragment");
    }

    @Test
    void schemasAndTagsInAsyncApiFragmentsDedupeTheSameWayAsOpenApi() {
        String schema =
                """
                {"type": "object", "properties": {"id": {"type": "integer"}}}\
                """;
        Fragment first =
                fragment(
                        "chat-fragment",
                        """
                        {"channels": {"/chat": {"address": "/chat"}},
                         "operations": {"chat:send": {"action": "send", "tags": [{"name": "ChatSocket", "description": "Chat."}]}},
                         "components": {"schemas": {"com.example.a.MessageDto": %s}}}\
                        """
                                .formatted(schema));
        Fragment second =
                fragment(
                        "game-fragment",
                        """
                        {"channels": {"/game": {"address": "/game"}},
                         "operations": {"game:send": {"action": "send", "tags": [{"name": "GameSocket", "description": "Game."}]}},
                         "components": {"schemas": {"com.example.a.MessageDto": %s}}}\
                        """
                                .formatted(schema));

        ObjectNode merged = mergeAsyncApi(List.of(first, second));

        assertThat(merged.has("tags")).as("3.x has no root-level tags").isFalse();
        assertThat(merged.get("info").properties())
                .extracting(java.util.Map.Entry::getKey)
                .containsExactly("title", "version", "tags");
        assertThat(merged.get("info").get("tags")).hasSize(2);
        ObjectNode schemas = (ObjectNode) merged.get("components").get("schemas");
        assertThat(schemas.properties()).hasSize(1);
    }

    @Test
    void operationTagsCollapseWhenIdenticalFailWhenDifferingAndInfoTagsAppearOnlyWithATag() {
        String send =
                """
                {"action": "send", "tags": [{"name": "Same", "description": "d"}]}\
                """;
        Fragment a =
                fragment(
                        "fragment-a",
                        """
                        {"channels": {"x": {"address": "/a"}}, "operations": {"a:send": %s}}\
                        """
                                .formatted(send));
        Fragment b =
                fragment(
                        "fragment-b",
                        """
                        {"channels": {"y": {"address": "/b"}}, "operations": {"b:send": %s}}\
                        """
                                .formatted(send));
        Fragment other =
                fragment(
                        "fragment-c",
                        """
                        {"channels": {"z": {"address": "/c"}},
                         "operations": {"c:send": {"action": "send", "tags": [{"name": "Same", "description": "other"}]}}}\
                        """);
        Fragment untagged =
                fragment(
                        "fragment-d",
                        """
                        {"channels": {"w": {"address": "/d"}}, "operations": {"d:send": {"action": "send"}}}\
                        """);

        assertThat(mergeAsyncApi(List.of(a, b)).get("info").get("tags")).hasSize(1);
        assertThatThrownBy(() -> mergeAsyncApi(List.of(a, other)))
                .isInstanceOf(ApiDocumentMergeException.class)
                .hasMessageContaining("Same")
                .hasMessageContaining("fragment-a")
                .hasMessageContaining("fragment-c");
        // info is always present now (WEB-CORE-DOCUMENT-21), but info.tags only when an operation
        // declared one.
        assertThat(mergeAsyncApi(List.of(untagged)).get("info").has("tags")).isFalse();
    }

    // Pins WEB-CORE-DOCUMENT-20.
    @Test
    void aChannelWithoutAStringAddressFailsNamingTheFragmentTheChannelAndTheField() {
        for (String channel :
                List.of("{}", "{\"address\": null}", "{\"address\": 5}", "{\"address\": {}}")) {
            assertThatThrownBy(() ->
                            mergeAsyncApi(
                                    List.of(
                                            fragment(
                                                    "no-address",
                                                    "{\"channels\": {\"chan-1\": "
                                                            + channel
                                                            + "}}"))))
                    .isInstanceOf(ApiDocumentMergeException.class)
                    .hasMessageContaining("no-address")
                    .hasMessageContaining("chan-1")
                    .hasMessageContaining("address");
        }
    }

    // Pins WEB-CORE-DOCUMENT-4. The fixture is a real SocketAsyncApiGenerator output;
    // kekrop-web-handler's
    // SocketAsyncApiGeneratorTest asserts the generator still produces exactly this file, so a
    // format drift
    // on either side fails a test (neither module can depend on the other).
    @Test
    void theGeneratorsFragmentFixtureMergesIntoTheExpected310Document() throws java.io.IOException {
        byte[] content;
        try (java.io.InputStream in =
                FragmentMergerTest.class.getResourceAsStream("/socket-fragment-3.1.0.json")) {
            content = java.util.Objects.requireNonNull(in, "fixture missing").readAllBytes();
        }

        ObjectNode merged = mergeAsyncApi(List.of(new Fragment("chat-socket", content)));

        assertThat(merged.get("channels").get("com.example.ChatSocket").get("address").asText())
                .isEqualTo("/chat/{roomId}");
        assertThat(merged.get("operations").properties())
                .extracting(java.util.Map.Entry::getKey)
                .containsExactly("com.example.ChatSocket:receive", "com.example.ChatSocket:send");
        assertThat(merged.get("info").get("tags")).hasSize(1);
        assertThat(merged.has("tags")).isFalse();
        assertThat(merged.get("components").get("messages").has("SocketError")).isTrue();
        // WEB-CORE-DOCUMENT-4: members of a fragment's components reach the document unchanged.
        assertThat(
                        merged.get("components")
                                .get("schemas")
                                .get("com.example.ChatMessage")
                                .get("required")
                                .toString())
                .isEqualTo("[\"text\"]");
        com.fasterxml.jackson.databind.JsonNode errors =
                merged.get("components")
                        .get("messages")
                        .get("SocketError")
                        .get("payload")
                        .get("properties")
                        .get("errors");
        assertThat(errors.get("type").asText()).isEqualTo("array");
        assertThat(errors.get("items").get("required").toString())
                .isEqualTo("[\"code\",\"field\"]");
        assertThat(merged.toString()).doesNotContain("\"publish\"").doesNotContain("\"subscribe\"");
    }

    @Test
    void anEmptyAsyncApiFragmentListProducesAValidEmptyDocument() {
        ObjectNode merged = mergeAsyncApi(List.of());

        assertThat(merged.has("channels")).isTrue();
        assertThat(merged.get("channels").isEmpty()).isTrue();
        assertThat(merged.has("tags")).isFalse();
        assertThat(merged.has("components")).isFalse();
    }

    private static Fragment fragment(String name, String json) {
        return new Fragment(name, json.getBytes(StandardCharsets.UTF_8));
    }

    private static ObjectNode mergeOpenApi(List<Fragment> fragments) {
        return FragmentMerger.merge(fragments, TITLE, VERSION);
    }

    private static ObjectNode mergeAsyncApi(List<Fragment> fragments) {
        return FragmentMerger.mergeAsyncApi(fragments, TITLE, VERSION);
    }

    private static java.util.List<String> memberNames(ObjectNode node) {
        return node.properties().stream().map(java.util.Map.Entry::getKey).toList();
    }

    // WEB-CORE-DOCUMENT-6 / WEB-CORE-DOCUMENT-21: the spec-version member, then info, then the
    // merged sections.
    @Test
    void theOpenApiDocumentStartsWithTheSpecVersionAndInfoThenTheMergedSections() {
        Fragment fragment =
                fragment(
                        "f",
                        """
                        {"info": {"title": "fragment-own", "version": "9"}, "paths": {"/a": {"get": {}}},
                         "tags": [{"name": "A"}], "components": {"schemas": {"X": {"type": "object"}}}}\
                        """);

        ObjectNode merged = mergeOpenApi(List.of(fragment));

        assertThat(memberNames(merged))
                .containsExactly("openapi", "info", "paths", "tags", "components");
        assertThat(merged.get("openapi").asText()).isEqualTo("3.1.1");
        // The caller's values win and a fragment's own info is dropped.
        assertThat(merged.get("info").toString())
                .isEqualTo("{\"title\":\"Shop\",\"version\":\"2.0\"}");
    }

    @Test
    void theAsyncApiDocumentStartsWithTheSpecVersionAndInfoThenTheMergedSections() {
        Fragment fragment =
                fragment(
                        "f",
                        """
                        {"info": {"title": "fragment-own"}, "channels": {"x": {"address": "/a"}},
                         "operations": {"x:send": {"action": "send", "tags": [{"name": "T"}]}},
                         "components": {"messages": {"M": {}}}}\
                        """);

        ObjectNode merged = mergeAsyncApi(List.of(fragment));

        assertThat(memberNames(merged))
                .containsExactly("asyncapi", "info", "channels", "operations", "components");
        assertThat(merged.get("asyncapi").asText()).isEqualTo("3.1.0");
        // title and version first, then the operation tags (WEB-CORE-DOCUMENT-4, -21).
        assertThat(memberNames((ObjectNode) merged.get("info")))
                .containsExactly("title", "version", "tags");
        assertThat(merged.get("info").get("title").asText()).isEqualTo(TITLE);
        assertThat(merged.get("info").get("version").asText()).isEqualTo(VERSION);
    }

    @Test
    void anEmptyFragmentListStillCarriesTheSpecVersionAndInfoInBothDocuments() {
        assertThat(memberNames(mergeOpenApi(List.of())))
                .containsExactly("openapi", "info", "paths");
        assertThat(memberNames(mergeAsyncApi(List.of())))
                .containsExactly("asyncapi", "info", "channels");
        assertThat(mergeAsyncApi(List.of()).get("info").toString())
                .isEqualTo("{\"title\":\"Shop\",\"version\":\"2.0\"}");
    }

    @Test
    void theMergeAppliesNoDefaultAndRejectsANullTitleOrVersion() {
        assertThatThrownBy(() -> FragmentMerger.merge(List.of(), nothing(), VERSION))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("title");
        assertThatThrownBy(() -> FragmentMerger.merge(List.of(), TITLE, nothing()))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("version");
        assertThatThrownBy(() -> FragmentMerger.mergeAsyncApi(List.of(), nothing(), VERSION))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("title");
        assertThatThrownBy(() -> FragmentMerger.mergeAsyncApi(List.of(), TITLE, nothing()))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("version");
    }

    @Test
    void identicalSchemasCollapseAndDifferingOnesFailWhateverTheOrder() {
        Fragment a =
                fragment(
                        "fragment-a",
                        """
                        {"paths": {}, "components": {"schemas": {"X": {"type": "object"}}}}\
                        """);
        Fragment same =
                fragment(
                        "fragment-b",
                        """
                        {"paths": {}, "components": {"schemas": {"X": {"type": "object"}}}}\
                        """);
        Fragment other =
                fragment(
                        "fragment-c",
                        """
                        {"paths": {}, "components": {"schemas": {"X": {"type": "string"}}}}\
                        """);

        assertThat(mergeOpenApi(List.of(a, same)).get("components").get("schemas").properties())
                .hasSize(1);
        assertThat(mergeOpenApi(List.of(same, a)).get("components").get("schemas").properties())
                .hasSize(1);
        assertThatThrownBy(() -> mergeOpenApi(List.of(a, other)))
                .isInstanceOf(ApiDocumentMergeException.class);
        assertThatThrownBy(() -> mergeOpenApi(List.of(other, a)))
                .isInstanceOf(ApiDocumentMergeException.class);
    }

    @Test
    void anAsyncApiDocumentCarriesSchemasAndMessagesOnlyWhenNonEmpty() {
        Fragment onlyMessages =
                fragment(
                        "m",
                        """
                        {"channels": {"/a": {"address": "/a"}}, "components": {"messages": {"M": {"name": "m"}}}}\
                        """);
        Fragment onlySchemas =
                fragment(
                        "s",
                        """
                        {"channels": {"/b": {"address": "/b"}}, "components": {"schemas": {"S": {"type": "object"}}}}\
                        """);

        ObjectNode messagesOnly = mergeAsyncApi(List.of(onlyMessages));
        ObjectNode schemasOnly = mergeAsyncApi(List.of(onlySchemas));

        assertThat(messagesOnly.get("components").has("messages")).isTrue();
        assertThat(messagesOnly.get("components").has("schemas")).isFalse();
        assertThat(schemasOnly.get("components").has("schemas")).isTrue();
        assertThat(schemasOnly.get("components").has("messages")).isFalse();
    }

    @Test
    void anAsyncApiSchemaCollisionFailsLikeAnOpenApiOne() {
        Fragment a =
                fragment(
                        "chat",
                        """
                        {"channels": {"/a": {"address": "/a"}}, "components": {"schemas": {"X": {"type": "object"}}}}\
                        """);
        Fragment b =
                fragment(
                        "game",
                        """
                        {"channels": {"/b": {"address": "/b"}}, "components": {"schemas": {"X": {"type": "string"}}}}\
                        """);

        assertThatThrownBy(() -> mergeAsyncApi(List.of(a, b)))
                .isInstanceOf(ApiDocumentMergeException.class)
                .hasMessageContaining("X")
                .hasMessageContaining("chat")
                .hasMessageContaining("game");
    }

    @Test
    void aFragmentThatIsNotJsonOrHasAWronglyTypedSectionFailsNamingTheFragmentAndTheField() {
        assertThatThrownBy(() -> mergeOpenApi(List.of(fragment("bad-1", "{not json"))))
                .isInstanceOf(ApiDocumentMergeException.class)
                .hasMessageContaining("bad-1");
        assertThatThrownBy(() -> mergeOpenApi(List.of(fragment("bad-2", "[]"))))
                .isInstanceOf(ApiDocumentMergeException.class)
                .hasMessageContaining("bad-2");
        assertThatThrownBy(() -> mergeOpenApi(List.of(fragment("bad-3", "{\"paths\": []}"))))
                .isInstanceOf(ApiDocumentMergeException.class)
                .hasMessageContaining("bad-3")
                .hasMessageContaining("paths");
        assertThatThrownBy(
                        () -> mergeOpenApi(List.of(fragment("bad-4", "{\"paths\": {\"/a\": []}}"))))
                .isInstanceOf(ApiDocumentMergeException.class)
                .hasMessageContaining("bad-4");
        assertThatThrownBy(() -> mergeOpenApi(List.of(fragment("bad-5", "{\"components\": []}"))))
                .isInstanceOf(ApiDocumentMergeException.class)
                .hasMessageContaining("bad-5")
                .hasMessageContaining("components");
        assertThatThrownBy(() ->
                        mergeOpenApi(
                                List.of(fragment("bad-6", "{\"components\": {\"schemas\": []}}"))))
                .isInstanceOf(ApiDocumentMergeException.class)
                .hasMessageContaining("bad-6")
                .hasMessageContaining("schemas");
        assertThatThrownBy(() -> mergeAsyncApi(List.of(fragment("bad-7", "{\"channels\": []}"))))
                .isInstanceOf(ApiDocumentMergeException.class)
                .hasMessageContaining("bad-7")
                .hasMessageContaining("channels");
        assertThatThrownBy(() ->
                        mergeAsyncApi(
                                List.of(fragment("bad-8", "{\"channels\": {\"/a\": \"x\"}}"))))
                .isInstanceOf(ApiDocumentMergeException.class)
                .hasMessageContaining("bad-8");
        assertThatThrownBy(() ->
                        mergeAsyncApi(
                                List.of(
                                        fragment(
                                                "bad-9",
                                                "{\"channels\": {}, \"components\": {\"messages\": []}}"))))
                .isInstanceOf(ApiDocumentMergeException.class)
                .hasMessageContaining("bad-9")
                .hasMessageContaining("messages");
    }

    /**
     * A null the data-flow inspection cannot see through: the fail-fast tests pass it on purpose, and a literal
     * {@code null} would be reported as a violated parameter contract.
     */
    private static <T> T nothing() {
        return new java.util.concurrent.atomic.AtomicReference<T>().get();
    }
}
