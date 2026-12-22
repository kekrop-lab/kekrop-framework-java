package org.kekrop.web.handler.route;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.enum_.KekropEnum;
import org.kekrop.model.ast.class_.interface_.KekropInterface;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.record.KekropRecord;
import org.kekrop.model.ast.field.KekropField;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.array.KekropArrayType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.variable.KekropTypeVariable;
import org.kekrop.model.ast.type.wildcard.KekropWildcardType;
import org.kekrop.model.ast.typearg.KekropTypeArgument;
import org.kekrop.model.ast.typearg.KekropTypeArgumentBuilder;
import org.kekrop.model.ast.typearg.list.KekropTypeArgumentList;
import org.kekrop.web.handler.route.MemberBinding.Doubt;

/**
 * Refuses a body that reaches a JDK type the JSON mapper can never read or write (WEB-HANDLER-BODYTYPES-1,
 * -6). The mapper knows no {@code java.time} type beyond {@code Instant} and {@code LocalDate}, so such a body
 * would fail on every request.
 *
 * <p>A member is judged only when Jackson may bind it: a build must never refuse a body Jackson reads
 * (WEB-HANDLER-BODYTYPES-4, -7, -12). The limits of that decision are WEB-HANDLER-BODYTYPES-13. One instance
 * serves one walk and is not thread-safe.
 */
final class BodyTypeRefusals {

    /** The closed list of WEB-HANDLER-BODYTYPES-1 and -6. */
    private static final Set<String> REFUSED =
            Set.of(
                    "java.time.LocalDateTime",
                    "java.time.LocalTime",
                    "java.time.OffsetDateTime",
                    "java.time.OffsetTime",
                    "java.time.ZonedDateTime",
                    "java.time.Year",
                    "java.time.YearMonth",
                    "java.time.MonthDay",
                    "java.time.Duration",
                    "java.time.Period",
                    "java.time.ZoneId",
                    "java.time.ZoneOffset");

    private static final String JACKSON = "com.fasterxml.jackson.annotation.";
    private static final String JSON_SERIALIZE =
            "com.fasterxml.jackson.databind.annotation.JsonSerialize";

    /**
     * The names the {@code @JsonIgnoreProperties} and {@code @JsonIncludeProperties} of a member hide in the
     * type that member holds.
     *
     * @param ignored  the names hidden
     * @param included the only names not hidden, {@code null} when every name is included
     */
    private record Filter(@NotNull Set<String> ignored, @Nullable Set<String> included) {

        static final Filter NONE = new Filter(Set.of(), null);

        boolean hides(@NotNull List<String> names) {
            return names.stream().anyMatch(ignored::contains)
                    || included != null && !included.contains(names.getFirst());
        }
    }

    private final @NotNull String site;
    private final boolean response;

    /** The refusal record this walk judges, {@code null} in any other walk. */
    private @Nullable String refusalRecord;

    private final @NotNull Function<String, KekropClass<?>> resolver;
    private final @NotNull Set<String> visited = new HashSet<>();

    private BodyTypeRefusals(
            @NotNull String site,
            boolean response,
            @NotNull Function<String, KekropClass<?>> resolver) {
        this.site = site;
        this.response = response;
        this.resolver = resolver;
    }

    /**
     * Judges a request body or socket message type.
     *
     * @param site     what binds the body, named in the failure, never {@code null}
     * @param type     the declared body type, never {@code null}
     * @param resolver resolves a qualified type name to its model, {@code null} if unknown; never {@code null} itself
     * @throws RouteTableException when the body reaches a type the mapper can never read
     */
    static void checkRequest(
            @NotNull String site,
            @NotNull KekropType type,
            @NotNull Function<String, KekropClass<?>> resolver) {
        new BodyTypeRefusals(site, false, resolver).walk(type, Map.of(), "", Filter.NONE);
    }

