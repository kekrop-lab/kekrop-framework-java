package org.kekrop.web.handler.route;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameter;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.enum_.KekropEnum;
import org.kekrop.model.ast.class_.interface_.KekropInterface;
import org.kekrop.model.ast.class_.record.KekropRecord;
import org.kekrop.model.ast.field.KekropField;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.typearg.KekropTypeArgument;

/**
 * Recognises and validates a {@code @Variants} union (WEB-HANDLER-VARIANTS-1..5): the one place that reads
 * {@code @Variants} and {@code @Variant} from the model, matched by qualified name, so the route table, the body check
 * and the OpenAPI/AsyncAPI generators agree on what a union is and a malformed one is refused the same way
 * wherever the build first meets it.
 *
 * <p>Every refusal is a {@link RouteTableException} naming the union and the offending type or member. Stateless
 * and thread-safe.
 */
final class UnionSupport {

    static final String VARIANTS_QNAME = "org.kekrop.web.Variants";
    static final String VARIANT_QNAME = "org.kekrop.web.Variant";
    private static final String LIST_QNAME = "java.util.List";

    private UnionSupport() {}

    /** One variant of a union: its tag and its record. */
    record Variant(@NotNull String tag, @NotNull KekropRecord type) {}

    /** A validated union: the annotated interface, its discriminator name and its variants in permits order. */
    record Union(
            @NotNull KekropClass<?> type, @NotNull String by, @NotNull List<Variant> variants) {

        /** The variant {@code record} is, matched by qualified name, or {@code null} when it is none of this union's. */
        @Nullable
        Variant variantOf(@NotNull KekropClass<?> record) {
            for (Variant variant : variants) {
                if (variant.type().getQName().equals(record.getQName())) {
                    return variant;
                }
            }
            return null;
        }

        /** The tags in permits order. */
        @NotNull
        List<String> tags() {
            List<String> tags = new ArrayList<>();
            for (Variant variant : variants) {
                tags.add(variant.tag());
            }
            return tags;
        }
    }

    /** Whether {@code type} carries {@code @Variants}, whatever kind of type it is (a wrong kind is refused later). */
    static boolean isAnnotated(@Nullable KekropClass<?> type) {
        return type != null && find(type.getAnnotationMap(), VARIANTS_QNAME) != null;
    }

    /**
     * Validates {@code annotated} as a union and reads it.
     *
     * @param annotated a type that carries {@code @Variants}, never {@code null}
     * @param resolver  resolves a qualified type name to its model, {@code null} if unknown; never {@code null} itself
     * @return the union, never {@code null}
     * @throws RouteTableException when the union is malformed (WEB-HANDLER-VARIANTS-2..5)
     */
    @NotNull
    static Union resolve(
            @NotNull KekropClass<?> annotated, @NotNull Function<String, KekropClass<?>> resolver) {
        String name = annotated.getQName();
        if (!(annotated instanceof KekropInterface)
                || !annotated.getModifierList().contains(KekropModifier.SEALED)) {
            throw new RouteTableException(
                    "@Variants type "
                            + name
                            + " must be a sealed interface (WEB-HANDLER-VARIANTS-2)");
        }
        String by = stringParameter(find(annotated.getAnnotationMap(), VARIANTS_QNAME), "by");
        if (by == null || by.isBlank()) {
            throw new RouteTableException(
                    "@Variants type "
                            + name
                            + " has a blank discriminator name 'by'"
                            + " (WEB-HANDLER-VARIANTS-2)");
        }
        List<Variant> variants = new ArrayList<>();
        Map<String, String> typeByTag = new LinkedHashMap<>();
        for (KekropComplexType permitted : annotated.getPermittedSubclassList()) {
            KekropClass<?> subtype = resolver.apply(permitted.getName());
            if (subtype == null) {
                throw new RouteTableException(
                        "@Variants type "
                                + name
                                + ": the permitted subtype "
                                + permitted.getName()
                                + " is not known to this build (WEB-HANDLER-VARIANTS-1)");
            }
            if (!(subtype instanceof KekropRecord record)) {
                throw new RouteTableException(
                        "@Variants type "
                                + name
                                + ": the permitted subtype "
                                + subtype.getQName()
                                + " is not a record; a variant is a record, never a class or a"
                                + " sub-interface (WEB-HANDLER-VARIANTS-3)");
            }
            KekropAnnotation variant = find(record.getAnnotationMap(), VARIANT_QNAME);
            if (variant == null) {
                throw new RouteTableException(
                        "@Variants type "
                                + name
                                + ": the permitted record "
                                + record.getQName()
                                + " carries no @Variant (WEB-HANDLER-VARIANTS-3)");
            }
            String tag = stringParameter(variant, "value");
            if (tag == null || tag.isBlank()) {
                throw new RouteTableException(
                        "@Variants type "
                                + name
                                + ": the permitted record "
                                + record.getQName()
                                + " has a blank @Variant tag (WEB-HANDLER-VARIANTS-3)");
            }
            String earlier = typeByTag.put(tag, record.getQName());
            if (earlier != null) {
                throw new RouteTableException(
                        "@Variants type "
                                + name
                                + ": the tag '"
                                + tag
                                + "' is carried by both "
                                + earlier
                                + " and "
                                + record.getQName()
                                + " (WEB-HANDLER-VARIANTS-3)");
            }
            checkOtherUnions(name, record, resolver);
            checkMembers(name, by, record);
            variants.add(new Variant(tag, record));
        }
        return new Union(annotated, by, variants);
    }

