package org.kekrop.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks an interface as a <b>path-parameter group</b> ({@code WEB-GROUP-12}): every one of its
 * methods is bound to a path-template segment
 * of the route it is used on.
 *
 * <p><b>Why a group, not a bare scalar parameter.</b> Everything a route handler method receives that
 * is not the request body arrives as an interface group, each carrying its own source marker
 * ({@code @PathGroup}/{@link QueryGroup @QueryGroup}/{@link HeaderGroup @HeaderGroup}/{@link
 * CookieGroup @CookieGroup}). The consumer declares the interface; {@code kekrop-web-handler}
 * generates the implementation that reads the actual request (the same "declare the contract, let the
 * build generate the body" shape {@code kekrop-database}'s entity contract already uses). There is
 * deliberately no raw-access escape hatch — a path parameter the group does not name is simply not
 * reachable, which turns a missing binding into a build error instead of a silently-ignored path
 * segment.
 *
 * <p><b>Composition.</b> A group interface may {@code extends} another group interface (e.g. a shared
 * pagination group extended by several endpoint-specific groups), but only a group of the <em>same</em>
 * source — a {@code @PathGroup} may only extend another {@code @PathGroup}. A member-name conflict
 * between two extended parents is a build-time error: Java's own type system cannot catch it, since
 * the method signatures agree and only the binding differs.
 *
 * <p>The compiler flag {@code -parameters} is never required ({@code WEB-GROUP-7}).
 *
 * <p>This annotation itself carries no members — it is a pure marker naming <em>which</em> source an
 * interface's methods are read against; how each individual method is bound is the concern of {@code
 * kekrop-web-handler}, reading the group interface's own method signatures directly (no per-member
 * annotation is required inside a {@code @PathGroup} interface: every method is, by definition, a path
 * parameter).
 *
 * <p>Retained at {@link RetentionPolicy#CLASS}; only build-time handlers read it ({@code WEB-STRUCTURE-4}).
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.CLASS)
public @interface PathGroup {}
