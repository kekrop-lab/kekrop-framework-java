package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.kekrop.web.handler.route.DownloadFixtures.route;

import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The fragment of a route that does not return a {@code DownloadFile} is byte for byte what the generator wrote
 * before {@code @DownloadType} existed (Task #1062). The golden text below was taken from the generator as it was
 * before the feature; it stays green through the change and fails on any byte the change alters elsewhere.
 */
@DisplayName("Other routes keep their OpenAPI fragment")
class DownloadOtherRoutesUnchangedTest {

    /**
     * The fragment of a controller with a DTO route, a {@code void} route, an {@code Outcome} route with another
     * success body and a route returning a {@code List} of {@code DownloadFile}, which is no download.
     */
    private static final String GOLDEN =
            """
            {"paths":{"/g/item":{"get":{"operationId":"com.example.Golden#item(GET /g/item)","tags":["Golden"],"responses":{"200":{"description":"OK","content":{"application/json":{"schema":{"$ref":"#/components/schemas/com.example.Item"}}}},"500":{"description":"Internal Server Error","content":{"application/json":{"schema":{"type":"object","properties":{"status":{"type":"integer","format":"int32"},"title":{"type":"string"},"detail":{"type":"string"},"code":{"type":"string","enum":["INTERNAL_ERROR"]}}}}}}}}},"/g/nothing":{"get":{"operationId":"com.example.Golden#nothing(GET /g/nothing)","tags":["Golden"],"responses":{"204":{"description":"No Content"},"500":{"description":"Internal Server Error","content":{"application/json":{"schema":{"type":"object","properties":{"status":{"type":"integer","format":"int32"},"title":{"type":"string"},"detail":{"type":"string"},"code":{"type":"string","enum":["INTERNAL_ERROR"]}}}}}}}}},"/g/outcome":{"get":{"operationId":"com.example.Golden#outcome(GET /g/outcome)","tags":["Golden"],"responses":{"200":{"description":"OK","content":{"application/json":{"schema":{"$ref":"#/components/schemas/com.example.Item"}}}},"409":{"description":"Conflict","content":{"application/json":{"schema":{"oneOf":[{"$ref":"#/components/schemas/com.example.OutOfStock"},{"$ref":"#/components/schemas/com.example.PriceChanged"}]}}}},"500":{"description":"Internal Server Error","content":{"application/json":{"schema":{"type":"object","properties":{"status":{"type":"integer","format":"int32"},"title":{"type":"string"},"detail":{"type":"string"},"code":{"type":"string","enum":["INTERNAL_ERROR"]}}}}}}}}},"/g/files":{"get":{"operationId":"com.example.Golden#files(GET /g/files)","tags":["Golden"],"responses":{"200":{"description":"OK","content":{"application/json":{"schema":{"type":"array","items":{"$ref":"#/components/schemas/org.kekrop.web.DownloadFile"}}}}},"500":{"description":"Internal Server Error","content":{"application/json":{"schema":{"type":"object","properties":{"status":{"type":"integer","format":"int32"},"title":{"type":"string"},"detail":{"type":"string"},"code":{"type":"string","enum":["INTERNAL_ERROR"]}}}}}}}}}},"components":{"schemas":{"com.example.Item":{"type":"object","properties":{"name":{"type":"string"}},"required":["name"]},"com.example.OutOfStock":{"type":"object","properties":{"status":{"type":"integer","format":"int32"},"title":{"type":"string"},"detail":{"type":"string"},"code":{"type":"string","enum":["OUT_OF_STOCK"]},"sku":{"type":"string"},"left":{"type":"integer","format":"int32"}},"required":["status","title","detail","code","sku","left"]},"com.example.PriceChanged":{"type":"object","properties":{"status":{"type":"integer","format":"int32"},"title":{"type":"string"},"detail":{"type":"string"},"code":{"type":"string","enum":["PRICE_CHANGED"]},"current":{"type":"integer","format":"int64"}},"required":["status","title","detail","code","current"]},"org.kekrop.web.DownloadFile":{"type":"object","properties":{"fileName":{"type":"string"},"contentType":{"type":"string"},"size":{"type":"integer","format":"int64"},"content":{}},"required":["fileName","contentType","size","content"]}}}}\
            """;

    // Pins WEB-HANDLER-OPENAPI-33.
    @Test
    @DisplayName(
            "a DTO route, a void route, an Outcome of another body and a list of files keep their exact fragment")
    void theFragmentOfOtherRoutesIsByteForByteUnchanged(@TempDir Path dir) throws Exception {
        String fragment =
                DownloadFixtures.prepare(
                                dir,
                                "Golden",
                                route("item", "/g/item", "@NotNull Item"),
                                route("nothing", "/g/nothing", "void"),
                                route("outcome", "/g/outcome", "@NotNull Outcome<Item, Refusal>"),
                                route("files", "/g/files", "@NotNull java.util.List<DownloadFile>"))
                        .getFragmentText();

        assertThat(fragment).isEqualTo(GOLDEN);
    }

    // Pins WEB-HANDLER-OPENAPI-33.
    @Test
    @DisplayName(
            "a download route among them leaves the operations of the other routes as they were")
    void aDownloadRouteDoesNotChangeTheOperationOfItsNeighbours(@TempDir Path dir)
            throws Exception {
        String withDownload =
                DownloadFixtures.prepare(
                                dir,
                                "Golden",
                                route("item", "/g/item", "@NotNull Item"),
                                route("nothing", "/g/nothing", "void"),
                                route("outcome", "/g/outcome", "@NotNull Outcome<Item, Refusal>"),
                                route("files", "/g/files", "@NotNull java.util.List<DownloadFile>"),
                                route(
                                        "download",
                                        "/g/download",
                                        "@DownloadType(\"image/png\")",
                                        "@NotNull DownloadFile"))
                        .getFragmentText();

        String otherRoutes = GOLDEN.substring(0, GOLDEN.indexOf(",\"components\"") - 1);
        assertThat(withDownload).startsWith(otherRoutes);
    }
}