    /**
     * The union a variant record belongs to: the first {@code @Variants} interface the record implements,
     * validated. A record that has no {@code @Variant}, or implements no such interface, belongs to none, and
     * a record that implements two is refused when the first of them is resolved
     * (WEB-HANDLER-VARIANTS-5).
     *
     * @param dto      the type to look up, never {@code null}; anything but a record carrying {@code @Variant}
     *                 gives {@code null}
     * @param resolver resolves a qualified type name to its model, {@code null} if unknown; never {@code null} itself
     * @return the union, or {@code null} when {@code dto} is not a variant record
     * @throws RouteTableException when the union found is malformed
     */
    @Nullable
    static Union unionOf(
            @NotNull KekropClass<?> dto, @NotNull Function<String, KekropClass<?>> resolver) {
        if (!(dto instanceof KekropRecord record)
                || find(record.getAnnotationMap(), VARIANT_QNAME) == null) {
            return null;
        }
        for (KekropComplexType implemented : record.getInterfaceList()) {
            KekropClass<?> candidate = resolver.apply(implemented.getName());
            if (isAnnotated(candidate)) {
                return resolve(candidate, resolver);
            }
        }
        return null;
    }

    /**
     * Refuses every malformed union reachable from {@code type}: through {@code List} elements, type arguments,
     * the members of a DTO and the members of the variants of a union (WEB-HANDLER-VARIANTS-1).
     *
     * @param type     the declared type of a body, a response or a message, never {@code null}
     * @param resolver resolves a qualified type name to its model, {@code null} if unknown; never {@code null} itself
     * @throws RouteTableException when a union reached is malformed
     */
    static void checkReachable(
            @NotNull KekropType type, @NotNull Function<String, KekropClass<?>> resolver) {
        walk(type, resolver, new HashSet<>());
    }

    private static void walk(
            @NotNull KekropType type,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull Set<String> visited) {
        if (!(type instanceof KekropComplexType complex)) {
            return;
        }
        for (KekropTypeArgument argument : complex.getArgumentList()) {
            walk(argument.getType(), resolver, visited);
        }
        String name = complex.getName();
        if (LIST_QNAME.equals(name) || OpenApiFragmentGenerator.isKnownScalar(name)) {
            return;
        }
        KekropClass<?> resolved = resolver.apply(name);
        if (resolved == null) {
            return;
        }
        // @Variants is checked before the enum exit: an annotated enum is refused, never read as an
        // enum.
        if (isAnnotated(resolved)) {
            if (visited.add(name)) {
                for (Variant variant : resolve(resolved, resolver).variants()) {
                    walkMembers(variant.type(), resolver, visited);
                }
            }
            return;
        }
        if (resolved instanceof KekropEnum) {
            return;
        }
        if (OpenApiFragmentGenerator.isDtoLike(resolved)) {
            walkMembers(resolved, resolver, visited);
        }
    }

    private static void walkMembers(
            @NotNull KekropClass<?> dto,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull Set<String> visited) {
        // Once per type, so a self-referencing DTO ends the walk.
        if (!visited.add(dto.getQName())) {
            return;
        }
        for (KekropField field : dto.getFieldMap().values()) {
            if (!field.isStatic()) {
                walk(field.getType(), resolver, visited);
            }
        }
    }

    /** A record permitted by two {@code @Variants} interfaces is ambiguous (WEB-HANDLER-VARIANTS-5). */
    private static void checkOtherUnions(
            @NotNull String union,
            @NotNull KekropRecord record,
            @NotNull Function<String, KekropClass<?>> resolver) {
        for (KekropComplexType implemented : record.getInterfaceList()) {
            if (implemented.getName().equals(union)) {
                continue;
            }
            if (isAnnotated(resolver.apply(implemented.getName()))) {
                throw new RouteTableException(
                        "record "
                                + record.getQName()
                                + " is a variant of both @Variants types "
                                + union
                                + " and "
                                + implemented.getName()
                                + "; its tag and discriminator would be ambiguous"
                                + " (WEB-HANDLER-VARIANTS-5)");
            }
        }
    }

    /** A variant member whose JSON name is the discriminator would collide with it (WEB-HANDLER-VARIANTS-4). */
    private static void checkMembers(
            @NotNull String union, @NotNull String by, @NotNull KekropRecord record) {
        String naming = JacksonNames.namingStrategyOf(record);
        for (KekropField field : record.getFieldMap().values()) {
            if (field.isStatic() || MemberBinding.isIgnored(record, field)) {
                continue;
            }
            if (MemberBinding.jsonNames(record, field, naming).contains(by)) {
                throw new RouteTableException(
                        "@Variants type "
                                + union
                                + ": the variant "
                                + record.getQName()
                                + " declares the member '"
                                + field.getName()
                                + "' whose JSON name equals the discriminator '"
                                + by
                                + "' (WEB-HANDLER-VARIANTS-4)");
            }
        }
    }

    @Nullable
    private static KekropAnnotation find(
            @NotNull ReadOnlyKekropAnnotationMap map, @NotNull String qName) {
        for (KekropComplexType type : map.keySet()) {
            if (type.getName().equals(qName)) {
                return map.get(type);
            }
        }
        return null;
    }

    @Nullable
    private static String stringParameter(
            @Nullable KekropAnnotation annotation, @NotNull String key) {
        if (annotation == null) {
            return null;
        }
        KekropAnnotationParameter parameter = annotation.getValues().get(key);
        return parameter != null && parameter.getValue() instanceof String s ? s : null;
    }
}