    /**
     * Judges a declared response body type.
     *
     * @param site     the route, named in the failure, never {@code null}
     * @param type     the declared response body type, never {@code null}
     * @param resolver resolves a qualified type name to its model, {@code null} if unknown; never {@code null} itself
     * @throws RouteTableException when the body reaches a type the mapper can never write
     */
    static void checkResponse(
            @NotNull String site,
            @NotNull KekropType type,
            @NotNull Function<String, KekropClass<?>> resolver) {
        new BodyTypeRefusals(site, true, resolver).walk(type, Map.of(), "", Filter.NONE);
    }

    /**
     * Judges a refusal record of a route as a response body. The record itself is walked even where its
     * annotations would exempt another class as writing itself (WEB-HANDLER-BODYTYPES-7): one that does write
     * itself has already failed the build (WEB-HANDLER-OUTCOME-18).
     *
     * @param site     the route, named in the failure, never {@code null}
     * @param qName    the qualified name of the refusal record, never {@code null}
     * @param resolver resolves a qualified type name to its model, {@code null} if unknown; never {@code null} itself
     * @throws RouteTableException when the record reaches a type the mapper can never write
     */
    static void checkRefusal(
            @NotNull String site,
            @NotNull String qName,
            @NotNull Function<String, KekropClass<?>> resolver) {
        BodyTypeRefusals refusals = new BodyTypeRefusals(site, true, resolver);
        refusals.refusalRecord = qName;
        refusals.walk(
                new KekropComplexTypeBuilder().withQName(qName).build(), Map.of(), "", Filter.NONE);
    }

    /** Whether the response walk leaves out a class of this lineage because it writes itself. */
    private boolean isExemptAsSelfWriting(@NotNull List<KekropClass<?>> lineage) {
        return !lineage.getFirst().getQName().equals(refusalRecord)
                && selfWritingAnnotation(lineage, false) != null;
    }

    private void walk(
            @NotNull KekropType type,
            @NotNull Map<String, KekropType> substitution,
            @NotNull String path,
            @NotNull Filter filter) {
        switch (type) {
            case KekropTypeVariable variable -> {
                KekropType actual = substitution.get(variable.getName());
                if (actual != null) {
                    walk(actual, Map.of(), path, filter);
                }
            }
            case KekropArrayType array -> walk(array.getType(), substitution, path, filter);
            case KekropWildcardType wildcard -> {
                if (wildcard.getBoundType() == KekropWildcardType.BoundType.EXTENDS) {
                    walk(wildcard.getBound().getType(), substitution, path, filter);
                }
            }
            case KekropComplexType complex -> complex(complex, substitution, path, filter);
            default -> {}
        }
    }

    private void complex(
            @NotNull KekropComplexType type,
            @NotNull Map<String, KekropType> substitution,
            @NotNull String path,
            @NotNull Filter filter) {
        String name = type.getName();
        if (REFUSED.contains(name)) {
            throw refuse(name, path);
        }
        List<KekropType> arguments = new ArrayList<>();
        for (KekropTypeArgument argument : type.getArgumentList()) {
            arguments.add(ground(argument.getType(), substitution));
        }
        if (PatchFieldRules.isPatchField(type)) {
            arguments.forEach(argument -> walk(argument, Map.of(), path, filter));
            return;
        }
        if (OpenApiFragmentGenerator.isJdkName(name)) {
            container(name, arguments, path, filter);
            return;
        }
        KekropClass<?> resolved = resolver.apply(name);
        if (resolved == null) {
            return;
        }
        List<KekropClass<?>> lineage = MemberBinding.lineageOf(resolved, resolver);
        if (MemberBinding.classAnnotation(lineage, JACKSON + "JsonIgnoreType") != null
                || response && isExemptAsSelfWriting(lineage)) {
            return;
        }
        if (UnionSupport.isAnnotated(resolved)) {
            for (UnionSupport.Variant variant :
                    UnionSupport.resolve(resolved, resolver).variants()) {
                members(variant.type(), List.of(), path, filter);
            }
            return;
        }
        if (!(resolved instanceof KekropEnum) && OpenApiFragmentGenerator.isDtoLike(resolved)) {
            members(resolved, arguments, path, filter);
        }
    }

