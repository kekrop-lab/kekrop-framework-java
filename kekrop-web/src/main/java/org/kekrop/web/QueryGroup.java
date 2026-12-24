package org.kekrop.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks an interface as a <b>query-parameter group</b> ({@code WEB-GROUP-8}): every one of its
 * methods is bound to a query-string key,
 * declared per member via {@link Query @Query}.
 *
 * <p><b>Why a group, not a bare scalar parameter.</b> Everything a route handler method receives that
 * is not the request body arrives as an interface group, each carrying its own source marker
 * ({@link PathGroup @PathGroup}/{@code @QueryGroup}/{@link HeaderGroup @HeaderGroup}/{@link
 * CookieGroup @CookieGroup}). The consumer declares the interface; {@code kekrop-web-handler}
 * generates the implementation that reads the actual request. There is deliberately no raw-access
 * escape hatch — an unnamed query key is simply not reachable, which turns a missing binding into a
 * build error instead of a silently-ignored parameter.
 *
 * <p><b>Composition.</b> A group interface may {@code extends} another group interface (e.g. a shared
 * pagination group extended by several endpoint-specific groups), but only a group of the <em>same</em>
 * source — a {@code @QueryGroup} may only extend another {@code @QueryGroup}. A member-name conflict
 * between two extended parents is a build-time error: Java's own type system cannot catch it, since
 * the method signatures agree and only the binding differs.
 *
 * <p><b>Optionality and repetition.</b> Each method's own {@code @Nullable} marks it optional; {@link
 * Query#def()} supplies a build-time-parsed default instead. A {@code List<T>} method is always
 * optional (an absent key gives an empty list), and a {@link Query#def()} on it is ignored. Its return type reads a
 * repeated query key ({@code ids=1}, {@code ids=2}, ...); comma-joined or bracket-suffixed forms
 * ({@code ids=1,2,3}, {@code ids[]=}) are deliberately not standards and are not supported. Unknown
 * query parameters not named by any method are simply ignored, never an error.
 *
 * <p><b>No {@code -parameters} requirement.</b> A group's own methods carry their names in the class
 * file unconditionally (an interface method is a named member, not a synthesized method parameter), so
 * the compiler's {@code -parameters} flag is never required.
 *
 * <p>Retained at {@link RetentionPolicy#CLASS}; only build-time handlers read it ({@code WEB-STRUCTURE-4}).
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.CLASS)
public @interface QueryGroup {}
