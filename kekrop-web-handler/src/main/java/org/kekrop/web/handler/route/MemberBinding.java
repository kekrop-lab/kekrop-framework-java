package org.kekrop.web.handler.route;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.enumconstant.KekropEnumConstantRef;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.interface_.KekropInterface;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.record.KekropRecord;
import org.kekrop.model.ast.field.KekropField;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.method.constructor.KekropConstructor;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.array.KekropArrayType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.variable.KekropTypeVariable;

/**
 * The one answer to whether the JSON mapper reads a DTO member from JSON ("bound"), writes it, or does either
 * ("handled"), shared by the body check, the strict check, the object schemas and the refusal of unreadable body
 * types (WEB-HANDLER-BODYVALIDATION-2, WEB-HANDLER-BODYTYPES-12).
 *
 * <p>The callers differ only in which way a doubt falls ({@link Doubt}). The check and the schema keep a member
 * they are not sure of, so that a required member is never silently dropped; the refusal of body types skips it, so
 * that a build never refuses a body the mapper reads. Annotations are read from the model at build time, never by
 * reflection. Stateless and thread-safe.
 */
final class MemberBinding {

    /** What an uncertain member counts as. */
    enum Doubt {
        /** The member counts as bound and written: everything that may bind it is looked for. */
        HANDLED,
        /**
         * The member counts only when the narrow rule of WEB-HANDLER-BODYTYPES-12 shows it: no constructor
         * parameter, no inherited accessor, no {@code is} getter and no accessor of another type
         * (WEB-HANDLER-BODYTYPES-13).
         */
        UNHANDLED
    }

    private static final String JACKSON = "com.fasterxml.jackson.annotation.";
    private static final String JSON_SERIALIZE =
            "com.fasterxml.jackson.databind.annotation.JsonSerialize";
    private static final String CONSTRUCTOR_PROPERTIES = "java.beans.ConstructorProperties";

    private MemberBinding() {}

    /**
     * Whether the mapper binds the member from JSON.
     *
     * @param dto      the class that declares {@code field}, never {@code null}
     * @param field    a non-static member, never {@code null}
     * @param resolver resolves a qualified type name to its model, {@code null} if unknown; never {@code null} itself
     * @param doubt    which way an uncertain member falls, never {@code null}
     * @return {@code true} when a request body member reaches the field
     */
    static boolean isBound(
            @NotNull KekropClass<?> dto,
            @NotNull KekropField field,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull Doubt doubt) {
        return handles(lineageOf(dto, resolver), field, resolver, false, doubt);
    }

    /**
     * Whether the mapper writes the member to JSON.
     *
     * @param dto      the class that declares {@code field}, never {@code null}
     * @param field    a non-static member, never {@code null}
     * @param resolver resolves a qualified type name to its model, {@code null} if unknown; never {@code null} itself
     * @param doubt    which way an uncertain member falls, never {@code null}
     * @return {@code true} when a response body carries the field
     */
    static boolean isWritten(
            @NotNull KekropClass<?> dto,
            @NotNull KekropField field,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull Doubt doubt) {
        return handles(lineageOf(dto, resolver), field, resolver, true, doubt);
    }

    /**
     * Whether the mapper binds or writes the member, an uncertain member counting as handled. A
     * {@code @JsonIgnore} of the declaring class is the caller's to judge ({@link JacksonNames#isIgnored}).
     *
     * @param dto      the class that declares {@code field}, never {@code null}
     * @param field    a non-static member, never {@code null}
     * @param resolver resolves a qualified type name to its model, {@code null} if unknown; never {@code null} itself
     * @return {@code false} only when the mapper neither reads nor writes the field
     */
    static boolean isHandled(
            @NotNull KekropClass<?> dto,
            @NotNull KekropField field,
            @NotNull Function<String, KekropClass<?>> resolver) {
        return isBound(dto, field, resolver, Doubt.HANDLED)
                || isWritten(dto, field, resolver, Doubt.HANDLED);
    }

    /**
     * Whether the mapper may read the member as another type than the field's, so that the field's type says
     * nothing about the JSON it accepts (WEB-HANDLER-BODYVALIDATION-9, -12, WEB-HANDLER-CONSTRUCTORS-4): through a
     * setter of another type, or through a named constructor parameter of another type that is one property with it.
     *
     * <p>Where no constructor is fully named and none is parameterless, a constructor may also convert a member
     * that has no visible field and no setter and whose type no parameter has.
     *
     * @param dto      the class that declares {@code field}, never {@code null}
     * @param field    a non-static member, never {@code null}
     * @param resolver resolves a qualified type name to its model, {@code null} if unknown; never {@code null} itself
     * @return {@code true} when the member must not be type-checked against its field
     */
    static boolean isReadAsAnotherType(
            @NotNull KekropClass<?> dto,
            @NotNull KekropField field,
            @NotNull Function<String, KekropClass<?>> resolver) {
        if (!(dto instanceof KekropPlainClass)) {
            return false;
        }
        List<KekropClass<?>> lineage = lineageOf(dto, resolver);
        List<KekropPlainMethod> setters = setters(lineage, field, true);
        setters.addAll(fluentSetters(lineage, field));
        if (setters.stream().anyMatch(setter -> !isSameType(setter, field))
                || takingParameters(dto, field).stream()
                        .anyMatch(
                                taking -> !isSameErasure(dto, taking.parameter().type(), field))) {
            return true;
        }
        List<List<Parameter>> constructors =
                constructorsOf(dto).stream().map(Declared::parameters).toList();
        return constructors.stream().anyMatch(parameters -> !parameters.isEmpty())
                && constructors.stream()
                        .noneMatch(parameters -> parameters.isEmpty() || isFullyNamed(parameters))
                && !(field.getType() instanceof KekropTypeVariable)
                && constructors.stream()
                        .flatMap(List::stream)
                        .noneMatch(parameter -> isSameErasure(dto, parameter.type(), field))
                && setters.isEmpty()
                && !hasVisibleField(lineage, field);
    }

    private static boolean isFullyNamed(@NotNull List<Parameter> parameters) {
        return !parameters.isEmpty()
                && parameters.stream().allMatch(parameter -> parameter.name() != null);
    }