    /**
     * A type argument with the type variables replaced. An array and an upper-bounded wildcard stand for their
     * element, which the walk treats alike; so a type that grows only through arrays ends the walk.
     */
    @NotNull
    private static KekropType ground(
            @NotNull KekropType type, @NotNull Map<String, KekropType> substitution) {
        return switch (type) {
            case KekropArrayType array -> ground(array.getType(), substitution);
            case KekropWildcardType wildcard ->
                    wildcard.getBoundType() == KekropWildcardType.BoundType.EXTENDS
                            ? ground(wildcard.getBound().getType(), substitution)
                            : unknownType();
            case KekropTypeVariable variable -> {
                KekropType actual = substitution.get(variable.getName());
                yield actual != null ? actual : unknownType();
            }
            case KekropComplexType complex when !complex.getArgumentList().isEmpty() -> {
                List<KekropTypeArgument> arguments = new ArrayList<>();
                for (KekropTypeArgument argument : complex.getArgumentList()) {
                    arguments.add(
                            new KekropTypeArgumentBuilder(ground(argument.getType(), substitution))
                                    .build());
                }
                yield new KekropComplexTypeBuilder()
                        .withQName(complex.getName())
                        .withArgumentList(
                                KekropTypeArgumentList.of(
                                        arguments.toArray(new KekropTypeArgument[0])))
                        .build();
            }
            default -> type;
        };
    }

    @NotNull
    private static KekropType unknownType() {
        return new KekropComplexTypeBuilder().withQName("java.lang.Object").build();
    }

    /** A JDK type is entered only as a collection (its elements) or a map (its values). */
    private void container(
            @NotNull String name,
            @NotNull List<KekropType> arguments,
            @NotNull String path,
            @NotNull Filter filter) {
        if (arguments.isEmpty()) {
            return;
        }
        Class<?> jdk;
        try {
            jdk = Class.forName(name, false, ClassLoader.getPlatformClassLoader());
        } catch (ClassNotFoundException notLoadable) {
            return;
        }
        if (Map.class.isAssignableFrom(jdk)) {
            walk(arguments.getLast(), Map.of(), path, filter);
        } else if (Iterable.class.isAssignableFrom(jdk)) {
            arguments.forEach(argument -> walk(argument, Map.of(), path, filter));
        }
    }

    /**
     * The annotation {@code qName} as the mapper reads it from {@code map}: declared there or inside a bundle.
     *
     * @param firstWins which of two declarations the mapper takes: the first on a class, the later on a member
     * @param opened the bundles being looked into, so that one that holds itself ends
     */
    @Nullable
    private KekropAnnotation findThroughBundles(
            @NotNull ReadOnlyKekropAnnotationMap map,
            @NotNull String qName,
            boolean firstWins,
            @NotNull Set<String> opened) {
        KekropAnnotation found = null;
        for (KekropComplexType type : map.keySet()) {
            KekropAnnotation here = null;
            if (type.getName().equals(qName)) {
                here = map.get(type);
            } else {
                KekropClass<?> bundle = MemberBinding.bundleOf(type, resolver);
                if (bundle != null && opened.add(type.getName())) {
                    here = findThroughBundles(bundle.getAnnotationMap(), qName, firstWins, opened);
                    opened.remove(type.getName());
                }
            }
            if (here != null) {
                if (firstWins) {
                    return here;
                }
                found = here;
            }
        }
        return found;
    }

