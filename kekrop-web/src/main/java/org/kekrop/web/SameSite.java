package org.kekrop.web;

/**
 * The {@code SameSite} attribute of an outbound cookie ({@link ResponseCookie}), one of the three
 * values the {@code Set-Cookie} header itself recognizes.
 *
 * <p>{@link ResponseCookie}'s builder defaults to {@link #LAX} ({@code WEB-RESPONSE-7}).
 */
public enum SameSite {

    /**
     * The cookie is withheld from every cross-site request, including a top-level navigation that
     * follows a link from another site. The strictest, least convenient setting.
     */
    STRICT,

    /**
     * The cookie is withheld from a cross-site subrequest (e.g. an image or an {@code iframe}), but is
     * still sent on a top-level cross-site navigation (e.g. following a link). This module's default.
     */
    LAX,

    /**
     * The cookie is sent on every request regardless of site, including a cross-site subrequest. A
     * browser requires {@code Secure} to be set together with this value; {@link ResponseCookie}'s
     * builder does not enforce that pairing itself — the cookie still reaches the wire, and an
     * unpaired combination is simply dropped by the receiving browser.
     */
    NONE
}
