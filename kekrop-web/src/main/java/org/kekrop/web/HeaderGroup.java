package org.kekrop.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks an interface as a <b>request-header group</b> ({@code WEB-GROUP-13}): every one of its
 * methods is bound to an inbound request header, declared per member via {@link Header @Header}.
 *
 * <p><b>Why a group, not a bare scalar parameter.</b> Everything a route handler method receives that
 * is not the request body arrives as an interface group, each carrying its own source marker
 * ({@link PathGroup @PathGroup}/{@link QueryGroup @QueryGroup}/{@code @HeaderGroup}/{@link
 * CookieGroup @CookieGroup}). The consumer declares the interface; {@code kekrop-web-handler}
 * generates the implementation that reads the actual request. There is deliberately no raw-access
 * escape hatch — no map of all request headers is ever exposed; a header the group does not name is
 * simply not reachable, which turns a missing binding into a build error instead of a silently-ignored
 * header.
 *
 * <p><b>Composition.</b> A group interface may {@code extends} another group interface (e.g. a shared
 * authorization-header group extended by several endpoint-specific groups), but only a group of the
 * <em>same</em> source — a {@code @HeaderGroup} may only extend another {@code @HeaderGroup}. A
 * member-name conflict between two extended parents is a build-time error: Java's own type system
 * cannot catch it, since the method signatures agree and only the binding differs.
 *
 * <p><b>Member types.</b> A {@code String} member receives the whole header value; a {@code List}
 * member receives the items split at every unquoted comma without knowing the header, so use it only for
 * list-shaped headers ({@code WEB-GROUP-9}, {@code WEB-GROUP-14}).
 *
 * <p>The compiler flag {@code -parameters} is never required ({@code WEB-GROUP-7}).
 *
 * <p>Retained at {@link RetentionPolicy#CLASS}; only build-time handlers read it ({@code WEB-STRUCTURE-4}).
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.CLASS)
public @interface HeaderGroup {}