    /**
     * Whether Jackson, or an annotation the walk does not look into, takes the member out of the body or
     * replaces its form.
     */
    private boolean isHidden(@NotNull ReadOnlyKekropAnnotationMap map) {
        KekropAnnotation ignore = JacksonNames.find(map, JACKSON + "JsonIgnore");
        return ignore != null && !JacksonNames.valuesOf(ignore).contains(Boolean.FALSE)
                || JacksonNames.find(map, JACKSON + "JsonBackReference") != null
                // Written as the id alone; a read still takes the whole object.
                || response && JacksonNames.find(map, JACKSON + "JsonIdentityReference") != null
                || MemberBinding.isBundle(map, resolver);
    }

    @NotNull
    private static Filter filterOf(@NotNull List<ReadOnlyKekropAnnotationMap> maps) {
        Set<String> ignored = new LinkedHashSet<>();
        Set<String> included = null;
        for (ReadOnlyKekropAnnotationMap map : maps) {
            KekropAnnotation ignore = JacksonNames.find(map, JACKSON + "JsonIgnoreProperties");
            if (ignore != null) {
                JacksonNames.valuesOf(ignore).forEach(name -> ignored.add(String.valueOf(name)));
            }
            KekropAnnotation include = JacksonNames.find(map, JACKSON + "JsonIncludeProperties");
            if (include != null) {
                included = new LinkedHashSet<>();
                for (Object name : JacksonNames.valuesOf(include)) {
                    included.add(String.valueOf(name));
                }
            }
        }
        return new Filter(ignored, included);
    }

    private void members(
            @NotNull KekropClass<?> dto,
            @NotNull List<KekropType> arguments,
            @NotNull String path,
            @NotNull Filter filter) {
        List<KekropClass<?>> lineage = MemberBinding.lineageOf(dto, resolver);
        // A class that writes itself or brings its own deserializer, and a DTO the body check
        // cannot model, are not judged, nor is anything below them (WEB-HANDLER-BODYTYPES-4, -7).
        boolean ownForm =
                response
                        ? isExemptAsSelfWriting(lineage)
                                || MemberBinding.classAnnotation(
                                                lineage, JACKSON + "JsonIdentityReference")
                                        != null
                        : MemberBinding.classAnnotation(
                                        lineage, BodyCheckGenerator.JSON_DESERIALIZE_QNAME)
                                != null;
        if (ownForm
                || BodyCheckGenerator.unmodelledReason(dto) != null
                || lineage.stream()
                        .anyMatch(type ->
                                MemberBinding.isBundle(type.getAnnotationMap(), resolver))) {
            return;
        }
        // A growing generic never ends; the body check refuses it on the request side
        // (WEB-HANDLER-BODYVALIDATION-10).
        if (BodyCheckGenerator.argumentsDepth(arguments)
                > BodyCheckGenerator.MAX_TYPE_ARGUMENT_DEPTH) {
            return;
        }
        StringBuilder key = new StringBuilder(dto.getQName()).append(filter);
        for (KekropType argument : arguments) {
            key.append(',').append(OpenApiFragmentGenerator.canonicalTypeId(argument));
        }
        if (!visited.add(key.toString())) {
            return;
        }
        Map<String, KekropType> substitution = new LinkedHashMap<>();
        var declared = OpenApiFragmentGenerator.typeParametersOf(dto);
        for (int i = 0; i < Math.min(declared.size(), arguments.size()); i++) {
            substitution.put(declared.get(i).getName(), arguments.get(i));
        }
        // Jackson binds a subclass of a collection or map as one, whatever its fields are.
        if (dto instanceof KekropPlainClass plain
                && BodyCheckGenerator.isCollectionOrMap(
                        dto.getQName(), resolver, new HashSet<>())) {
            if (plain.getSuperClassType() != null) {
                walk(plain.getSuperClassType(), substitution, path, filter);
            }
            plain.getInterfaceList().forEach(parent -> walk(parent, substitution, path, filter));
            return;
        }
        String naming =
                lineage.stream()
                        .map(JacksonNames::namingStrategyOf)
                        .filter(Objects::nonNull)
                        .findFirst()
                        .orElse(null);
        // A read of a record does not apply the filter of the member that holds it; it then fails
        // on the type, so the refusal stands.
        Filter held = response || !(dto instanceof KekropRecord) ? filter : Filter.NONE;
        List<Filter> filters = new ArrayList<>(List.of(held));
        for (KekropClass<?> type : lineage) {
            // The class's @JsonIgnoreProperties is the shared rule's; its include list is not.
            filters.add(
                    new Filter(Set.of(), filterOf(List.of(type.getAnnotationMap())).included()));
        }
        for (KekropField field : dto.getFieldMap().values()) {
            if (field.isStatic()) {
                continue;
            }
            List<ReadOnlyKekropAnnotationMap> maps = MemberBinding.memberMaps(lineage, field);
            List<String> names = JacksonNames.jsonNames(dto, field, naming);
            if (filters.stream().anyMatch(hiding -> hiding.hides(names))
                    || maps.stream().anyMatch(this::isHidden)
                    || hasOwnDeserializerOrSerializer(maps)
                    || !(response
                            ? MemberBinding.isWritten(dto, field, resolver, Doubt.UNHANDLED)
                            : MemberBinding.isBound(dto, field, resolver, Doubt.UNHANDLED))) {
                continue;
            }
            walk(
                    field.getType(),
                    substitution,
                    path.isEmpty() ? field.getName() : path + "." + field.getName(),
                    filterOf(maps));
        }
    }

