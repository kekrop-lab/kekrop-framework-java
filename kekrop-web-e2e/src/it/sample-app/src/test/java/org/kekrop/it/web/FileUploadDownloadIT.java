package org.kekrop.it.web;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.json.KekropJson;
import org.kekrop.web.core.server.KekropWeb;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The multipart/download oracle: a real multipart upload reaches the handler as a plain
 * field plus an uploaded file, an unsupported content type against the multipart route is an automatic
 * {@code 415}, and a {@link org.kekrop.web.DownloadFile} response streams back with its own content
 * type and {@code Content-Disposition}, including the automatic {@code HEAD} reporting the true length
 * with no body. The {@code 415} additionally proves the framework's own fixed {@code
 * UNSUPPORTED_MEDIA_TYPE} code end to end.
 */
class FileUploadDownloadIT {

    private KekropWeb web;
    private final @NotNull HttpClient client = HttpClient.newHttpClient();

    @BeforeEach
    void startServer() {
        KekropWebConfig config = KekropWebConfig.builder().port(0).build();
        web = KekropWeb.start(config);
    }

    @AfterEach
    void stopServer() {
        web.close();
    }

    private @NotNull URI uri(@NotNull String path) {
        return URI.create("http://localhost:" + web.port() + path);
    }

    // Pins WEB-E2E-SAMPLE-10.
    @Test
    void postingMultipartFormDataReachesTheHandlerAsAFieldAndAFile() throws Exception {
        String boundary = "KekropE2EBoundary";
        byte[] multipartBody = ("--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"title\"\r\n\r\n"
                + "my upload\r\n"
                + "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"file\"; filename=\"note.txt\"\r\n"
                + "Content-Type: text/plain\r\n\r\n"
                + "file body\r\n"
                + "--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8);

        HttpResponse<String> response = client.send(HttpRequest.newBuilder(uri("/files/upload"))
                        .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                        .POST(HttpRequest.BodyPublishers.ofByteArray(multipartBody))
                        .build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        UploadSummary summary = KekropJson.readValue(response.body(), UploadSummary.class);
        assertThat(summary.title()).isEqualTo("my upload");
        assertThat(summary.fileName()).isEqualTo("note.txt");
        assertThat(summary.size()).isEqualTo("file body".getBytes(StandardCharsets.UTF_8).length);
    }

    // Pins WEB-E2E-SAMPLE-10.
    @Test
    void postingAnUnsupportedContentTypeToTheUploadRouteIs415() throws Exception {
        HttpResponse<String> response = client.send(HttpRequest.newBuilder(uri("/files/upload"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{}"))
                        .build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(415);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json; charset=UTF-8");
        assertThat(response.body()).contains("\"status\":415");
        assertThat(ProblemBodies.code(response.body())).isEqualTo("UNSUPPORTED_MEDIA_TYPE");
        assertThat(ProblemBodies.hasErrors(response.body())).isFalse();
    }

    // Pins WEB-E2E-SAMPLE-10.
    @Test
    void getOnADownloadRouteStreamsTheFileWithItsOwnContentTypeAndDisposition() throws Exception {
        HttpResponse<String> response = client.send(HttpRequest.newBuilder(uri("/files/download")).build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("text/plain; charset=UTF-8");
        assertThat(response.headers().firstValue("Content-Disposition")).hasValue("attachment; filename=\"greeting.txt\"");
        assertThat(response.body()).isEqualTo("the downloaded file's own content");
    }

    // Pins WEB-E2E-SAMPLE-10.
    @Test
    void headOnADownloadRouteReportsTheTrueLengthWithNoBody() throws Exception {
        HttpResponse<String> response = client.send(
                HttpRequest.newBuilder(uri("/files/download")).method("HEAD", HttpRequest.BodyPublishers.noBody()).build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Length"))
                .hasValue(String.valueOf("the downloaded file's own content".getBytes(StandardCharsets.UTF_8).length));
        assertThat(response.body()).isEmpty();
    }
}
