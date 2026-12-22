package org.kekrop.web;

/**
 * The build-time contract a consumer implements to react to their own marker annotation on a
 * controller class, method or parameter ({@code WEB-INTERCEPTOR-5}).
 *
 * <p><b>What this interface is for, stated plainly: it exists to carry the produced type {@code T} in
 * its own generic signature</b> — the one build-time fact readable directly off
 * {@code Interceptor<T>} itself, since the model carries a class's generic signature. Every other
 * build-time fact an interceptor declares —
 * which marker it serves, its ordering relative to others — moved to {@link Intercepts @Intercepts}
 * (see below for why); this interface therefore carries no members of its own, but it is not vestigial:
 * {@code kekrop-web-handler} reads {@code T} straight off the implementing class's own signature to
 * know what to thread into the parameter carrying this interceptor's marker.
 *
 * <p><b>Placement carries intent.</b> The consumer's own marker annotation, wired to one {@code
 * Interceptor<T>} implementation, is placed:
 * <ul>
 *     <li>on a <b>parameter</b> — the interceptor ran and the handler method needs its produced
 *         value ({@code @Secured User user}); the produced value {@code T} lands in that parameter;</li>
 *     <li>on the <b>method or class</b> — the interceptor ran but nobody needs a value (logging, rate
 *         limiting, or a check whose only outcome is "did it throw").</li>
 * </ul>
 * Runs at most once per request however many places its marker annotation appears (the motivating
 * shape: the marker on the class for every method, plus once more on the one parameter that needs the
 * produced identity — one run still reaches both places).
 *
 * <p><b>Which interceptor serves a marker, and that interceptor's ordering, are declared by
 * {@link Intercepts @Intercepts} on the marker annotation's own declaration — not by a method of this
 * interface, and not on the interceptor class either, and this is worth explaining rather than merely
 * stating, since neither a method of this interface nor the naive placement works.</b>
 * The owned-marker and ordering facts cannot be returned from this interface's own method bodies. A
 * build-time fact returned from a method body is unreadable here: this framework builds no AST for an existing method body — a recorded, load-bearing
 * limit ({@code AGENTS.md} "Architecture of Record") — so nothing walks into that body to read what it
 * returns. The two apparent escapes are both closed by design: classloading the interceptor to call
 * the method anyway is forbidden, since it is the consumer's own code and the engine never classloads
 * user code, only reads it structurally via the JDK Class-File API; and enumerating candidate classes to call instead is
 * not something {@code Context} offers — it exposes only {@code currentClass()}, {@code
 * neighbor(exact qName)}, {@code editNeighbor}, {@code createClass} and {@code registerResource}, none
 * of which discovers a class from nothing. Moving the declaration to an annotation on the
 * <em>interceptor</em> class would repeat the same defect in a different shape: the build-time walk
 * that needs this fact is dispatched from a controller, discovers a <em>marker</em> annotation there,
 * and has no name for the interceptor to look one up by — only {@code @Intercepts} on the marker's own
 * declaration puts the fact where the lookup can actually reach it, in one {@code neighbor(exact
 * qName)} call on a name the walk already holds. See {@code @Intercepts}'s own javadoc for the two
 * facts it carries, and {@code WEB-INTERCEPTOR-6} for the binding rule.
 *
 * <p><b>{@code before(...)} is not a literal method of this interface either — deliberately, and for a
 * different reason than the marker/ordering above.</b> Every concrete implementation also declares its
 * own {@code before(...)} method, whose parameter list is <em>not</em> fixed here: it is bound exactly
 * like a route handler method's own parameters — interface groups ({@link PathGroup @PathGroup}/
 * {@link QueryGroup @QueryGroup}/{@link HeaderGroup @HeaderGroup}/{@link CookieGroup @CookieGroup}),
 * {@link Body @Body}, {@link ClientIp @ClientIp} — and Java has no way to express an abstract method
 * whose parameter list varies per implementor while still being an overridable interface member.
 * {@code kekrop-web-handler} therefore discovers and validates each implementation's own
 * {@code before(...)} structurally, the same way it reads a route handler method's parameter list, and
 * generates a direct call to it — never through a fixed interface dispatch. {@code T} is
 * this method's declared return type, read off this interface's own generic signature, which the model
 * does carry: the produced value threaded into whichever parameter carries this interceptor's own
 * marker annotation, or ignored when the marker sits on a method/class instead.
 *
 * <p><b>Refusal is a thrown exception.</b> {@code before(...)} refuses the request by throwing; the
 * response status comes from {@link StatusCode @StatusCode} on the thrown exception's class, the same
 * mechanism a route handler method's own failure path uses — no separate refusal channel exists.
 *
 * <p><b>No "after" stage.</b> Post-handler work is the consumer's own code, inside their own route
 * handler method body — not to be confused with {@link Intercepts#after() @Intercepts.after()} above,
 * which orders interceptors relative to each other before the handler ever runs; this bullet is about
 * there being no post-handler callback stage at all.
 */
public interface Interceptor<T> {}