    /**
     * The annotation by which the refusal record {@code type}, itself or through what it inherits, writes its own
     * JSON (WEB-HANDLER-OUTCOME-18).
     *
     * @param type     the refusal record, never {@code null}
     * @param resolver resolves a qualified type name to its model, {@code null} if unknown; never {@code null} itself
     * @return the annotation as written in source, {@code null} when the record does not write itself
     */
    @Nullable
    static String selfWritingAnnotation(
            @NotNull KekropClass<?> type, @NotNull Function<String, KekropClass<?>> resolver) {
        BodyTypeRefusals refusals = new BodyTypeRefusals("", true, resolver);
        return refusals.selfWritingAnnotation(MemberBinding.lineageOf(type, resolver), true);
    }

    /**
     * The annotation by which the first class of {@code lineage} writes itself: {@code @JsonSerialize} on a class
     * or a {@code @JsonValue} on a member that is not switched off.
     *
     * @param refusal whether the class is a refusal record, which is judged by what the mapper does: bundles are
     *                opened, a {@code @JsonSerialize} counts only with a serializer or converter, and a
     *                {@code @JsonValue} method only when the mapper can call it. The exemption of the response walk
     *                (WEB-HANDLER-BODYTYPES-7) takes the annotations as they are declared.
     */
    @Nullable
    private String selfWritingAnnotation(@NotNull List<KekropClass<?>> lineage, boolean refusal) {
        Map<String, KekropClass<?>> byName = new HashMap<>();
        lineage.forEach(type -> byName.put(type.getQName(), type));
        Set<KekropClass<?>> ordered = new LinkedHashSet<>();
        orderAsMapper(lineage.getFirst(), byName, ordered);
        if (refusal
                ? namesSerializer(ordered)
                : MemberBinding.classAnnotation(lineage, JSON_SERIALIZE) != null) {
            return "@JsonSerialize";
        }
        return keepsJsonValue(ordered, refusal) ? "@JsonValue" : null;
    }

    /** Whether the {@code @JsonSerialize} the mapper takes for the class names how to write it. */
    private boolean namesSerializer(@NotNull Set<KekropClass<?>> ordered) {
        for (KekropClass<?> type : ordered) {
            KekropAnnotation serialize =
                    findThroughBundles(
                            type.getAnnotationMap(), JSON_SERIALIZE, true, new HashSet<>());
            if (serialize != null) {
                return serialize.getValues().get("using") != null
                        || serialize.getValues().get("converter") != null;
            }
        }
        return false;
    }

