package org.kekrop.web.core.document;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The one plain Jackson {@link ObjectMapper} this package's own fragment-merge machinery shares
 * ({@code WEB-CORE-DOCUMENT-9}). {@link FragmentMerger} and
 * {@link ApiDocumentAssembler} both need generic JSON-tree access ({@code readTree}, {@code
 * createObjectNode}) that {@code org.kekrop.web.core.json.KekropJson} (WEB-CORE-JSON-11) does not expose — a second
 * mapper genuinely is needed here, but exactly ONE for the whole package, never one per class.
 *
 * <p>This mapper carries none of {@code KekropJson}'s own DTO-facing configuration (the {@code
 * java.time} module, {@code NON_NULL} inclusion, unknown-field tolerance): it never touches a DTO, only
 * round-tripping the plain JSON tree {@code OpenApiFragmentGenerator} already wrote and this package
 * re-assembles — a job a default {@link ObjectMapper} does correctly with no configuration at all.
 */
final class DocumentJson {

    static final ObjectMapper MAPPER = new ObjectMapper();

    private DocumentJson() {}
}
