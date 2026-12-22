package org.kekrop.web.core.document;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Exercises {@link ApiDocumentAssembler#assembleOpenApi(ClassLoader, String, String)} end to end — real classpath
 * scanning ({@link FragmentScanner}) feeding the real merge ({@link FragmentMerger}) — proving the two
 * scope boundaries: no server is started, and the result is a plain byte array a CI
 * step could write straight to a file.
 *
 * <p>Pins {@code WEB-CORE-DOCUMENT-1}, {@code WEB-CORE-DOCUMENT-6}, {@code WEB-CORE-DOCUMENT-21}.
 */
class ApiDocumentAssemblerTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String TITLE = "Shop";
    private static final String VERSION = "2.0";

    // WEB-CORE-DOCUMENT-6 / WEB-CORE-DOCUMENT-21 / WEB-CORE-DOCUMENT-12: the members lead the
    // document, the
    // caller's info is carried, and two assemblies of the same classpath are byte-identical.
    @Test
    void bothAssembledDocumentsLeadWithTheSpecVersionAndInfoAndAreDeterministic(
            @TempDir Path tempDir) throws IOException {
        Path openApiDir = tempDir.resolve("META-INF/kekrop/openapi");
        Files.createDirectories(openApiDir);
        Files.writeString(
                openApiDir.resolve("C.get.json"),
                "{\"paths\": {\"/a\": {\"get\": {\"operationId\": \"a\"}}}}",
                StandardCharsets.UTF_8);
        Path asyncApiDir = tempDir.resolve("META-INF/kekrop/asyncapi");
        Files.createDirectories(asyncApiDir);
        Files.writeString(
                asyncApiDir.resolve("S.json"),
                "{\"channels\": {\"s\": {\"address\": \"/s\"}}}",
                StandardCharsets.UTF_8);
        URL openApiRoot = openApiDir.toUri().toURL();
        URL asyncApiRoot = asyncApiDir.toUri().toURL();
        ClassLoader loader =
                new ClassLoader(ApiDocumentAssemblerTest.class.getClassLoader()) {
                    @Override
                    public @NotNull Enumeration<URL> getResources(String name) {
                        if ("META-INF/kekrop/openapi".equals(name)) {
                            return Collections.enumeration(Collections.singletonList(openApiRoot));
                        }
                        if ("META-INF/kekrop/asyncapi".equals(name)) {
                            return Collections.enumeration(Collections.singletonList(asyncApiRoot));
                        }
                        return Collections.emptyEnumeration();
                    }
                };

        byte[] openApi = ApiDocumentAssembler.assembleOpenApi(loader, TITLE, VERSION);
        byte[] asyncApi = ApiDocumentAssembler.assembleAsyncApi(loader, TITLE, VERSION);

        assertThat(new String(openApi, StandardCharsets.UTF_8))
                .startsWith(
                        "{\"openapi\":\"3.1.1\",\"info\":{\"title\":\"Shop\",\"version\":\"2.0\"},\"paths\":");
        assertThat(new String(asyncApi, StandardCharsets.UTF_8))
                .startsWith(
                        "{\"asyncapi\":\"3.1.0\",\"info\":{\"title\":\"Shop\",\"version\":\"2.0\"},\"channels\":");
        assertThat(ApiDocumentAssembler.assembleOpenApi(loader, TITLE, VERSION)).isEqualTo(openApi);
        assertThat(ApiDocumentAssembler.assembleAsyncApi(loader, TITLE, VERSION))
                .isEqualTo(asyncApi);
    }

    @Test
    void assembleOpenApiMergesEveryFragmentFoundOnTheClasspath(@TempDir Path tempDir)
            throws IOException {
        Path fragmentDir = tempDir.resolve("META-INF/kekrop/openapi/com/example");
        Files.createDirectories(fragmentDir);
        Files.writeString(
                fragmentDir.resolve("UserController.get.json"),
                """
                {"paths": {"/users": {"get": {"operationId": "list-users"}}}}\
                """,
                StandardCharsets.UTF_8);
        Files.writeString(
                fragmentDir.resolve("UserController.post.json"),
                """
                {"paths": {"/users": {"post": {"operationId": "create-user"}}}}\
                """,
                StandardCharsets.UTF_8);

        URL directoryRoot = tempDir.resolve("META-INF/kekrop/openapi").toUri().toURL();
        ClassLoader loader = singleResourceClassLoader(directoryRoot);

        byte[] document = ApiDocumentAssembler.assembleOpenApi(loader, TITLE, VERSION);

        JsonNode root = MAPPER.readTree(document);
        assertThat(root.get("paths").get("/users").get("get").get("operationId").asText())
                .isEqualTo("list-users");
        assertThat(root.get("paths").get("/users").get("post").get("operationId").asText())
                .isEqualTo("create-user");
    }

    @Test
    void assembleOpenApiWithNoFragmentsOnTheClasspathProducesAValidEmptyDocument()
            throws IOException {
        ClassLoader loader =
                new ClassLoader(ApiDocumentAssemblerTest.class.getClassLoader()) {
                    @Override
                    public @NotNull Enumeration<URL> getResources(String name) {
                        return Collections.emptyEnumeration();
                    }
                };

        byte[] document = ApiDocumentAssembler.assembleOpenApi(loader, TITLE, VERSION);

        JsonNode root = MAPPER.readTree(document);
        assertThat(root.get("paths").isEmpty()).isTrue();
    }

    @NotNull
    private static ClassLoader singleResourceClassLoader(@NotNull URL resourceRoot) {
        return new ClassLoader(ApiDocumentAssemblerTest.class.getClassLoader()) {
            @Override
            public @NotNull Enumeration<URL> getResources(String name) {
                if ("META-INF/kekrop/openapi".equals(name)) {
                    return Collections.enumeration(Collections.singletonList(resourceRoot));
                }
                return Collections.emptyEnumeration();
            }
        };
    }

    // ------------------------------------------------------------------------------------------------
    // assembleAsyncApi(ClassLoader) - the sibling of assembleOpenApi above, mirroring its
    // own real-classpath-scan-feeding-the-real-merge structure exactly.
    // ------------------------------------------------------------------------------------------------

    @Test
    void assembleAsyncApiMergesEveryFragmentFoundOnTheClasspath(@TempDir Path tempDir)
            throws IOException {
        Path fragmentDir = tempDir.resolve("META-INF/kekrop/asyncapi/com/example");
        Files.createDirectories(fragmentDir);
        Files.writeString(
                fragmentDir.resolve("ChatSocket.json"),
                """
                {"channels": {"com.example.ChatSocket": {"address": "/chat"}},
                 "operations": {"com.example.ChatSocket:send": {"action": "send",
                   "channel": {"$ref": "#/channels/com.example.ChatSocket"}}}}\
                """,
                StandardCharsets.UTF_8);
        Files.writeString(
                fragmentDir.resolve("GameSocket.json"),
                """
                {"channels": {"com.example.GameSocket": {"address": "/game"}},
                 "operations": {"com.example.GameSocket:send": {"action": "send",
                   "channel": {"$ref": "#/channels/com.example.GameSocket"}}}}\
                """,
                StandardCharsets.UTF_8);

        URL directoryRoot = tempDir.resolve("META-INF/kekrop/asyncapi").toUri().toURL();
        ClassLoader loader = singleAsyncApiResourceClassLoader(directoryRoot);

        byte[] document = ApiDocumentAssembler.assembleAsyncApi(loader, TITLE, VERSION);

        JsonNode root = MAPPER.readTree(document);
        assertThat(root.get("channels").get("com.example.ChatSocket").get("address").asText())
                .isEqualTo("/chat");
        assertThat(root.get("channels").get("com.example.GameSocket").get("address").asText())
                .isEqualTo("/game");
        assertThat(root.get("operations").properties()).hasSize(2);
    }

    @Test
    void assembleAsyncApiWithNoFragmentsOnTheClasspathProducesAValidEmptyDocument()
            throws IOException {
        ClassLoader loader =
                new ClassLoader(ApiDocumentAssemblerTest.class.getClassLoader()) {
                    @Override
                    public @NotNull Enumeration<URL> getResources(String name) {
                        return Collections.emptyEnumeration();
                    }
                };

        byte[] document = ApiDocumentAssembler.assembleAsyncApi(loader, TITLE, VERSION);

        JsonNode root = MAPPER.readTree(document);
        assertThat(root.get("channels").isEmpty()).isTrue();
    }

    @NotNull
    private static ClassLoader singleAsyncApiResourceClassLoader(@NotNull URL resourceRoot) {
        return new ClassLoader(ApiDocumentAssemblerTest.class.getClassLoader()) {
            @Override
            public @NotNull Enumeration<URL> getResources(String name) {
                if ("META-INF/kekrop/asyncapi".equals(name)) {
                    return Collections.enumeration(Collections.singletonList(resourceRoot));
                }
                return Collections.emptyEnumeration();
            }
        };
    }

    @Test
    void anEmptyClasspathYieldsExactlyTheDocumentedEmptyDocuments() {
        ClassLoader loader =
                new ClassLoader(ApiDocumentAssemblerTest.class.getClassLoader()) {
                    @Override
                    public @NotNull Enumeration<URL> getResources(String name) {
                        return Collections.emptyEnumeration();
                    }
                };

        assertThat(
                        new String(
                                ApiDocumentAssembler.assembleOpenApi(loader, TITLE, VERSION),
                                StandardCharsets.UTF_8))
                .isEqualTo(
                        "{\"openapi\":\"3.1.1\",\"info\":{\"title\":\"Shop\",\"version\":\"2.0\"},\"paths\":{}}");
        assertThat(
                        new String(
                                ApiDocumentAssembler.assembleAsyncApi(loader, TITLE, VERSION),
                                StandardCharsets.UTF_8))
                .isEqualTo(
                        "{\"asyncapi\":\"3.1.0\",\"info\":{\"title\":\"Shop\",\"version\":\"2.0\"},\"channels\":{}}");
    }

    @Test
    @SuppressWarnings("DataFlowIssue")
    void aNullLoaderIsANullPointerException() {
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> ApiDocumentAssembler.assembleOpenApi(null, TITLE, VERSION))
                .isInstanceOf(NullPointerException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> ApiDocumentAssembler.assembleAsyncApi(null, TITLE, VERSION))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void fragmentsAreMergedInNameOrder(@TempDir Path tempDir) throws IOException {
        Path fragmentDir = tempDir.resolve("META-INF/kekrop/openapi/com/example");
        Files.createDirectories(fragmentDir);
        Files.writeString(
                fragmentDir.resolve("Z.get.json"),
                "{\"paths\": {\"/users\": {\"get\": {\"operationId\": \"z\"}}}}",
                StandardCharsets.UTF_8);
        Files.writeString(
                fragmentDir.resolve("A.post.json"),
                "{\"paths\": {\"/users\": {\"post\": {\"operationId\": \"a\"}}}}",
                StandardCharsets.UTF_8);
        ClassLoader loader =
                singleResourceClassLoader(
                        tempDir.resolve("META-INF/kekrop/openapi").toUri().toURL());

        JsonNode users =
                MAPPER.readTree(ApiDocumentAssembler.assembleOpenApi(loader, TITLE, VERSION))
                        .get("paths")
                        .get("/users");

        List<String> verbs = new java.util.ArrayList<>();
        users.fieldNames().forEachRemaining(verbs::add);
        assertThat(verbs).containsExactly("post", "get");
    }
}
