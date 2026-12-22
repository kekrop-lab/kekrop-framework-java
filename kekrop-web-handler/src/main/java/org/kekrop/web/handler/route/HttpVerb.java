package org.kekrop.web.handler.route;

import org.jetbrains.annotations.NotNull;

/**
 * The seven HTTP verbs {@code kekrop-web}'s route annotations declare,
 * paired with the qualified names of the annotation type and its {@code @Repeatable} container that
 * carry it. Both names are read structurally, matched by name only — this handler never classloads
 * {@code org.kekrop.web.Get}/{@code Post}/... (the same annotation-name-matching discipline every
 * handler in this framework follows, {@code AGENTS.md} "Architecture of Record").
 *
 * <p>{@code HEAD} and {@code OPTIONS} carry their own explicit verb annotation here even though the
 * design also derives an automatic response for each ({@code HEAD} from {@code GET}, {@code OPTIONS}
 * from the whole route table) — a consumer's own {@code @Head}/{@code @Options} on the same path
 * cancels the automatic one. This type builds the route table only; the
 * automatic-response generation is out of its scope (see WEB-HANDLER-ROUTETABLE-3).
 */
public enum HttpVerb {
    GET("org.kekrop.web.Get", "org.kekrop.web.Get$List"),
    POST("org.kekrop.web.Post", "org.kekrop.web.Post$List"),
    PUT("org.kekrop.web.Put", "org.kekrop.web.Put$List"),
    PATCH("org.kekrop.web.Patch", "org.kekrop.web.Patch$List"),
    DELETE("org.kekrop.web.Delete", "org.kekrop.web.Delete$List"),
    OPTIONS("org.kekrop.web.Options", "org.kekrop.web.Options$List"),
    HEAD("org.kekrop.web.Head", "org.kekrop.web.Head$List");

    /**
     * Verbs a body-carrying {@code @Body} parameter is never legal on without {@code @Nullable}
     * (error list: "two {@code @Body} parameters, or {@code @Body} on a body-less verb
     * ... without {@code @Nullable}") — {@code GET}/{@code HEAD}/{@code DELETE}/{@code OPTIONS}.
     */
    private static final java.util.Set<HttpVerb> BODY_LESS =
            java.util.EnumSet.of(GET, HEAD, DELETE, OPTIONS);

    /**
     * Verbs the Build WARNING ("{@code @Body} on {@code GET}/{@code HEAD}") names specifically — a
     * narrower set than {@link #BODY_LESS}: a browser's {@code fetch} physically refuses to attach a
     * body to these two, whether or not the parameter is {@code @Nullable}, so the warning fires
     * independently of the mandatory/optional ERROR check above.
     */
    private static final java.util.Set<HttpVerb> BODY_WARNED = java.util.EnumSet.of(GET, HEAD);

    @NotNull private final String annotationQName;

    @NotNull private final String listAnnotationQName;

    HttpVerb(@NotNull String annotationQName, @NotNull String listAnnotationQName) {
        this.annotationQName = annotationQName;
        this.listAnnotationQName = listAnnotationQName;
    }

    /**
     * The qualified name of this verb's own annotation type (e.g. {@code org.kekrop.web.Get}).
     *
     * @return the annotation type's qualified name
     */
    @NotNull
    public String annotationQName() {
        return annotationQName;
    }

    /**
     * The qualified name of this verb's {@code @Repeatable} container (e.g.
     * {@code org.kekrop.web.Get$List}) — how the compiler represents two or more occurrences of the
     * same verb annotation on one method.
     *
     * @return the container annotation type's qualified name
     */
    @NotNull
    public String listAnnotationQName() {
        return listAnnotationQName;
    }

    /**
     * Whether this verb gives {@code @Body} no defined semantics ({@code GET}/{@code HEAD}/{@code
     * DELETE}/{@code OPTIONS}): a proxy may strip such a body and a
     * browser's own {@code fetch} physically refuses to send one.
     *
     * @return {@code true} if a request body is not legal on this verb without {@code @Nullable}
     */
    public boolean isBodyLess() {
        return BODY_LESS.contains(this);
    }

    /**
     * Whether a {@code @Body} parameter on this verb earns the Build WARNING regardless of
     * {@code @Nullable} — {@code GET}/{@code HEAD} only.
     *
     * @return {@code true} if this verb is one the {@code @Body}-on-{@code GET}/{@code HEAD} warning
     *         names specifically
     */
    public boolean warnsOnBody() {
        return BODY_WARNED.contains(this);
    }
}