    /**
     * Whether the type check would judge a value the same against both (WEB-HANDLER-CONSTRUCTORS-4): one erasure
     * or one scalar kind, and the same generic arguments. A raw side matches no argument.
     */
    private static boolean isSameErasure(
            @NotNull KekropClass<?> dto, @NotNull KekropType type, @NotNull KekropField field) {
        String own = erasureOf(dto, field.getType());
        String other = erasureOf(dto, type);
        return (other.equals(own)
                        || BodyCheckGenerator.scalarKindOf(own) != null
                                && BodyCheckGenerator.scalarKindOf(own)
                                        == BodyCheckGenerator.scalarKindOf(other))
                && hasSameArguments(type, field.getType());
    }

    private static boolean hasSameArguments(@NotNull KekropType one, @NotNull KekropType other) {
        if (one instanceof KekropArrayType a && other instanceof KekropArrayType b) {
            return hasSameArguments(a.getType(), b.getType());
        }
        List<KekropType> ones = argumentsOf(one);
        List<KekropType> others = argumentsOf(other);
        if (ones.size() != others.size()) {
            return false;
        }
        for (int i = 0; i < ones.size(); i++) {
            if (!isSameArgument(ones.get(i), others.get(i))) {
                return false;
            }
        }
        return true;
    }

    private static boolean isSameArgument(@NotNull KekropType one, @NotNull KekropType other) {
        if (one instanceof KekropTypeVariable || other instanceof KekropTypeVariable) {
            return one instanceof KekropTypeVariable
                    && other instanceof KekropTypeVariable
                    && one.getName().equals(other.getName());
        }
        if (one instanceof KekropComplexType a && other instanceof KekropComplexType b) {
            return a.getName().equals(b.getName()) && hasSameArguments(a, b);
        }
        if (one instanceof KekropArrayType a && other instanceof KekropArrayType b) {
            return isSameArgument(a.getType(), b.getType());
        }
        return one.equals(other);
    }

    @NotNull
    private static List<KekropType> argumentsOf(@NotNull KekropType type) {
        List<KekropType> arguments = new ArrayList<>();
        if (type instanceof KekropComplexType complex) {
            complex.getArgumentList().forEach(argument -> arguments.add(argument.getType()));
        }
        return arguments;
    }

    /**
     * The class-file erasure of a type: a type variable of the class is its first bound, through a bound that is
     * itself a variable.
     */
    @NotNull
    private static String erasureOf(@NotNull KekropClass<?> dto, @NotNull KekropType type) {
        if (!(type instanceof KekropTypeVariable variable)) {
            return type.getName();
        }
        for (var declared : OpenApiFragmentGenerator.typeParametersOf(dto)) {
            if (declared.getName().equals(variable.getName()) && !declared.getBounds().isEmpty()) {
                return erasureOf(dto, declared.getBounds().getFirst().getType());
            }
        }
        return "java.lang.Object";
    }

    /**
     * Whether a constructor parameter that is one property with the member reads it with its own
     * {@code @JsonDeserialize}, so the value is not type-checked (WEB-HANDLER-BODYVALIDATION-12).
     *
     * @param dto   the class that declares {@code field}, never {@code null}
     * @param field a non-static member, never {@code null}
     * @return {@code true} when a parameter of the property carries the annotation
     */
    static boolean hasParameterDeserializer(
            @NotNull KekropClass<?> dto, @NotNull KekropField field) {
        return takingParameters(dto, field).stream()
                .anyMatch(taking ->
                        JacksonNames.find(
                                        taking.parameter().annotations(),
                                        BodyCheckGenerator.JSON_DESERIALIZE_QNAME)
                                != null);
    }

    private static boolean handles(
            @NotNull List<KekropClass<?>> lineage,
            @NotNull KekropField field,
            @NotNull Function<String, KekropClass<?>> resolver,
            boolean write,
            @NotNull Doubt doubt) {
        List<ReadOnlyKekropAnnotationMap> maps = memberMaps(lineage, field);
        // What may take the member out of a direction. A candidate constructor that may not be the
        // used one excludes nothing: in doubt the member stays (WEB-HANDLER-CONSTRUCTORS-3).
        List<ReadOnlyKekropAnnotationMap> excluding = new ArrayList<>(maps);
        if (doubt == Doubt.HANDLED) {
            Creators creators = creatorsOf(lineage.getFirst());
            for (Taking taking : takingParameters(creators, lineage.getFirst(), field)) {
                maps.add(taking.parameter().annotations());
                if (creators.certain()) {
                    excluding.add(taking.parameter().annotations());
                }
            }
        }
        if (excludedByAccess(excluding, write) || excludedByClass(lineage, field, write, doubt)) {
            return false;
        }
        if (lineage.getFirst() instanceof KekropRecord) {
            return true;
        }
        return doubt == Doubt.HANDLED
                ? mayHandle(lineage, field, maps, resolver, write)
                : surelyHandles(lineage, field, write);
    }

    // === exclusions of a direction
    // ================================================================

    /** {@code @JsonProperty(access = ...)} on the member or an accessor allows the other direction only. */
    private static boolean excludedByAccess(
            @NotNull List<ReadOnlyKekropAnnotationMap> maps, boolean write) {
        String excluding = write ? "WRITE_ONLY" : "READ_ONLY";
        for (ReadOnlyKekropAnnotationMap map : maps) {
            KekropAnnotation property = JacksonNames.find(map, JacksonNames.JSON_PROPERTY_QNAME);
            var access = property == null ? null : property.getValues().get("access");
            if (access != null
                    && access.getValue() instanceof KekropEnumConstantRef constant
                    && excluding.equals(constant.getConstantName())) {
                return true;
            }
        }
        return false;
    }

    /**
     * A class-level {@code @JsonIgnoreProperties} lists the member. When an uncertain member stays, the nearest
     * annotation decides by the primary name and {@code allowSetters} / {@code allowGetters} keep their direction;
     * otherwise any listed name on any class of the lineage excludes both.
     */
    private static boolean excludedByClass(
            @NotNull List<KekropClass<?>> lineage,
            @NotNull KekropField field,
            boolean write,
            @NotNull Doubt doubt) {
        List<String> names = namesOf(lineage, field);
        if (doubt == Doubt.UNHANDLED) {
            return lineage.stream()
                    .flatMap(type -> JacksonNames.ignoredPropertyNames(type).stream())
                    .anyMatch(names::contains);
        }
        return isListedToIgnore(
                lineage, jsonNames(lineage.getFirst(), field, namingOf(lineage)).getFirst(), write);
    }

