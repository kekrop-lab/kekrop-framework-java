package org.kekrop.web.core.route;

/**
 * The HTTP verbs this route table knows how to select on.
 *
 * <p>This is the {@code kekrop-web-core} module's own copy of the verb set — deliberately not a type
 * borrowed from {@code kekrop-web} (the annotation surface). The route table is a plain runtime
 * structure, populated from whatever data a caller hands it; it never imports an annotation type, so
 * that a build-time reader (in {@code kekrop-web-handler}) can populate a {@link RouteTable}
 * without this module ever depending on the thing being read.
 */
public enum HttpVerb {
    GET,
    POST,
    PUT,
    PATCH,
    DELETE,
    OPTIONS,
    HEAD
}
