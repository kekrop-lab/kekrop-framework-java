package org.kekrop.web.core.document;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Assembles this application's generated API document(s) from the per-(controller &times; verb)
 * fragments {@code kekrop-web-handler} writes onto the classpath under {@code META-INF/kekrop/} — the
 * document-level concern {@code OpenApiFragmentGenerator}'s own javadoc explicitly defers to this class
 * ({@code WEB-CORE-DOCUMENT-1}).
 *
 * <p><b>Two scope boundaries, both deliberate.</b> This class
 * generates nothing — the fragments already exist on the classpath by the time it runs, written by
 * {@code kekrop-web-handler} at build time. And it serves nothing over HTTP — that is {@link
 * org.kekrop.web.core.server.KekropWeb}'s concern, which calls this class to obtain the bytes it serves.
 * Every method here also runs with no server started at all, so a CI step wanting the merged document as a plain file can call it
 * directly, with no framework startup of any kind.
 *
 * <p>Two document kinds are wired: {@link #assembleOpenApi(ClassLoader, String, String)} and
 * {@link #assembleAsyncApi(ClassLoader, String, String)}, the latter merging the AsyncAPI
 * fragments {@code kekrop-web-handler}'s {@code SocketAsyncApiGenerator} writes (WEB-HANDLER-ASYNCAPI-1).
 * {@link FragmentScanner} is generic over the resource prefix; {@link FragmentMerger} has a sibling merge
 * entry point per document kind ({@link FragmentMerger#mergeAsyncApi(java.util.List, String, String)}
 * for AsyncAPI) that shares its tag-dedup and component-section-dedup rules with the OpenAPI merge, not
 * a second, independently written merge engine.
 *
 * <p><b>Title and version come from the caller.</b> Both methods take the {@code info.title} and
 * {@code info.version} as arguments and apply no default of their own: the defaults and the blank-value
 * rejection belong to {@code KekropWebConfig} (WEB-CORE-CONFIG-14), so a CI step calling this class
 * without a server states them explicitly (WEB-CORE-DOCUMENT-21).
 *
 * <p>Serializes through the one shared {@link DocumentJson#MAPPER} this package uses for all its
 * generic JSON-tree work ({@code WEB-CORE-DOCUMENT-9}) — never {@code
 * org.kekrop.web.core.json.KekropJson}, which has no tree API, and never a second mapper instance of
 * its own.
 */
public final class ApiDocumentAssembler {

    /** Where {@code OpenApiFragmentGenerator} registers every OpenAPI fragment. */
    public static final String OPENAPI_RESOURCE_PREFIX = "META-INF/kekrop/openapi/";

    /** Where {@code SocketAsyncApiGenerator} registers every AsyncAPI fragment. */
    public static final String ASYNCAPI_RESOURCE_PREFIX = "META-INF/kekrop/asyncapi/";

    private ApiDocumentAssembler() {}

    /**
     * Assembles the whole application's OpenAPI document from every fragment found on {@code
     * classLoader}'s own classpath under {@link #OPENAPI_RESOURCE_PREFIX}.
     *
     * @param classLoader the classloader whose classpath is scanned, never {@code null}
     * @param title       the {@code info.title} of the document, never {@code null}; the caller applies
     *                    the default ({@code KekropWebConfig#apiDocumentTitle()}), this class none and
     *                    does not check it for blankness
     * @param version     the {@code info.version} of the document, never {@code null}; likewise
     * @return the merged document, UTF-8 JSON bytes — starting {@code "openapi": "3.1.1"} and
     *         {@code info}, with an empty {@code paths} when no fragment exists on the classpath, never
     *         {@code null}; a fresh array on every call
     * @throws NullPointerException      if {@code classLoader}, {@code title} or {@code version} is
     *                                    {@code null}
     * @throws ApiDocumentMergeException if a found fragment is malformed, if two fragments declare the
     *                                    same (path, verb) pair, or if a {@code components.schemas}
     *                                    name collides with differing content, or a tag name is declared
     *                                    differently
     */
    public static byte @NotNull [] assembleOpenApi(
            @NotNull ClassLoader classLoader, @NotNull String title, @NotNull String version) {
        Objects.requireNonNull(classLoader, "classLoader");
        List<Fragment> fragments = FragmentScanner.scan(classLoader, OPENAPI_RESOURCE_PREFIX);
        ObjectNode merged = FragmentMerger.merge(fragments, title, version);
        return serialize(merged);
    }

    /**
     * Assembles the whole application's AsyncAPI document from every fragment found on {@code
     * classLoader}'s own classpath under {@link #ASYNCAPI_RESOURCE_PREFIX} — the sibling of
     * {@link #assembleOpenApi(ClassLoader, String, String)}, mirroring its own mechanics exactly: the same
     * {@link FragmentScanner}, only a fragment shape and a merge entry point ({@link
     * FragmentMerger#mergeAsyncApi(List, String, String)}) differ.
     *
     * @param classLoader the classloader whose classpath is scanned, never {@code null}
     * @param title       the {@code info.title} of the document, never {@code null}; no default here and
     *                    the value is not checked for blankness
     * @param version     the {@code info.version} of the document, never {@code null}; likewise
     * @return the merged document, UTF-8 JSON bytes — starting {@code "asyncapi": "3.1.0"} and
     *         {@code info}, with an empty {@code channels} when no fragment exists on the classpath,
     *         never {@code null}; a fresh array on every call
     * @throws NullPointerException      if {@code classLoader}, {@code title} or {@code version} is
     *                                    {@code null}
     * @throws ApiDocumentMergeException if a found fragment is malformed, if two fragments declare the
     *                                    same channel id or channel address, or the same operation id,
     *                                    or if a {@code components.schemas}/{@code components.messages}
     *                                    name collides with differing content, or a tag name is declared
     *                                    differently
     */
    public static byte @NotNull [] assembleAsyncApi(
            @NotNull ClassLoader classLoader, @NotNull String title, @NotNull String version) {
        Objects.requireNonNull(classLoader, "classLoader");
        List<Fragment> fragments = FragmentScanner.scan(classLoader, ASYNCAPI_RESOURCE_PREFIX);
        ObjectNode merged = FragmentMerger.mergeAsyncApi(fragments, title, version);
        return serialize(merged);
    }

    private static byte @NotNull [] serialize(@NotNull ObjectNode merged) {
        try {
            return DocumentJson.MAPPER.writeValueAsBytes(merged);
        } catch (JsonProcessingException e) {
            // writeValueAsBytes only fails on a value Jackson cannot introspect (a bean
            // serialization
            // error); a JsonNode tree this class's own FragmentMerger built is always writable.
            throw new ApiDocumentMergeException("failed to serialize the merged document.", e);
        }
    }
}