    /**
     * Whether a {@code @JsonValue} of the classes, in the order the mapper reads them, stays on. For one method
     * the mapper takes the first annotation it meets, so a {@code @JsonValue(false)} switches off what that method
     * would otherwise inherit, and nothing else.
     */
    private boolean keepsJsonValue(@NotNull Set<KekropClass<?>> ordered, boolean refusal) {
        Map<String, Boolean> methods = new HashMap<>();
        for (KekropClass<?> type : ordered) {
            for (KekropField field : type.getFieldMap().values()) {
                KekropAnnotation annotation = jsonValueOf(field.getAnnotationMap(), refusal);
                if (annotation != null && isOn(annotation)) {
                    return true;
                }
            }
            for (Object candidate : type.getDeclaredMethods()) {
                if (!(candidate instanceof KekropPlainMethod method)
                        || refusal
                                && (method.getModifierList().contains(KekropModifier.STATIC)
                                        || !method.getParameterList().isEmpty())) {
                    continue;
                }
                KekropAnnotation annotation = jsonValueOf(method.getAnnotationMap(), refusal);
                if (annotation != null) {
                    methods.putIfAbsent(
                            method.getName() + "/" + method.getParameterList().size(),
                            isOn(annotation));
                }
            }
        }
        return methods.containsValue(true);
    }

    @Nullable
    private KekropAnnotation jsonValueOf(
            @NotNull ReadOnlyKekropAnnotationMap map, boolean refusal) {
        String jsonValue = JACKSON + "JsonValue";
        return refusal
                ? findThroughBundles(map, jsonValue, false, new HashSet<>())
                : JacksonNames.find(map, jsonValue);
    }

    private static boolean isOn(@NotNull KekropAnnotation annotation) {
        return !JacksonNames.valuesOf(annotation).contains(Boolean.FALSE);
    }

    /** The mapper reads a type, then its interfaces, each with its own parents, then its superclass. */
    private static void orderAsMapper(
            @NotNull KekropClass<?> type,
            @NotNull Map<String, KekropClass<?>> byName,
            @NotNull Set<KekropClass<?>> into) {
        if (!into.add(type)) {
            return;
        }
        List<KekropComplexType> parents = new ArrayList<>();
        switch (type) {
            case KekropPlainClass plain -> {
                plain.getInterfaceList().forEach(parents::add);
                if (plain.getSuperClassType() != null) {
                    parents.add(plain.getSuperClassType());
                }
            }
            case KekropRecord record -> record.getInterfaceList().forEach(parents::add);
            case KekropInterface iface -> iface.getInterfaceList().forEach(parents::add);
            default -> {}
        }
        for (KekropComplexType parent : parents) {
            KekropClass<?> resolved = byName.get(parent.getName());
            if (resolved != null) {
                orderAsMapper(resolved, byName, into);
            }
        }
    }

    /** Whether the member has its own deserializer (request) or serializer (response). */
    private boolean hasOwnDeserializerOrSerializer(
            @NotNull List<ReadOnlyKekropAnnotationMap> maps) {
        String own = response ? JSON_SERIALIZE : BodyCheckGenerator.JSON_DESERIALIZE_QNAME;
        return maps.stream().anyMatch(map -> JacksonNames.find(map, own) != null);
    }

    @NotNull
    private RouteTableException refuse(@NotNull String type, @NotNull String path) {
        return new RouteTableException(
                site
                        + ": the "
                        + (response ? "response" : "request")
                        + " body holds "
                        + type
                        + (path.isEmpty() ? "" : " at '" + path + "'")
                        + ", which the JSON mapper can never "
                        + (response ? "write" : "read")
                        + "; use java.time.Instant, java.time.LocalDate or String instead"
                        + " (WEB-HANDLER-BODYTYPES-"
                        + (response ? "6" : "1")
                        + ")");
    }
}
