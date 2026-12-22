package org.kekrop.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks an interface as an <b>inbound-cookie group</b> ({@code WEB-GROUP-11}): every one of its
 * methods is bound to a cookie present on the
 * request, declared per member via {@link Cookie @Cookie}.
 *
 * <p><b>Inbound only, and always a plain {@code String}.</b> A group method's return type is
 * {@code String} or {@code @Nullable String} (optional). Setting an <em>outbound</em> cookie on the
 * response is a separate surface: {@link ResponseCookie} attached through {@link Response#cookie
 * Response.cookie(...)}, never this annotation.
 *
 * <p><b>Why a group, not a bare scalar parameter.</b> Everything a route handler method receives that
 * is not the request body arrives as an interface group, each carrying its own source marker
 * ({@link PathGroup @PathGroup}/{@link QueryGroup @QueryGroup}/{@link HeaderGroup @HeaderGroup}/
 * {@code @CookieGroup}). The consumer declares the interface; {@code kekrop-web-handler} generates the
 * implementation that reads the actual request. There is deliberately no raw-access escape hatch — a
 * cookie the group does not name is simply not reachable, which turns a missing binding into a build
 * error instead of a silently-ignored cookie.
 *
 * <p><b>Composition.</b> A group interface may {@code extends} another group interface, but only a
 * group of the <em>same</em> source — a {@code @CookieGroup} may only extend another
 * {@code @CookieGroup}. A member-name conflict between two extended parents is a build-time error:
 * Java's own type system cannot catch it, since the method signatures agree and only the binding
 * differs.
 *
 * <p>The compiler flag {@code -parameters} is never required ({@code WEB-GROUP-7}).
 *
 * <p>Retained at {@link RetentionPolicy#CLASS}; only build-time handlers read it ({@code WEB-STRUCTURE-4}).
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.CLASS)
public @interface CookieGroup {}