    /** The nearest class-level {@code @JsonIgnoreProperties} excludes the name in that direction. */
    private static boolean isListedToIgnore(
            @NotNull List<KekropClass<?>> lineage, @NotNull String name, boolean write) {
        KekropAnnotation ignore =
                classAnnotation(lineage, JacksonNames.JSON_IGNORE_PROPERTIES_QNAME);
        if (ignore == null || !JacksonNames.valuesOf(ignore).contains(name)) {
            return false;
        }
        var allowed = ignore.getValues().get(write ? "allowGetters" : "allowSetters");
        return allowed == null || !Boolean.TRUE.equals(allowed.getValue());
    }

    /** The names the member's own places give it, without those of a constructor parameter. */
    @NotNull
    private static List<String> namesOf(
            @NotNull List<KekropClass<?>> lineage, @NotNull KekropField field) {
        return JacksonNames.jsonNames(lineage.getFirst(), field, namingOf(lineage));
    }

    @Nullable
    private static String namingOf(@NotNull List<KekropClass<?>> lineage) {
        return lineage.stream()
                .map(JacksonNames::namingStrategyOf)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    // === constructor parameters
    // ====================================================================

    /**
     * One constructor parameter as the mapper names it (WEB-HANDLER-CONSTRUCTORS-1): by the value of its
     * {@code @JsonProperty} ({@code byProperty}), else by its {@code @ConstructorProperties} entry, else not at all.
     */
    private record Parameter(
            @Nullable String name,
            boolean byProperty,
            @NotNull KekropType type,
            @NotNull ReadOnlyKekropAnnotationMap annotations) {}

    /**
     * A constructor the mapper may use, so never a {@code DISABLED} one: {@code explicit} when
     * {@code @JsonCreator} or {@code @ConstructorProperties} marks it, {@code delegating} when a
     * {@code @JsonCreator} may hand it the whole value.
     */
    private record Declared(
            @NotNull List<Parameter> parameters, boolean explicit, boolean delegating) {}

    /**
     * The one answer to which constructor the mapper uses (WEB-HANDLER-CONSTRUCTORS-2, -3): the constructors
     * whose parameters may take members, and whether that is surely the one.
     */
    private record Creators(@NotNull List<List<Parameter>> candidates, boolean certain) {}

    /** A parameter that is one property with a member, by a name of the member or only through an alias. */
    private record Taking(@NotNull Parameter parameter, boolean aliasOnly) {}

    /**
     * A named parameter of the used constructor that no member is one property with: a request property of its
     * own.
     */
    record ParameterProperty(
            @NotNull List<String> names,
            @NotNull KekropType type,
            @NotNull ReadOnlyKekropAnnotationMap annotations,
            boolean required) {}

    @NotNull
    private static List<Declared> constructorsOf(@NotNull KekropClass<?> dto) {
        Iterable<KekropConstructor> constructors =
                switch (dto) {
                    case KekropPlainClass plain -> plain.getConstructorList();
                    case KekropRecord record -> record.getConstructorList();
                    default -> List.of();
                };
        List<Declared> result = new ArrayList<>();
        for (KekropConstructor constructor : constructors) {
            String mode = creatorMode(constructor.getAnnotationMap());
            if ("DISABLED".equals(mode)) {
                continue;
            }
            KekropAnnotation listed =
                    JacksonNames.find(constructor.getAnnotationMap(), CONSTRUCTOR_PROPERTIES);
            List<Object> entries = listed == null ? List.of() : JacksonNames.valuesOf(listed);
            List<Parameter> parameters = new ArrayList<>();
            for (KekropMethodParameter parameter : constructor.getParameterList()) {
                KekropAnnotation property =
                        JacksonNames.find(
                                parameter.getAnnotationMap(), JacksonNames.JSON_PROPERTY_QNAME);
                String name = property == null ? null : textValue(property);
                boolean byProperty = name != null;
                int position = parameters.size();
                if (!byProperty
                        && position < entries.size()
                        && entries.get(position) instanceof String entry) {
                    name = entry;
                }
                parameters.add(
                        new Parameter(
                                name,
                                byProperty,
                                parameter.getType(),
                                parameter.getAnnotationMap()));
            }
            boolean delegating =
                    "DELEGATING".equals(mode)
                            || "DEFAULT".equals(mode)
                                    && parameters.size() == 1
                                    && parameters.getFirst().name() == null;
            result.add(new Declared(parameters, mode != null || listed != null, delegating));
        }
        return result;
    }

    /** The {@code mode} of a {@code @JsonCreator} in the map, {@code null} when there is none. */
    @Nullable
    private static String creatorMode(@NotNull ReadOnlyKekropAnnotationMap map) {
        KekropAnnotation creator = JacksonNames.find(map, BodyCheckGenerator.JSON_CREATOR_QNAME);
        if (creator == null) {
            return null;
        }
        var mode = creator.getValues().get("mode");
        return mode != null && mode.getValue() instanceof KekropEnumConstantRef constant
                ? constant.getConstantName()
                : "DEFAULT";
    }

    /**
     * The mapper prefers an explicitly marked constructor, then a record's canonical one, then one that
     * {@code @JsonProperty} names. The build cannot tell beside a factory or delegating creator, where every
     * constructor is a candidate, or among several of equal rank.
     */
    @NotNull
    private static Creators creatorsOf(@NotNull KekropClass<?> dto) {
        List<Declared> constructors = constructorsOf(dto);
        boolean factory = false;
        for (Object candidate : dto.getDeclaredMethods()) {
            if (candidate instanceof KekropPlainMethod method
                    && method.getModifierList().contains(KekropModifier.STATIC)) {
                String mode = creatorMode(method.getAnnotationMap());
                factory |= mode != null && !"DISABLED".equals(mode);
            }
        }
        List<List<Parameter>> all = constructors.stream().map(Declared::parameters).toList();
        if (factory || constructors.stream().anyMatch(Declared::delegating)) {
            return new Creators(all, false);
        }
        List<List<Parameter>> preferred =
                constructors.stream().filter(Declared::explicit).map(Declared::parameters).toList();
        if (preferred.isEmpty() && dto instanceof KekropRecord) {
            List<KekropField> components = componentsOf(dto);
            preferred =
                    all.stream()
                            .filter(parameters -> isCanonical(dto, components, parameters))
                            .toList();
        }
        if (preferred.isEmpty()) {
            preferred =
                    all.stream()
                            .filter(parameters ->
                                    parameters.stream().anyMatch(Parameter::byProperty))
                            .toList();
        }
        return new Creators(preferred, preferred.size() <= 1);
    }

    /** The non-empty string value of an annotation, or {@code null}. */
    @Nullable
    private static String textValue(@NotNull KekropAnnotation annotation) {
        List<Object> values = JacksonNames.valuesOf(annotation);
        return !values.isEmpty() && values.getFirst() instanceof String s && !s.isEmpty()
                ? s
                : null;
    }

    /** A record's components in order, none for another class. */
    @NotNull
    private static List<KekropField> componentsOf(@NotNull KekropClass<?> dto) {
        List<KekropField> components = new ArrayList<>();
        if (dto instanceof KekropRecord) {
            for (KekropField component : dto.getFieldMap().values()) {
                if (!component.isStatic()) {
                    components.add(component);
                }
            }
        }
        return components;
    }

    @NotNull
    private static List<Taking> takingParameters(
            @NotNull KekropClass<?> dto, @NotNull KekropField field) {
        return takingParameters(creatorsOf(dto), dto, field);
    }

    /**
     * The parameters of the candidate constructors that are one property with the member
     * (WEB-HANDLER-CONSTRUCTORS-1): those whose name, or an alias, is the member's Java name or one of its JSON
     * names, and, in a record's canonical constructor, the one at the component's position.
     */
    @NotNull
    private static List<Taking> takingParameters(
            @NotNull Creators creators, @NotNull KekropClass<?> dto, @NotNull KekropField field) {
        String naming = JacksonNames.namingStrategyOf(dto);
        List<String> own = new ArrayList<>(JacksonNames.ownNames(dto, field, naming));
        own.add(field.getName());
        List<String> accepted = JacksonNames.jsonNames(dto, field, naming);
        List<KekropField> components = componentsOf(dto);
        List<Taking> taking = new ArrayList<>();
        for (List<Parameter> parameters : creators.candidates()) {
            if (isCanonical(dto, components, parameters)) {
                taking.add(new Taking(parameters.get(components.indexOf(field)), false));
                continue;
            }
            for (Parameter parameter : parameters) {
                String name = parameter.name();
                if (name == null) {
                    continue;
                }
                if (own.contains(name)) {
                    taking.add(new Taking(parameter, false));
                } else if (accepted.contains(name)
                        || aliasesOf(parameter.annotations()).stream().anyMatch(own::contains)) {
                    taking.add(new Taking(parameter, true));
                }
            }
        }
        return taking;
    }

    /** Whether the parameters are those of a record's canonical constructor; a plain class has none. */
    private static boolean isCanonical(
            @NotNull KekropClass<?> dto,
            @NotNull List<KekropField> components,
            @NotNull List<Parameter> parameters) {
        if (components.isEmpty() || components.size() != parameters.size()) {
            return false;
        }
        for (int i = 0; i < components.size(); i++) {
            if (!erasureOf(dto, components.get(i).getType())
                    .equals(erasureOf(dto, parameters.get(i).type()))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Every name the mapper binds the member by, the written one first: the member's own explicit names, else the
     * {@code @JsonProperty} value of its parameter, else its Java name; then the aliases of both. A parameter
     * that only an alias links to the member replaces nothing: its name is one more accepted one.
     *
     * @param dto    the class that declares {@code field}, never {@code null}
     * @param field  a non-static member, never {@code null}
     * @param naming the class's standard naming strategy, or {@code null} for none
     * @return the names in lookup order, never {@code null} and never empty
     */
    @NotNull
    static List<String> jsonNames(
            @NotNull KekropClass<?> dto, @NotNull KekropField field, @Nullable String naming) {
        List<String> given = new ArrayList<>();
        List<String> aliases = new ArrayList<>();
        for (Taking taking : takingParameters(dto, field)) {
            Parameter parameter = taking.parameter();
            String name = parameter.name();
            if (parameter.byProperty()) {
                (taking.aliasOnly() ? aliases : given).add(name);
            } else if (taking.aliasOnly()
                    && name != null
                    && !JacksonNames.jsonNames(dto, field, naming).contains(name)) {
                // A @ConstructorProperties entry is a Java name.
                aliases.add(naming == null ? name : JacksonNames.translate(naming, name));
            }
            aliases.addAll(aliasesOf(parameter.annotations()));
        }
        return JacksonNames.jsonNames(dto, field, naming, given, aliases);
    }

    @NotNull
    private static List<String> aliasesOf(@NotNull ReadOnlyKekropAnnotationMap map) {
        KekropAnnotation alias = JacksonNames.find(map, JacksonNames.JSON_ALIAS_QNAME);
        return alias == null
                ? List.of()
                : JacksonNames.valuesOf(alias).stream().map(String::valueOf).toList();
    }

    /**
     * Whether {@code @JsonIgnore} takes the member out of a JSON body: it does unless a {@code @JsonProperty}
     * names a constructor parameter of the same property (WEB-HANDLER-CONSTRUCTORS-3), or it is on a getter only
     * and the field or setter carries {@code @JsonProperty} or a named {@code @JsonSetter}
     * (WEB-HANDLER-BODYVALIDATION-8).
     *
     * @param dto   the class that declares {@code field}, never {@code null}
     * @param field a non-static member, never {@code null}
     * @return {@code true} when the member is ignored
     */
    static boolean isIgnored(@NotNull KekropClass<?> dto, @NotNull KekropField field) {
        if (!JacksonNames.isIgnored(dto, field)
                || takingParameters(dto, field).stream()
                        .anyMatch(taking -> taking.parameter().byProperty())) {
            return false;
        }
        List<ReadOnlyKekropAnnotationMap> beyondGetters = new ArrayList<>();
        beyondGetters.add(field.getAnnotationMap());
        for (Object candidate : dto.getDeclaredMethods()) {
            if (candidate instanceof KekropPlainMethod method
                    && !method.getModifierList().contains(KekropModifier.STATIC)
                    && method.getParameterList().size() == 1
                    && (method.getName().equals("set" + capitalised(field.getName()))
                            || JacksonNames.isNamedAccessor(method, field.getName()))) {
                beyondGetters.add(method.getAnnotationMap());
            }
        }
        return beyondGetters.stream().anyMatch(MemberBinding::isIgnore)
                || beyondGetters.stream().noneMatch(MemberBinding::keepsProperty);
    }

    /**
     * The request properties that only a parameter of the used constructor of a plain class declares, in
     * parameter order (WEB-HANDLER-CONSTRUCTORS-2). Where the build cannot tell which constructor that is, none
     * of them is required.
     *
     * @param dto      the class to inspect, never {@code null}
     * @param resolver resolves a qualified type name to its model, {@code null} if unknown; never {@code null} itself
     * @return the properties that are bound, never {@code null}
     */
    @NotNull
    static List<ParameterProperty> parameterProperties(
            @NotNull KekropClass<?> dto, @NotNull Function<String, KekropClass<?>> resolver) {
        if (!(dto instanceof KekropPlainClass)) {
            return List.of();
        }
        List<KekropClass<?>> lineage = lineageOf(dto, resolver);
        String naming = JacksonNames.namingStrategyOf(dto);
        Creators creators = creatorsOf(dto);
        // By identity: two parameters may be equal values.
        Set<Parameter> taken = Collections.newSetFromMap(new IdentityHashMap<>());
        for (KekropField field : dto.getFieldMap().values()) {
            if (!field.isStatic()) {
                takingParameters(creators, dto, field)
                        .forEach(taking -> taken.add(taking.parameter()));
            }
        }
        Map<String, ParameterProperty> properties = new LinkedHashMap<>();
        for (List<Parameter> parameters : creators.candidates()) {
            for (Parameter parameter : parameters) {
                String name = parameter.name();
                if (name == null || taken.contains(parameter)) {
                    continue;
                }
                if (!parameter.byProperty()) {
                    if (isIgnoredAccessor(lineage, name)) {
                        continue;
                    }
                    name = naming == null ? name : JacksonNames.translate(naming, name);
                }
                if (excludedByAccess(List.of(parameter.annotations()), false)
                        || isListedToIgnore(lineage, name, false)) {
                    continue;
                }
                List<String> names = new ArrayList<>(List.of(name));
                names.addAll(aliasesOf(parameter.annotations()));
                boolean required =
                        creators.certain()
                                && !PatchFieldRules.isPatchField(parameter.type())
                                && (OpenApiFragmentGenerator.isPrimitiveName(
                                                parameter.type().getName())
                                        || !OpenApiFragmentGenerator.isNullableMember(
                                                dto, name, parameter.annotations()));
                properties.putIfAbsent(
                        name,
                        new ParameterProperty(
                                names, parameter.type(), parameter.annotations(), required));
            }
        }
        return new ArrayList<>(properties.values());
    }

    /**
     * Whether an accessor of the property is {@code @JsonIgnore}d and none names it with {@code @JsonProperty}:
     * the mapper then ignores a name that only {@code @ConstructorProperties} gives.
     */
    static boolean isIgnoredAccessor(
            @NotNull List<KekropClass<?>> lineage, @NotNull String property) {
        boolean ignored = false;
        for (KekropClass<?> type : lineage) {
            for (Object candidate : type.getDeclaredMethods()) {
                if (!(candidate instanceof KekropPlainMethod method)
                        || method.getModifierList().contains(KekropModifier.STATIC)
                        || !isImplicitAccessor(method, property)) {
                    continue;
                }
                if (JacksonNames.find(method.getAnnotationMap(), JacksonNames.JSON_PROPERTY_QNAME)
                        != null) {
                    return false;
                }
                ignored |= isIgnore(method.getAnnotationMap());
            }
        }
        return ignored;
    }

    /**
     * Whether an accessor of the property gives it a name with {@code @JsonSetter} or {@code @JsonGetter}: the
     * mapper then keeps the property under that name although another accessor is {@code @JsonIgnore}d.
     */
    static boolean isRenamedAccessor(@NotNull KekropClass<?> dto, @NotNull String property) {
        for (Object candidate : dto.getDeclaredMethods()) {
            if (candidate instanceof KekropPlainMethod method
                    && !method.getModifierList().contains(KekropModifier.STATIC)
                    && isImplicitAccessor(method, property)
                    && isRenaming(method.getAnnotationMap())) {
                return true;
            }
        }
        return false;
    }

    private static boolean isRenaming(@NotNull ReadOnlyKekropAnnotationMap map) {
        return Stream.of(JacksonNames.JSON_SETTER_QNAME, JacksonNames.JSON_GETTER_QNAME)
                .map(qName -> JacksonNames.find(map, qName))
                .anyMatch(annotation -> annotation != null && textValue(annotation) != null);
    }

    /** Whether the map names its property: {@code @JsonProperty}, or a named setter or getter annotation. */
    private static boolean keepsProperty(@NotNull ReadOnlyKekropAnnotationMap map) {
        return JacksonNames.find(map, JacksonNames.JSON_PROPERTY_QNAME) != null || isRenaming(map);
    }

    /** Whether the method is a getter, is-getter or setter of the property by its name. */
    private static boolean isImplicitAccessor(
            @NotNull KekropPlainMethod method, @NotNull String property) {
        String name = method.getName();
        List<String> prefixes =
                switch (method.getParameterList().size()) {
                    case 0 -> List.of("get", "is");
                    case 1 -> List.of("set");
                    default -> List.of();
                };
        for (String prefix : prefixes) {
            if (name.length() > prefix.length() && name.startsWith(prefix)) {
                String rest = name.substring(prefix.length());
                if (rest.equals(capitalised(property)) || beanPropertyName(rest).equals(property)) {
                    return true;
                }
            }
        }
        return false;
    }

    // === the wide answer for a plain class
    // ========================================================

    private static boolean mayHandle(
            @NotNull List<KekropClass<?>> lineage,
            @NotNull KekropField field,
            @NotNull List<ReadOnlyKekropAnnotationMap> maps,
            @NotNull Function<String, KekropClass<?>> resolver,
            boolean write) {
        if (isUncertain(lineage, maps, resolver)) {
            return true;
        }
        // @JsonIgnore on any place takes the whole property out unless another place names it.
        if (maps.stream().anyMatch(MemberBinding::isIgnore)
                && maps.stream().noneMatch(MemberBinding::keepsProperty)) {
            return false;
        }
        if (maps.stream().anyMatch(map -> makesProperty(map, write))
                || isNamedByMethod(lineage, field)) {
            return true;
        }
        if (!write
                && (!setters(lineage, field, true).isEmpty()
                        || mayBeBoundByConstructor(lineage, field))) {
            return true;
        }
        boolean transientField = field.getModifierList().contains(KekropModifier.TRANSIENT);
        // A transient field with a getter is written, never read.
        return (write || !transientField) && hasVisibleGetter(lineage, field)
                || hasVisibleField(lineage, field);
    }

    private static boolean hasVisibleField(
            @NotNull List<KekropClass<?>> lineage, @NotNull KekropField field) {
        return !field.getModifierList().contains(KekropModifier.TRANSIENT)
                && isVisible(
                        lineage,
                        "fieldVisibility",
                        field.getModifierList().getAccessLevel(),
                        false);
    }

    /** Whether something the model cannot follow may bind the member. */
    private static boolean isUncertain(
            @NotNull List<KekropClass<?>> lineage,
            @NotNull List<ReadOnlyKekropAnnotationMap> maps,
            @NotNull Function<String, KekropClass<?>> resolver) {
        if (BodyCheckGenerator.unmodelledReason(lineage.getFirst()) != null
                || writesItself(lineage)
                || maps.stream().anyMatch(map -> isBundle(map, resolver))
                || lineage.stream().anyMatch(type -> isBundle(type.getAnnotationMap(), resolver))) {
            return true;
        }
        // An unknown superclass or library interface may bring accessors.
        for (KekropClass<?> type : lineage) {
            if (type instanceof KekropPlainClass plain && plain.getSuperClassType() != null) {
                String parent = plain.getSuperClassType().getName();
                if (!"java.lang.Object".equals(parent) && resolver.apply(parent) == null) {
                    return true;
                }
            }
            for (KekropComplexType face : interfacesOf(type)) {
                if (!OpenApiFragmentGenerator.isJdkName(face.getName())
                        && resolver.apply(face.getName()) == null) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isIgnore(@NotNull ReadOnlyKekropAnnotationMap map) {
        KekropAnnotation ignore = JacksonNames.find(map, JacksonNames.JSON_IGNORE_QNAME);
        return ignore != null && !JacksonNames.valuesOf(ignore).contains(Boolean.FALSE);
    }

    /** The annotations by which Jackson sees a member whatever its access level. */
    private static boolean makesProperty(@NotNull ReadOnlyKekropAnnotationMap map, boolean write) {
        if (namesProperty(map, write ? "JsonGetter" : "JsonSetter")
                || JacksonNames.find(map, JACKSON + "JsonManagedReference") != null) {
            return true;
        }
        return write
                ? JacksonNames.find(map, JSON_SERIALIZE) != null
                        || JacksonNames.find(map, JACKSON + "JsonRawValue") != null
                : JacksonNames.find(map, JACKSON + "JsonMerge") != null
                        || JacksonNames.find(map, BodyCheckGenerator.JSON_DESERIALIZE_QNAME)
                                != null;
    }

    /**
     * A method, of the class or inherited, that an annotation binds to the member: by one of its names, or by
     * being named like the field.
     */
    private static boolean isNamedByMethod(
            @NotNull List<KekropClass<?>> lineage, @NotNull KekropField field) {
        List<String> names = namesOf(lineage, field);
        for (KekropClass<?> type : lineage) {
            for (Object candidate : type.getDeclaredMethods()) {
                if (!(candidate instanceof KekropPlainMethod method)
                        || method.getModifierList().contains(KekropModifier.STATIC)) {
                    continue;
                }
                if (JacksonNames.isNamedAccessor(method, field.getName())) {
                    return true;
                }
                for (String qName :
                        List.of(
                                JacksonNames.JSON_PROPERTY_QNAME,
                                JacksonNames.JSON_SETTER_QNAME,
                                JacksonNames.JSON_GETTER_QNAME)) {
                    KekropAnnotation annotation =
                            JacksonNames.find(method.getAnnotationMap(), qName);
                    if (annotation != null
                            && JacksonNames.valuesOf(annotation).stream()
                                    .anyMatch(value ->
                                            value instanceof String text && names.contains(text))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** The one-argument methods of the lineage that are named like the field and annotated as its accessor. */
    @NotNull
    private static List<KekropPlainMethod> fluentSetters(
            @NotNull List<KekropClass<?>> lineage, @NotNull KekropField field) {
        List<KekropPlainMethod> setters = new ArrayList<>();
        for (KekropClass<?> type : lineage) {
            for (Object candidate : type.getDeclaredMethods()) {
                if (candidate instanceof KekropPlainMethod method
                        && method.getParameterList().size() == 1
                        && JacksonNames.isNamedAccessor(method, field.getName())) {
                    setters.add(method);
                }
            }
        }
        return setters;
    }

    /**
     * A constructor binds the member (WEB-HANDLER-CONSTRUCTORS-3): a parameter of a candidate is one property
     * with it, or, in doubt, a candidate is named only partly, or a constructor with parameters names none and
     * no constructor is fully named.
     */
    private static boolean mayBeBoundByConstructor(
            @NotNull List<KekropClass<?>> lineage, @NotNull KekropField field) {
        if (!(lineage.getFirst() instanceof KekropPlainClass plain)) {
            return false;
        }
        List<List<Parameter>> constructors =
                constructorsOf(plain).stream().map(Declared::parameters).toList();
        Creators creators = creatorsOf(plain);
        boolean partly =
                creators.candidates().stream()
                        .anyMatch(parameters ->
                                parameters.stream().anyMatch(p -> p.name() != null)
                                        && !isFullyNamed(parameters));
        boolean unnamed =
                constructors.stream().noneMatch(MemberBinding::isFullyNamed)
                        && constructors.stream()
                                .anyMatch(parameters ->
                                        !parameters.isEmpty()
                                                && parameters.stream()
                                                        .allMatch(p -> p.name() == null));
        return partly || unnamed || !takingParameters(creators, plain, field).isEmpty();
    }

    private static boolean hasVisibleGetter(
            @NotNull List<KekropClass<?>> lineage, @NotNull KekropField field) {
        for (KekropClass<?> type : lineage) {
            for (Object candidate : type.getDeclaredMethods()) {
                if (!(candidate instanceof KekropPlainMethod method)
                        || method.getModifierList().contains(KekropModifier.STATIC)
                        || !method.getParameterList().isEmpty()) {
                    continue;
                }
                AccessLevel access = method.getModifierList().getAccessLevel();
                if (isAccessorOf(method, "get", field)
                        && isVisible(lineage, "getterVisibility", access, false)) {
                    return true;
                }
                // Jackson knows an is-getter only for a boolean.
                String returned = method.getReturnType().getType().getName();
                if (isAccessorOf(method, "is", field)
                        && ("boolean".equals(returned) || "java.lang.Boolean".equals(returned))
                        && isVisible(lineage, "isGetterVisibility", access, false)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Whether the method is {@code <prefix><Name>} of the field, by the Java or the legacy bean capitalisation. */
    private static boolean isAccessorOf(
            @NotNull KekropPlainMethod method, @NotNull String prefix, @NotNull KekropField field) {
        String name = method.getName();
        if (name.length() <= prefix.length() || !name.startsWith(prefix)) {
            return false;
        }
        String property = name.substring(prefix.length());
        return property.equals(capitalised(field.getName()))
                || beanPropertyName(property).equals(field.getName());
    }

    /**
     * Jackson's legacy bean naming: the whole leading run of capitals is lowercased ({@code URL} is {@code url}).
     *
     * @param property the accessor name without its prefix, never {@code null}
     * @return the property name, never {@code null}
     */
    @NotNull
    static String beanPropertyName(@NotNull String property) {
        int end = 0;
        while (end < property.length() && Character.isUpperCase(property.charAt(end))) {
            end++;
        }
        return property.substring(0, end).toLowerCase(Locale.ROOT) + property.substring(end);
    }

    // === the narrow answer for a plain class
    // ======================================================

    /**
     * For a read, a setter decides alone when there is one (Jackson reads its parameter type); a getter makes a
     * non-{@code transient} field writable. For a write, the getter decides alone when there is one.
     * An {@code is} getter is not looked for.
     */
    private static boolean surelyHandles(
            @NotNull List<KekropClass<?>> lineage, @NotNull KekropField field, boolean write) {
        KekropPlainMethod getter = null;
        String capital = capitalised(field.getName());
        for (Object candidate : lineage.getFirst().getDeclaredMethods()) {
            if (candidate instanceof KekropPlainMethod method
                    && !method.getModifierList().contains(KekropModifier.STATIC)
                    && method.getParameterList().isEmpty()
                    && method.getName().equals("get" + capital)
                    && (namesProperty(method.getAnnotationMap(), "JsonGetter")
                            || isVisible(
                                    lineage,
                                    "getterVisibility",
                                    method.getModifierList().getAccessLevel(),
                                    false))) {
                getter = method;
            }
        }
        if (!write) {
            List<KekropPlainMethod> setters = setters(lineage, field, false);
            if (!setters.isEmpty()) {
                return setters.stream().anyMatch(setter -> isSameType(setter, field));
            }
        } else if (getter != null) {
            return OpenApiFragmentGenerator.canonicalTypeId(getter.getReturnType().getType())
                    .equals(OpenApiFragmentGenerator.canonicalTypeId(field.getType()));
        }
        boolean transientField = field.getModifierList().contains(KekropModifier.TRANSIENT);
        return namesProperty(field.getAnnotationMap(), write ? "JsonGetter" : "JsonSetter")
                || getter != null && !transientField
                || !transientField
                        && isVisible(
                                lineage,
                                "fieldVisibility",
                                field.getModifierList().getAccessLevel(),
                                false);
    }

    // === shared pieces
    // ============================================================================

    /** The visible setters of the field, of the declaring class alone or of the whole lineage. */
    @NotNull
    private static List<KekropPlainMethod> setters(
            @NotNull List<KekropClass<?>> lineage, @NotNull KekropField field, boolean inherited) {
        List<KekropPlainMethod> setters = new ArrayList<>();
        String declared = "set" + capitalised(field.getName());
        for (KekropClass<?> type : inherited ? lineage : lineage.subList(0, 1)) {
            for (Object candidate : type.getDeclaredMethods()) {
                if (candidate instanceof KekropPlainMethod method
                        && !method.getModifierList().contains(KekropModifier.STATIC)
                        && method.getParameterList().size() == 1
                        && (inherited
                                ? isAccessorOf(method, "set", field)
                                : method.getName().equals(declared))
                        && (namesProperty(method.getAnnotationMap(), "JsonSetter")
                                || isVisible(
                                        lineage,
                                        "setterVisibility",
                                        method.getModifierList().getAccessLevel(),
                                        true))) {
                    setters.add(method);
                }
            }
        }
        return setters;
    }

    private static boolean isSameType(
            @NotNull KekropPlainMethod setter, @NotNull KekropField field) {
        return OpenApiFragmentGenerator.canonicalTypeId(
                        setter.getParameterList().iterator().next().getType())
                .equals(OpenApiFragmentGenerator.canonicalTypeId(field.getType()));
    }

    @NotNull
    private static String capitalised(@NotNull String name) {
        return Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    /**
     * {@code type} and every class and interface it inherits from that is known and outside the JDK, the nearest
     * first. Jackson takes class and accessor annotations from all of them.
     * The model carries no default method of an interface, so an annotation on one is not seen.
     *
     * @param type     the class to start from, never {@code null}
     * @param resolver resolves a qualified type name to its model, {@code null} if unknown; never {@code null} itself
     * @return the lineage, never empty
     */
    @NotNull
    static List<KekropClass<?>> lineageOf(
            @NotNull KekropClass<?> type, @NotNull Function<String, KekropClass<?>> resolver) {
        List<KekropClass<?>> lineage = new ArrayList<>();
        lineage.add(type);
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < lineage.size(); i++) {
            List<KekropComplexType> parents = new ArrayList<>();
            if (lineage.get(i) instanceof KekropPlainClass plain
                    && plain.getSuperClassType() != null) {
                parents.add(plain.getSuperClassType());
            }
            parents.addAll(interfacesOf(lineage.get(i)));
            for (KekropComplexType parent : parents) {
                if (!OpenApiFragmentGenerator.isJdkName(parent.getName())
                        && seen.add(parent.getName())) {
                    KekropClass<?> resolved = resolver.apply(parent.getName());
                    if (resolved != null) {
                        lineage.add(resolved);
                    }
                }
            }
        }
        return lineage;
    }

    @NotNull
    private static List<KekropComplexType> interfacesOf(@NotNull KekropClass<?> type) {
        List<KekropComplexType> interfaces = new ArrayList<>();
        switch (type) {
            case KekropPlainClass plain -> plain.getInterfaceList().forEach(interfaces::add);
            case KekropRecord record -> record.getInterfaceList().forEach(interfaces::add);
            case KekropInterface iface -> iface.getInterfaceList().forEach(interfaces::add);
            default -> {}
        }
        return interfaces;
    }

    /**
     * The nearest class-level annotation of that name in the lineage.
     *
     * @param lineage the class and what it inherits from ({@link #lineageOf}), never {@code null}
     * @param qName   the annotation's qualified name, never {@code null}
     * @return the annotation, or {@code null} when no class of the lineage carries it
     */
    @Nullable
    static KekropAnnotation classAnnotation(
            @NotNull List<KekropClass<?>> lineage, @NotNull String qName) {
        for (KekropClass<?> type : lineage) {
            KekropAnnotation annotation = JacksonNames.find(type.getAnnotationMap(), qName);
            if (annotation != null) {
                return annotation;
            }
        }
        return null;
    }

    /**
     * The annotations of the member, with those of the accessors of the same name that it inherits.
     *
     * @param lineage the declaring class and what it inherits from ({@link #lineageOf}), never {@code null}
     * @param field   the member, never {@code null}
     * @return the annotation maps, the field's own first, never {@code null}
     */
    @NotNull
    static List<ReadOnlyKekropAnnotationMap> memberMaps(
            @NotNull List<KekropClass<?>> lineage, @NotNull KekropField field) {
        List<ReadOnlyKekropAnnotationMap> maps =
                new ArrayList<>(JacksonNames.annotationMapsOf(lineage.getFirst(), field));
        String name = field.getName();
        String capital = capitalised(name);
        for (KekropClass<?> parent : lineage.subList(1, lineage.size())) {
            for (Object candidate : parent.getDeclaredMethods()) {
                if (candidate instanceof KekropPlainMethod method
                        && !method.getModifierList().contains(KekropModifier.STATIC)
                        && (method.getName().equals(name)
                                || method.getName().equals("get" + capital)
                                || method.getName().equals("is" + capital)
                                || method.getName().equals("set" + capital))) {
                    maps.add(method.getAnnotationMap());
                }
            }
        }
        return maps;
    }

    /**
     * Whether an annotation in {@code map} stands for others ({@code @JacksonAnnotationsInside}).
     *
     * @param map      the annotations of one place, never {@code null}
     * @param resolver resolves a qualified type name to its model, {@code null} if unknown; never {@code null} itself
     * @return {@code true} for a bundle
     */
    static boolean isBundle(
            @NotNull ReadOnlyKekropAnnotationMap map,
            @NotNull Function<String, KekropClass<?>> resolver) {
        for (KekropComplexType type : map.keySet()) {
            if (bundleOf(type, resolver) != null) {
                return true;
            }
        }
        return false;
    }

    /**
     * The annotation type {@code type} when it is a bundle ({@code @JacksonAnnotationsInside}).
     *
     * @param type     the type of an annotation, never {@code null}
     * @param resolver resolves a qualified type name to its model, {@code null} if unknown; never {@code null} itself
     * @return the model of the bundle, {@code null} when the annotation is none or unknown
     */
    @Nullable
    static KekropClass<?> bundleOf(
            @NotNull KekropComplexType type, @NotNull Function<String, KekropClass<?>> resolver) {
        KekropClass<?> annotation = resolver.apply(type.getName());
        return annotation != null
                        && JacksonNames.find(
                                        annotation.getAnnotationMap(),
                                        JACKSON + "JacksonAnnotationsInside")
                                != null
                ? annotation
                : null;
    }

    /**
     * Whether the class is written in a form of its own ({@code @JsonSerialize} or {@code @JsonValue}).
     *
     * @param lineage the class and what it inherits from ({@link #lineageOf}), never {@code null}
     * @return {@code true} when its members do not say what is written
     */
    static boolean writesItself(@NotNull List<KekropClass<?>> lineage) {
        if (classAnnotation(lineage, JSON_SERIALIZE) != null) {
            return true;
        }
        String jsonValue = JACKSON + "JsonValue";
        for (KekropClass<?> type : lineage) {
            for (KekropField field : type.getFieldMap().values()) {
                if (JacksonNames.find(field.getAnnotationMap(), jsonValue) != null) {
                    return true;
                }
            }
            for (Object candidate : type.getDeclaredMethods()) {
                if (candidate instanceof KekropPlainMethod method
                        && JacksonNames.find(method.getAnnotationMap(), jsonValue) != null) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Whether an annotation in {@code map} makes its member a property even when Jackson would not see it. */
    private static boolean namesProperty(
            @NotNull ReadOnlyKekropAnnotationMap map, @NotNull String accessorAnnotation) {
        return JacksonNames.find(map, JacksonNames.JSON_PROPERTY_QNAME) != null
                || JacksonNames.find(map, JACKSON + "JsonFormat") != null
                || JacksonNames.find(map, JACKSON + "JsonView") != null
                || JacksonNames.find(map, JACKSON + accessorAnnotation) != null;
    }

    /**
     * Whether Jackson sees a member by its access level: by default every setter and a {@code public} field or
     * getter, otherwise what the class's {@code @JsonAutoDetect} says.
     */
    private static boolean isVisible(
            @NotNull List<KekropClass<?>> lineage,
            @NotNull String setting,
            @NotNull AccessLevel access,
            boolean anyByDefault) {
        KekropAnnotation annotation = classAnnotation(lineage, JACKSON + "JsonAutoDetect");
        var parameter = annotation == null ? null : annotation.getValues().get(setting);
        String level =
                parameter != null && parameter.getValue() instanceof KekropEnumConstantRef constant
                        ? constant.getConstantName()
                        : "DEFAULT";
        return switch (level) {
            case "ANY" -> true;
            case "NONE" -> false;
            case "NON_PRIVATE" -> access != AccessLevel.PRIVATE;
            case "PROTECTED_AND_PUBLIC" ->
                    access == AccessLevel.PROTECTED || access == AccessLevel.PUBLIC;
            case "PUBLIC_ONLY" -> access == AccessLevel.PUBLIC;
            default -> anyByDefault || access == AccessLevel.PUBLIC;
        };
    }
}
