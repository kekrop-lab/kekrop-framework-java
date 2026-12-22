package org.kekrop.it.web;

/**
 * Echoes back the length of the {@code data} the handler actually received — proving, on
 * the accepted-body scenarios, that the whole body reached the handler rather than merely that the
 * status code was {@code 200}.
 */
public record BodyCapResult(int length) {
}
