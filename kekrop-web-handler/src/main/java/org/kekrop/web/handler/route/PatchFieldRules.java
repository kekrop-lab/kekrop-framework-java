package org.kekrop.web.handler.route;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.enum_.KekropEnum;
import org.kekrop.model.ast.class_.record.KekropRecord;
import org.kekrop.model.ast.field.KekropField;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.typearg.KekropTypeArgument;

/**
 * The build-time placement rules of {@code org.kekrop.web.PatchField} (WEB-HANDLER-PATCHFIELD-1, -2, -3): the one
 * place that decides where the tri-state member may appear, so the route table, the socket generator and the
 * interceptor binding refuse a misplaced one the same way.
 *
 * <p>A {@code PatchField<T>} is allowed only as the declared type of a non-{@code @Nullable} component of a record
 * that is reached in a JSON request body, at any depth, with exactly one type argument. Every other use is a
 * {@link RouteTableException} naming the site (the route or the socket callback), the type at fault and the rule.
 * Two entry points express the two cases: {@link #checkBody} for a JSON body, {@link #checkAbsent} for every type
 * that must hold no {@code PatchField}; a multipart body is such a type, so the caller picks {@link #checkAbsent}
 * for it. Stateless and thread-safe.
 */
final class PatchFieldRules {

    static final String PATCH_FIELD_QNAME = "org.kekrop.web.PatchField";
    private static final String LIST_QNAME = "java.util.List";

    private static final String BODY_RULE =
            "PatchField is allowed only as the declared type of a record component of a"
                    + " DTO reached in a JSON request body (WEB-HANDLER-PATCHFIELD-1)";
    private static final String ELSEWHERE_RULE =
            "PatchField exists only in a JSON request body (a response, a refusal,"
                    + " a socket message, a parameter and a parameter group have no absent-versus-null state to carry,"
                    + " WEB-HANDLER-PATCHFIELD-3)";

    private PatchFieldRules() {}

    /**
     * Whether {@code type} is a {@code PatchField}, with or without a type argument.
     *
     * @param type the type to test, never {@code null}
     * @return {@code true} for {@code PatchField}, raw or parameterised
     */
    static boolean isPatchField(@NotNull KekropType type) {
        return type instanceof KekropComplexType complex
                && PATCH_FIELD_QNAME.equals(complex.getName());
    }

    /**
     * The type a member is read, bound and described as: {@code T} for a {@code PatchField<T>} member, the type
     * itself for any other (WEB-HANDLER-PATCHFIELD-1). A raw {@code PatchField} never reaches a generator, the
     * build refused it; given one, this method returns it unchanged.
     *
     * @param memberType the declared type of a record component or field, never {@code null}
     * @return the value type, never {@code null}
     */
    @NotNull
    static KekropType valueTypeOf(@NotNull KekropType memberType) {
        if (isPatchField(memberType)
                && ((KekropComplexType) memberType).getArgumentList().size() == 1) {
            return ((KekropComplexType) memberType).getArgumentList().getFirst().getType();
        }
        return memberType;
    }

    /**
     * Refuses a misplaced {@code PatchField} anywhere {@code bodyType}, the type of a JSON request body, reaches.
     * The body type itself may not be a {@code PatchField}; each DTO reached is walked once, so a self-referencing
     * one terminates.
     *
     * @param site     the route or interceptor text the message is reported under, never {@code null}
     * @param root     what {@code bodyType} is ("the @Body parameter 'x'"), never {@code null}
     * @param bodyType the declared type of the body, never {@code null}
     * @param resolver resolves a qualified type name to its model, {@code null} if unknown; never {@code null} itself
     * @throws RouteTableException when a {@code PatchField} is the body type, a component of a plain class, a
     *                             {@code @Nullable} or raw component, or a type argument other than a component's
     *                             own type (WEB-HANDLER-PATCHFIELD-2)
     */
    static void checkBody(
            @NotNull String site,
            @NotNull String root,
            @NotNull KekropType bodyType,
            @NotNull Function<String, KekropClass<?>> resolver) {
        new Walk(site, root, true, resolver).type(bodyType, null);
    }

    /**
     * Refuses every {@code PatchField} anywhere {@code type} reaches: for a type that is not a JSON request body (a
     * response, a refusal record, a socket message, a parameter, a parameter group member).
     *
     * @param site     the route or socket callback text the message is reported under, never {@code null}
     * @param root     what {@code type} is ("the return type"), never {@code null}
     * @param type     the type to walk, never {@code null}
     * @param resolver resolves a qualified type name to its model, {@code null} if unknown; never {@code null} itself
     * @throws RouteTableException when a {@code PatchField} is reached, as a component or in any other place
     *                             (WEB-HANDLER-PATCHFIELD-3)
     */
    static void checkAbsent(
            @NotNull String site,
            @NotNull String root,
            @NotNull KekropType type,
            @NotNull Function<String, KekropClass<?>> resolver) {
        new Walk(site, root, false, resolver).type(type, null);
    }

