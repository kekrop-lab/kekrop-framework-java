package org.kekrop.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declares the HTTP status code a thrown exception maps to ({@code WEB-ERROR-1}).
 *
 * <p><b>The failure half of the two response paths.</b> A route handler method's failure path is
 * always an exception; the response status it produces comes from {@code @StatusCode} on that
 * exception's own class — never guessed, never defaulted, and never read off {@link Status @Status}
 * (which is the unrelated, success-path annotation). An exception with no {@code @StatusCode} anywhere
 * in its hierarchy is a {@code 500}, logged in full, with nothing leaking into the response body.
 *
 * <p><b>Ready-made exceptions.</b> This module ships one exception per common failure, each already
 * carrying its own {@code @StatusCode}: {@link KekropNotFoundException} (404), {@link
 * KekropBadRequestException} (400), {@link KekropUnauthorizedException} (401), {@link
 * KekropForbiddenException} (403), {@link KekropConflictException} (409), {@link
 * KekropTooManyRequestsException} (429). A consumer's own exception class carries this annotation the
 * same way.
 *
 * <p><b>Not {@code @Inherited}.</b> This framework never reads an annotation through Java's runtime
 * {@code @Inherited} reflection mechanism — every annotation is read structurally, straight from a
 * class's own compiled bytecode ({@code AGENTS.md} "Architecture of Record" — annotations are
 * structural, matched by name, never by classloading). A subclass of one of the ready-made exceptions
 * above (or of a consumer's own {@code @StatusCode}-carrying exception) that wants its own recognized
 * status must therefore declare {@code @StatusCode} itself; whether {@code kekrop-web-handler} also
 * walks a thrown class's own superclass chain to resolve one is that handler's own build-time
 * concern, not a guarantee this annotation makes on its own.
 *
 * <p>Retained at {@link RetentionPolicy#CLASS}; only build-time handlers read it ({@code WEB-STRUCTURE-4}).
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.CLASS)
public @interface StatusCode {

    /**
     * The HTTP status code the annotated exception class maps to.
     *
     * @return the mapped status code
     */
    int value();
}
