package org.kekrop.web.core.document;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Merges a set of API-document fragments into one document, walking the tree rather than concatenating
 * text — endpoints merge structurally ({@code WEB-CORE-DOCUMENT-2}).
 * Pure and classpath-free: every scenario is a hand-written {@link Fragment} list, which is what lets
 * this class's own tests run with no {@link FragmentScanner} or {@link ClassLoader} involved at all.
 *
 * <p><b>Two document shapes, two entry points, shared merge rules wherever the shape actually agrees.</b>
 * {@link #merge(List, String, String)} merges the per-(controller &times; verb) OpenAPI fragment shape
 * (WEB-HANDLER-OPENAPI-1); {@link #mergeAsyncApi(List, String, String)} merges the per-{@code
 * @Socket}-class AsyncAPI fragment shape (WEB-HANDLER-ASYNCAPI-1, {@code channels}/{@code
 * tags}/{@code components.schemas}+{@code components.messages}). The tag dedup rule and the generic
 * "dedup by identical content, hard-error on differing content" component-section rule
 * ({@link #mergeComponentSection}) are the SAME code path for both documents, not two copies — only the
 * structural top-level merge (routes vs. channels) differs between the two shapes.
 *
 * <p><b>The four merge rules, and how this class applies them:</b>
 * <ol>
 *   <li><b>Endpoints merge structurally.</b> Two fragments naming the same path land under one
 *       path-item node, keyed by the HTTP verb each fragment owns. A duplicate (path, verb) pair
 *       declared by two DIFFERENT fragments is a defect (the build-time cross-controller check
 *       already rejects this inside one application build) — this class still fails loudly, naming
 *       both fragments, rather than letting one silently overwrite the other.</li>
 *   <li><b>Schemas de-duplicate by name.</b> {@code OpenApiFragmentGenerator} does not populate
 *       {@code components.schemas} today, so this class treats the section as a generic pass-through:
 *       whenever a fragment DOES carry {@code components.schemas}, each entry's own key is trusted,
 *       never computed or rewritten here, to already be unique by structure (derived from the DTO's
 *       fully qualified class name) — this class only unions the maps that carry one, by that key.</li>
 *   <li><b>A schema name collision whose content differs is a hard {@link ApiDocumentMergeException}</b>
 *       naming the schema and both fragments — never a silent pick that would make the produced
 *       document depend on classpath ordering.</li>
 *   <li><b>A schema name collision whose content is identical collapses silently</b> — the ordinary
 *       case, the same DTO referenced by several routes.</li>
 * </ol>
 *
 * <p><b>{@code tags} apply the identical collision rule, for the identical reason:
 * a tag's own {@code name} is the producer's SIMPLE controller class name, never an FQN</b> — uniqueness
 * derived rather than structural (see rule 2 above), so two DIFFERENT controllers in two packages
 * genuinely can share one tag name. An identical
 * {@code name} with identical content (every legitimate producer invocation for the SAME controller,
 * across each of its own verbs) collapses silently; an identical {@code name} with DIFFERING content —
 * two distinct controllers whose simple names collide — is a hard {@link ApiDocumentMergeException}
 * naming the tag and both fragments, never a silent drop of one description.
 *
 * <p>Uses one shared, unconfigured {@link com.fasterxml.jackson.databind.ObjectMapper}
 * ({@link DocumentJson#MAPPER}) for generic JSON-tree access — never {@code
 * org.kekrop.web.core.json.KekropJson} (WEB-CORE-JSON-11), which exposes no tree API, and never a second instance of
 * its own (this class and {@link ApiDocumentAssembler} share the one in {@link DocumentJson}).
 */
final class FragmentMerger {

    /** The OpenAPI specification version every merged OpenAPI document declares (WEB-CORE-DOCUMENT-6). */
    static final String OPENAPI_VERSION = "3.1.1";

    /** The AsyncAPI specification version every merged AsyncAPI document declares (WEB-CORE-DOCUMENT-6). */
    static final String ASYNCAPI_VERSION = "3.1.0";

    private FragmentMerger() {}

    @NotNull
    private static ObjectNode putInfo(
            @NotNull ObjectNode document, @NotNull String title, @NotNull String version) {
        ObjectNode info = document.putObject("info");
        info.put("title", title);
        info.put("version", version);
        return info;
    }

    /**
     * Merges OpenAPI fragments into one document, with the shared rules described in the class Javadoc.
     *
     * @param fragments every fragment to merge, in any order — never {@code null}, possibly empty
     * @param title     the {@code info.title}, supplied by the caller; no default is applied here
     * @param version   the {@code info.version}, supplied by the caller; no default is applied here
     * @return the merged document: {@code openapi}, {@code info}, then {@code paths} (empty when
     *         {@code fragments} is empty), with a
     *         {@code "tags"} array and/or a {@code "components"/"schemas"} object added only when at
     *         least one fragment actually carried one — never {@code null}
     * @throws ApiDocumentMergeException if a fragment is not a well-formed JSON object, if two
     *                                    fragments declare the same (path, verb) pair, or if a {@code
     *                                    components.schemas} name or a tag name collides with
     *                                    differing content
     */
    @NotNull
    static ObjectNode merge(
            @NotNull List<Fragment> fragments, @NotNull String title, @NotNull String version) {
        Objects.requireNonNull(fragments, "fragments");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(version, "version");

        ObjectNode mergedPaths = DocumentJson.MAPPER.createObjectNode();
        Map<String, String> pathVerbOrigin = new LinkedHashMap<>();
        Map<String, JsonNode> tags = new LinkedHashMap<>();
        Map<String, String> tagOrigin = new LinkedHashMap<>();
        Map<String, JsonNode> schemas = new LinkedHashMap<>();
        Map<String, String> schemaOrigin = new LinkedHashMap<>();

        for (Fragment fragment : fragments) {
            JsonNode root = parse(fragment);
            mergePaths(fragment, root, mergedPaths, pathVerbOrigin);
            mergeTags(fragment, root.get("tags"), tags, tagOrigin);
            mergeComponentSection(fragment, root, "schemas", "schema", schemas, schemaOrigin);
        }

        // Member order is fixed - spec version, info, then the merged sections - so the served
        // bytes stay
        // deterministic (WEB-CORE-DOCUMENT-6, -12, -16). A fragment's own info is never read, hence
        // dropped.
        ObjectNode merged = DocumentJson.MAPPER.createObjectNode();
        merged.put("openapi", OPENAPI_VERSION);
        putInfo(merged, title, version);
        merged.set("paths", mergedPaths);
        if (!tags.isEmpty()) {
            ArrayNode tagArray = merged.putArray("tags");
            tags.values().forEach(tagArray::add);
        }
        if (!schemas.isEmpty()) {
            ObjectNode components = merged.putObject("components");
            ObjectNode schemasNode = components.putObject("schemas");
            schemas.forEach(schemasNode::set);
        }
        return merged;
    }

    /**
     * Merges the AsyncAPI fragment shape (WEB-HANDLER-ASYNCAPI-1:
     * {@code {"channels": {"<id>": {"address": ...}}, "operations": {...}}} plus operation {@code tags} and {@code
     * components}/{@code schemas}+{@code messages}, AsyncAPI 3.1.0) into one document —
     * {@link #merge(List, String, String)}'s sibling,
     * sharing its tag-dedup and component-section-dedup rules verbatim ({@link #mergeTags}, {@link
     * #mergeComponentSection}) rather than re-deriving them.
     *
     * <p><b>Channels merge like a route, not like a schema/tag/message: a duplicate channel address is
     * ALWAYS a hard error, even when both fragments declare identical content</b> — the same rule {@link
     * #mergePaths} already applies to a duplicate (path, verb) pair, and for the identical reason: one
     * fragment already carries a channel's WHOLE content (address/messages/parameters, not a partial
     * contribution the way an OpenAPI fragment contributes one verb of a shared path), so two fragments
     * naming the same address can only mean two {@code @Socket} classes declaring the same address —
     * never a legitimate, mergeable overlap.
     *
     * <p><b>{@code components.messages} dedups exactly like {@code components.schemas}</b> ({@link
     * #mergeComponentSection}): a message id (e.g. {@code "in:join"}, or the fixed {@code "SocketError"}
     * every fragment contributes, {@code SocketAsyncApiGenerator}'s own javadoc) is NOT namespaced by
     * socket class, so the same id legitimately recurs, byte-for-byte, across every fragment that
     * declares it — dedup on identical content, hard error on differing content.
     *
     * @param fragments every AsyncAPI fragment to merge, in any order — never {@code null}, possibly
     *                  empty
     * @param title     the {@code info.title}, supplied by the caller; no default is applied here
     * @param version   the {@code info.version}, supplied by the caller; no default is applied here
     * @return the merged document: {@code asyncapi}, {@code info} ({@code title}, {@code version}, and
     *         {@code tags} only when an operation declared one), then {@code channels} (empty when
     *         {@code fragments} is empty), with a {@code "components"} object ({@code schemas}/{@code
     *         messages}, each present only when at least one fragment actually carried one) — never
     *         {@code null}
     * @throws ApiDocumentMergeException if a fragment is not a well-formed JSON object, if two fragments
     *                                    declare the same channel address, channel id or operation id, if a
     *                                    fragment is in the 2.x shape, or if a {@code
     *                                    components.schemas}/{@code components.messages} name collides
     *                                    with differing content
     */
    @NotNull
    static ObjectNode mergeAsyncApi(
            @NotNull List<Fragment> fragments, @NotNull String title, @NotNull String version) {
        Objects.requireNonNull(fragments, "fragments");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(version, "version");

        ObjectNode mergedChannels = DocumentJson.MAPPER.createObjectNode();
        Map<String, String> channelOrigin = new LinkedHashMap<>();
        Map<String, String> addressOrigin = new LinkedHashMap<>();
        ObjectNode mergedOperations = DocumentJson.MAPPER.createObjectNode();
        Map<String, String> operationOrigin = new LinkedHashMap<>();
        Map<String, JsonNode> tags = new LinkedHashMap<>();
        Map<String, String> tagOrigin = new LinkedHashMap<>();
        Map<String, JsonNode> schemas = new LinkedHashMap<>();
        Map<String, String> schemaOrigin = new LinkedHashMap<>();
        Map<String, JsonNode> messages = new LinkedHashMap<>();
        Map<String, String> messageOrigin = new LinkedHashMap<>();

        for (Fragment fragment : fragments) {
            JsonNode root = parse(fragment);
            mergeChannels(fragment, root, mergedChannels, channelOrigin, addressOrigin);
            mergeOperations(fragment, root, mergedOperations, operationOrigin, tags, tagOrigin);
            mergeComponentSection(fragment, root, "schemas", "schema", schemas, schemaOrigin);
            mergeComponentSection(fragment, root, "messages", "message", messages, messageOrigin);
        }

        // Member order is fixed - spec version, info, then the merged sections
        // (WEB-CORE-DOCUMENT-6).
        ObjectNode merged = DocumentJson.MAPPER.createObjectNode();
        merged.put("asyncapi", ASYNCAPI_VERSION);
        ObjectNode info = putInfo(merged, title, version);
        if (!tags.isEmpty()) {
            // AsyncAPI 3.x allows no root-level tags: the de-duplicated definitions live in
            // info.tags,
            // after title and version (WEB-CORE-DOCUMENT-4, -21).
            ArrayNode tagArray = info.putArray("tags");
            tags.values().forEach(tagArray::add);
        }
        merged.set("channels", mergedChannels);
        if (!mergedOperations.isEmpty()) {
            merged.set("operations", mergedOperations);
        }
        if (!schemas.isEmpty() || !messages.isEmpty()) {
            ObjectNode components = merged.putObject("components");
            if (!schemas.isEmpty()) {
                ObjectNode schemasNode = components.putObject("schemas");
                schemas.forEach(schemasNode::set);
            }
            if (!messages.isEmpty()) {
                ObjectNode messagesNode = components.putObject("messages");
                messages.forEach(messagesNode::set);
            }
        }
        return merged;
    }

    @NotNull
    private static JsonNode parse(@NotNull Fragment fragment) {
        JsonNode root;
        try {
            root = DocumentJson.MAPPER.readTree(fragment.content());
        } catch (IOException e) {
            throw new ApiDocumentMergeException(
                    "fragment '" + fragment.name() + "' is not valid JSON.", e);
        }
        if (root == null || !root.isObject()) {
            throw new ApiDocumentMergeException(
                    "fragment '" + fragment.name() + "' must be a JSON object at its top level.");
        }
        return root;
    }

    private static void mergePaths(
            @NotNull Fragment fragment,
            @NotNull JsonNode root,
            @NotNull ObjectNode mergedPaths,
            @NotNull Map<String, String> pathVerbOrigin) {
        JsonNode paths = root.get("paths");
        if (paths == null) {
            return;
        }
        requireObject(fragment, paths, "paths");
        paths.properties()
                .forEach(pathEntry -> {
                    String path = pathEntry.getKey();
                    JsonNode pathItem = pathEntry.getValue();
                    requireObject(fragment, pathItem, "paths['" + path + "']");
                    JsonNode existingPathItem = mergedPaths.get(path);
                    ObjectNode mergedPathItem =
                            existingPathItem instanceof ObjectNode existing
                                    ? existing
                                    : mergedPaths.putObject(path);
                    pathItem.properties()
                            .forEach(verbEntry -> {
                                String verb = verbEntry.getKey();
                                String key = path + " " + verb.toUpperCase(Locale.ROOT);
                                String existingOrigin =
                                        pathVerbOrigin.putIfAbsent(key, fragment.name());
                                if (existingOrigin != null) {
                                    throw new ApiDocumentMergeException(
                                            "duplicate route "
                                                    + verb.toUpperCase(Locale.ROOT)
                                                    + " "
                                                    + path
                                                    + ": declared by both '"
                                                    + existingOrigin
                                                    + "' and '"
                                                    + fragment.name()
                                                    + "'.");
                                }
                                mergedPathItem.set(verb, verbEntry.getValue());
                            });
                });
    }

    private static void mergeTags(
            @NotNull Fragment fragment,
            @Nullable JsonNode tagArray,
            @NotNull Map<String, JsonNode> tags,
            @NotNull Map<String, String> tagOrigin) {
        if (tagArray == null || !tagArray.isArray()) {
            return;
        }
        for (JsonNode tag : tagArray) {
            JsonNode nameNode = tag.get("name");
            if (nameNode == null) {
                continue;
            }
            String name = nameNode.asText();
            JsonNode existing = tags.get(name);
            if (existing == null) {
                tags.put(name, tag);
                tagOrigin.put(name, fragment.name());
                continue;
            }
            if (!existing.equals(tag)) {
                throw new ApiDocumentMergeException(
                        "tag '"
                                + name
                                + "' is declared differently by '"
                                + tagOrigin.get(name)
                                + "' and '"
                                + fragment.name()
                                + "'.");
            }
        }
    }

    /**
     * The AsyncAPI 2.x operation member a channel used to hold. Named only to REFUSE a 2.x-shaped
     * fragment (WEB-CORE-DOCUMENT-18); this module never writes it.
     */
    private static final String LEGACY_PUBLISH_MEMBER = "publish";

    /** The other AsyncAPI 2.x operation member; same refusal-only role as {@link #LEGACY_PUBLISH_MEMBER}. */
    private static final String LEGACY_SUBSCRIBE_MEMBER = "subscribe";

    private static final List<String> LEGACY_OPERATION_MEMBERS =
            List.of(LEGACY_PUBLISH_MEMBER, LEGACY_SUBSCRIBE_MEMBER);

    private static void mergeChannels(
            @NotNull Fragment fragment,
            @NotNull JsonNode root,
            @NotNull ObjectNode mergedChannels,
            @NotNull Map<String, String> channelOrigin,
            @NotNull Map<String, String> addressOrigin) {
        JsonNode channels = root.get("channels");
        if (channels == null) {
            return;
        }
        requireObject(fragment, channels, "channels");
        channels.properties()
                .forEach(entry -> {
                    String id = entry.getKey();
                    JsonNode channel = entry.getValue();
                    requireObject(fragment, channel, "channels['" + id + "']");
                    for (String legacyMember : LEGACY_OPERATION_MEMBERS) {
                        if (channel.has(legacyMember)) {
                            throw new ApiDocumentMergeException(
                                    "fragment '"
                                            + fragment.name()
                                            + "': channel '"
                                            + id
                                            + "' is in the AsyncAPI 2.x shape (it holds '"
                                            + legacyMember
                                            + "'); only the 3.1.0 shape is merged — the fragment was written by a"
                                            + " kekrop-web-handler older than this kekrop-web-core.");
                        }
                    }
                    String existingIdOrigin = channelOrigin.putIfAbsent(id, fragment.name());
                    if (existingIdOrigin != null) {
                        throw new ApiDocumentMergeException(
                                "duplicate channel id '"
                                        + id
                                        + "': declared by both '"
                                        + existingIdOrigin
                                        + "' and '"
                                        + fragment.name()
                                        + "'.");
                    }
                    JsonNode address = channel.get("address");
                    // A missing, null or non-string address would let two channels bypass the
                    // duplicate-address
                    // rule, so it is refused (WEB-CORE-DOCUMENT-20); the generator always writes
                    // one.
                    if (address == null || !address.isTextual()) {
                        throw new ApiDocumentMergeException(
                                "fragment '"
                                        + fragment.name()
                                        + "': channel '"
                                        + id
                                        + "' must carry an 'address' that is a JSON string.");
                    }
                    String existingAddressOrigin =
                            addressOrigin.putIfAbsent(address.asText(), fragment.name());
                    if (existingAddressOrigin != null) {
                        throw new ApiDocumentMergeException(
                                "duplicate channel '"
                                        + address.asText()
                                        + "': declared by both '"
                                        + existingAddressOrigin
                                        + "' and '"
                                        + fragment.name()
                                        + "'.");
                    }
                    mergedChannels.set(id, channel);
                });
    }

    private static void mergeOperations(
            @NotNull Fragment fragment,
            @NotNull JsonNode root,
            @NotNull ObjectNode mergedOperations,
            @NotNull Map<String, String> operationOrigin,
            @NotNull Map<String, JsonNode> tags,
            @NotNull Map<String, String> tagOrigin) {
        JsonNode operations = root.get("operations");
        if (operations == null) {
            return;
        }
        requireObject(fragment, operations, "operations");
        operations
                .properties()
                .forEach(entry -> {
                    String id = entry.getKey();
                    requireObject(fragment, entry.getValue(), "operations['" + id + "']");
                    String existingOrigin = operationOrigin.putIfAbsent(id, fragment.name());
                    if (existingOrigin != null) {
                        throw new ApiDocumentMergeException(
                                "duplicate operation id '"
                                        + id
                                        + "': declared by both '"
                                        + existingOrigin
                                        + "' and '"
                                        + fragment.name()
                                        + "'.");
                    }
                    // Tags live on the operations in 3.x; their definitions are de-duplicated by
                    // name (the
                    // WEB-CORE-DOCUMENT-3 rule) into info.tags.
                    mergeTags(fragment, entry.getValue().get("tags"), tags, tagOrigin);
                    mergedOperations.set(id, entry.getValue());
                });
    }

    /**
     * Generic {@code components.<sectionKey>} merge: dedup by name/id on identical content, hard error
     * on differing content — {@link #merge(List, String, String)}'s own OpenAPI {@code components.schemas} rule and
     * {@link #mergeAsyncApi(List, String, String)}'s AsyncAPI {@code components.schemas}/{@code components.messages}
     * rule are the SAME call to this one method, never two independently-written copies.
     *
     * @param sectionKey the JSON property name under {@code components} (e.g. {@code "schemas"})
     * @param itemLabel  the singular noun used in a collision's error message (e.g. {@code "schema"})
     */
    private static void mergeComponentSection(
            @NotNull Fragment fragment,
            @NotNull JsonNode root,
            @NotNull String sectionKey,
            @NotNull String itemLabel,
            @NotNull Map<String, JsonNode> target,
            @NotNull Map<String, String> origin) {
        JsonNode components = root.get("components");
        if (components == null) {
            return;
        }
        requireObject(fragment, components, "components");
        JsonNode sectionNode = components.get(sectionKey);
        if (sectionNode == null) {
            return;
        }
        requireObject(fragment, sectionNode, "components." + sectionKey);
        sectionNode
                .properties()
                .forEach(entry -> {
                    String name = entry.getKey();
                    JsonNode content = entry.getValue();
                    JsonNode existing = target.get(name);
                    if (existing == null) {
                        target.put(name, content);
                        origin.put(name, fragment.name());
                        return;
                    }
                    if (!existing.equals(content)) {
                        throw new ApiDocumentMergeException(
                                itemLabel
                                        + " '"
                                        + name
                                        + "' is declared differently by '"
                                        + origin.get(name)
                                        + "' and '"
                                        + fragment.name()
                                        + "'.");
                    }
                });
    }

    private static void requireObject(
            @NotNull Fragment fragment, @NotNull JsonNode node, @NotNull String field) {
        if (!node.isObject()) {
            throw new ApiDocumentMergeException(
                    "fragment '" + fragment.name() + "': '" + field + "' must be a JSON object.");
        }
    }
}