    /** One walk over the types a root type reaches; each DTO is visited once, so a self-referencing one ends it. */
    private static final class Walk {

        private final @NotNull String site;
        private final @NotNull String root;
        private final boolean body;
        private final @NotNull Function<String, KekropClass<?>> resolver;
        private final @NotNull Set<String> visited = new HashSet<>();

        Walk(
                @NotNull String site,
                @NotNull String root,
                boolean body,
                @NotNull Function<String, KekropClass<?>> resolver) {
            this.site = site;
            this.root = root;
            this.body = body;
            this.resolver = resolver;
        }

        /** Walks {@code type}; a {@code PatchField} reached here is never a record component's own type. */
        void type(@NotNull KekropType type, @Nullable KekropClass<?> owner) {
            if (!(type instanceof KekropComplexType complex)) {
                return;
            }
            if (isPatchField(complex)) {
                String how =
                        owner == null
                                ? "the type "
                                        + text(complex)
                                        + " is a PatchField where no record component is declared"
                                : "the type "
                                        + text(complex)
                                        + " is used as a type argument or a type of '"
                                        + owner.getQName()
                                        + "' other than a record component's own type";
                throw refuse(how);
            }
            for (KekropTypeArgument argument : complex.getArgumentList()) {
                type(argument.getType(), owner);
            }
            String name = complex.getName();
            if (LIST_QNAME.equals(name) || OpenApiFragmentGenerator.isKnownScalar(name)) {
                return;
            }
            KekropClass<?> resolved = resolver.apply(name);
            if (resolved == null) {
                return;
            }
            if (UnionSupport.isAnnotated(resolved)) {
                if (visited.add(name)) {
                    for (UnionSupport.Variant variant :
                            UnionSupport.resolve(resolved, resolver).variants()) {
                        members(variant.type());
                    }
                }
                return;
            }
            if (resolved instanceof KekropEnum) {
                return;
            }
            if (OpenApiFragmentGenerator.isDtoLike(resolved)) {
                members(resolved);
            }
        }

        private void members(@NotNull KekropClass<?> dto) {
            if (!visited.add(dto.getQName())) {
                return;
            }
            for (KekropField field : dto.getFieldMap().values()) {
                if (field.isStatic()) {
                    continue;
                }
                KekropType fieldType = field.getType();
                if (!(fieldType instanceof KekropComplexType patch) || !isPatchField(patch)) {
                    type(fieldType, dto);
                    continue;
                }
                component(dto, field, patch);
            }
        }

        /** A member declared {@code PatchField}: allowed only in a body record, non-nullable, with one argument. */
        private void component(
                @NotNull KekropClass<?> dto,
                @NotNull KekropField field,
                @NotNull KekropComplexType patch) {
            String member = "the member '" + field.getName() + "' of '" + dto.getQName() + "'";
            if (!body) {
                throw refuse(member + " is a PatchField");
            }
            if (!(dto instanceof KekropRecord)) {
                throw refuse(
                        member
                                + " is a PatchField of a plain class, which would bind to null when absent");
            }
            if (OpenApiFragmentGenerator.isNullableMember(dto, field)) {
                throw refuse(
                        member
                                + " is a @Nullable PatchField; it is never null, its state says absent or cleared");
            }
            if (patch.getArgumentList().size() != 1) {
                throw refuse(member + " is a raw PatchField without a type argument");
            }
            type(patch.getArgumentList().getFirst().getType(), dto);
        }

        @NotNull
        private RouteTableException refuse(@NotNull String problem) {
            return new RouteTableException(
                    site
                            + ": "
                            + problem
                            + ", found in "
                            + root
                            + " — "
                            + (body ? BODY_RULE : ELSEWHERE_RULE));
        }
    }

    /** {@code name<arg, ...>} as the source spells it, for a message. */
    @NotNull
    private static String text(@NotNull KekropType type) {
        if (!(type instanceof KekropComplexType complex) || complex.getArgumentList().isEmpty()) {
            return "'" + type.getName() + "'";
        }
        StringBuilder text = new StringBuilder("'").append(complex.getName()).append('<');
        boolean first = true;
        for (KekropTypeArgument argument : complex.getArgumentList()) {
            text.append(first ? "" : ", ").append(argument.getType().getName());
            first = false;
        }
        return text.append(">'").toString();
    }
}
