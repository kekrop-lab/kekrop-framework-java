package org.kekrop.web.handler.route;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameter;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.record.KekropRecord;
import org.kekrop.model.ast.field.KekropField;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;

/**
 * The names Jackson reads and writes a DTO member by, shared by everything that must agree with it: the generated
 * body check ({@link BodyCheckGenerator}, WEB-HANDLER-BODYVALIDATION-8), the union tag lookup
 * ({@link UnionSupport}) and the OpenAPI / AsyncAPI object schemas (WEB-HANDLER-RECORDS-12).
 *
 * <p>Why one helper: the schema, the required-member check and the discriminator-collision check each answer
 * "what is this member called on the wire", and a second derivation would let a document promise a name the
 * mapper does not read. The names are read from the model's annotations at build time, never by reflection, and
 * only for the standard naming strategies: a custom {@code @JsonNaming} strategy cannot be translated and is
 * left to the callers to refuse or skip. Stateless and thread-safe.
 */
final class JacksonNames {

    static final String JSON_PROPERTY_QNAME = "com.fasterxml.jackson.annotation.JsonProperty";
    static final String JSON_ALIAS_QNAME = "com.fasterxml.jackson.annotation.JsonAlias";
    static final String JSON_IGNORE_QNAME = "com.fasterxml.jackson.annotation.JsonIgnore";
    static final String JSON_SETTER_QNAME = "com.fasterxml.jackson.annotation.JsonSetter";
    static final String JSON_GETTER_QNAME = "com.fasterxml.jackson.annotation.JsonGetter";
    static final String JSON_NAMING_QNAME = "com.fasterxml.jackson.databind.annotation.JsonNaming";
    static final String JSON_IGNORE_PROPERTIES_QNAME =
            "com.fasterxml.jackson.annotation.JsonIgnoreProperties";

    private JacksonNames() {}

    // === Jackson names
    // ============================================================================

    /**
     * Every name Jackson binds the member by: its explicit names ({@code @JsonProperty}, {@code @JsonSetter},
     * {@code @JsonGetter}) or, with none, its Java name run through the class-level naming strategy; then its
     * {@code @JsonAlias} spellings. The first is the primary lookup (and the name a schema or a write uses), the
     * rest are tried when it is absent. The annotations are read from every place Jackson looks
     * ({@link #annotationMapsOf}); a repeated spelling is listed once. Constructor parameters are not looked at:
     * {@link MemberBinding#jsonNames} is the answer that includes the names they add.
     *
     * @param dto    the class that declares {@code field}, never {@code null}
     * @param field  the member, never {@code null}
     * @param naming the simple name of the class's standard naming strategy, or {@code null} for none
     *               ({@link #namingStrategyOf}); applied only when the member has no explicit name
     * @return the names in lookup order, never {@code null} and never empty
     */
    @NotNull
    static List<String> jsonNames(
            @NotNull KekropClass<?> dto, @NotNull KekropField field, @Nullable String naming) {
        return jsonNames(dto, field, naming, List.of(), List.of());
    }

    /**
     * {@link #jsonNames(KekropClass, KekropField, String)} with the names a constructor parameter of the same
     * property adds: a {@code @JsonProperty} value of the parameter is the name when the member has none of its own,
     * and one more accepted name otherwise. {@link MemberBinding#jsonNames} supplies them.
     */
    @NotNull
    static List<String> jsonNames(
            @NotNull KekropClass<?> dto,
            @NotNull KekropField field,
            @Nullable String naming,
            @NotNull List<String> parameterNames,
            @NotNull List<String> parameterAliases) {
        List<String> names = explicitNames(dto, field);
        List<String> aliases = new ArrayList<>();
        for (ReadOnlyKekropAnnotationMap map : annotationMapsOf(dto, field)) {
            KekropAnnotation alias = find(map, JSON_ALIAS_QNAME);
            if (alias != null) {
                // @JsonAlias is array-valued: read every element, never a single value.
                for (Object item : valuesOf(alias)) {
                    aliases.add(String.valueOf(item));
                }
            }
        }
        if (names.isEmpty()) {
            names.add(
                    !parameterNames.isEmpty()
                            ? parameterNames.getFirst()
                            : naming == null
                                    ? field.getName()
                                    : translate(naming, field.getName()));
        }
        aliases.addAll(parameterNames);
        aliases.addAll(parameterAliases);
        for (String alias : aliases) {
            if (!names.contains(alias)) {
                names.add(alias);
            }
        }
        return names;
    }

    /**
     * The names that are the member's own, without any alias: its explicit ones, or else its Java name run
     * through the naming strategy.
     */
    @NotNull
    static List<String> ownNames(
            @NotNull KekropClass<?> dto, @NotNull KekropField field, @Nullable String naming) {
        List<String> names = explicitNames(dto, field);
        if (names.isEmpty()) {
            names.add(naming == null ? field.getName() : translate(naming, field.getName()));
        }
        return names;
    }

    @NotNull
    private static List<String> explicitNames(
            @NotNull KekropClass<?> dto, @NotNull KekropField field) {
        List<String> names = new ArrayList<>();
        for (ReadOnlyKekropAnnotationMap map : annotationMapsOf(dto, field)) {
            for (String qName :
                    List.of(JSON_PROPERTY_QNAME, JSON_SETTER_QNAME, JSON_GETTER_QNAME)) {
                KekropAnnotation explicit = find(map, qName);
                if (explicit != null
                        && !valuesOf(explicit).isEmpty()
                        && valuesOf(explicit).getFirst() instanceof String s
                        && !s.isEmpty()
                        && !names.contains(s)) {
                    names.add(s);
                }
            }
        }
        return names;
    }

    // === class-level @JsonIgnoreProperties
    // ========================================================

    /**
     * The names a class-level {@code @JsonIgnoreProperties} lists: Jackson reads and drops them, so a strict body
     * does not report them (WEB-HANDLER-STRICTBODY-2).
     *
     * @param dto the class to inspect, never {@code null}
     * @return the listed names, empty when the class has no such annotation, never {@code null}
     */
    @NotNull
    static List<String> ignoredPropertyNames(@NotNull KekropClass<?> dto) {
        KekropAnnotation ignore = find(dto.getAnnotationMap(), JSON_IGNORE_PROPERTIES_QNAME);
        List<String> names = new ArrayList<>();
        if (ignore != null) {
            for (Object value : valuesOf(ignore)) {
                names.add(String.valueOf(value));
            }
        }
        return names;
    }

    /**
     * Whether a class-level {@code @JsonIgnoreProperties} sets {@code ignoreUnknown = true}.
     *
     * @param dto the class to inspect, never {@code null}
     * @return {@code true} when unknown members are declared ignorable on the class
     */
    static boolean ignoresUnknown(@NotNull KekropClass<?> dto) {
        KekropAnnotation ignore = find(dto.getAnnotationMap(), JSON_IGNORE_PROPERTIES_QNAME);
        KekropAnnotationParameter parameter =
                ignore == null ? null : ignore.getValues().get("ignoreUnknown");
        if (parameter == null) {
            return false;
        }
        for (Object value : parameter.getValues()) {
            if (Boolean.TRUE.equals(value)) {
                return true;
            }
        }
        return false;
    }

    // === Jackson's standard naming strategies ===================================================

    /**
     * The simple name of the standard strategy a class-level {@code @JsonNaming} names, or {@code null}
     * when the DTO has none. A strategy this generator cannot translate never reaches here
     * (the body check stops the DTO first).
     *
     * @param dto the class to inspect, never {@code null}
     * @return the strategy's simple name, or {@code null} when there is no {@code @JsonNaming} or its strategy
     *         is not a standard one ({@link #standardStrategy})
     */
    @Nullable
    static String namingStrategyOf(@NotNull KekropClass<?> dto) {
        KekropAnnotation naming = find(dto.getAnnotationMap(), JSON_NAMING_QNAME);
        return naming == null ? null : standardStrategy(naming);
    }

    /**
     * The standard strategy class a {@code @JsonNaming} names, as its simple name; {@code null} for any other class.
     * Both the current {@code PropertyNamingStrategies} and the deprecated {@code PropertyNamingStrategy} owner are
     * recognised, as is a nested-class binary name ({@code $}).
     *
     * @param naming the {@code @JsonNaming} annotation, never {@code null}
     * @return one of the six standard strategy names, or {@code null}
     */
    @Nullable
    static String standardStrategy(@NotNull KekropAnnotation naming) {
        List<Object> values = valuesOf(naming);
        if (values.size() != 1 || !(values.getFirst() instanceof KekropType type)) {
            return null;
        }
        String name = type.getName().replace('$', '.');
        for (String owner :
                List.of(
                        "com.fasterxml.jackson.databind.PropertyNamingStrategies.",
                        "com.fasterxml.jackson.databind.PropertyNamingStrategy.")) {
            if (name.startsWith(owner)) {
                String simple = name.substring(owner.length());
                switch (simple) {
                    case "SnakeCaseStrategy",
                            "KebabCaseStrategy",
                            "LowerCamelCaseStrategy",
                            "UpperCamelCaseStrategy",
                            "LowerCaseStrategy",
                            "LowerDotCaseStrategy" -> {
                        return simple;
                    }
                    default -> {
                        return null;
                    }
                }
            }
        }
        return null;
    }

    /** Jackson's own translation of a Java property name by one of its standard strategies. */
    @NotNull
    static String translate(@NotNull String strategy, @NotNull String name) {
        return switch (strategy) {
            case "SnakeCaseStrategy" -> snakeCase(name);
            case "KebabCaseStrategy" -> lowerCaseWithSeparator(name, '-');
            case "LowerDotCaseStrategy" -> lowerCaseWithSeparator(name, '.');
            case "LowerCaseStrategy" -> name.toLowerCase(Locale.ROOT);
            case "UpperCamelCaseStrategy" ->
                    name.isEmpty() || Character.isUpperCase(name.charAt(0))
                            ? name
                            : Character.toUpperCase(name.charAt(0)) + name.substring(1);
            default -> name; // LowerCamelCaseStrategy keeps the Java name
        };
    }

    /** {@code PropertyNamingStrategies.SnakeCaseStrategy#translate}. */
    @NotNull
    private static String snakeCase(@NotNull String input) {
        StringBuilder result = new StringBuilder(input.length() * 2);
        boolean wasPrevTranslated = false;
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (i > 0 || c != '_') {
                if (Character.isUpperCase(c)) {
                    if (!wasPrevTranslated
                            && !result.isEmpty()
                            && result.charAt(result.length() - 1) != '_') {
                        result.append('_');
                    }
                    c = Character.toLowerCase(c);
                    wasPrevTranslated = true;
                } else {
                    wasPrevTranslated = false;
                }
                result.append(c);
            }
        }
        return result.isEmpty() ? input : result.toString();
    }

    /** {@code PropertyNamingStrategies.NamingBase#translateLowerCaseWithSeparator}. */
    @NotNull
    private static String lowerCaseWithSeparator(@NotNull String input, char separator) {
        if (input.isEmpty()) {
            return input;
        }
        StringBuilder result = new StringBuilder(input.length() + (input.length() >> 1));
        int upperCount = 0;
        for (int i = 0; i < input.length(); i++) {
            char ch = input.charAt(i);
            char lc = Character.toLowerCase(ch);
            if (lc == ch) {
                if (upperCount > 1) {
                    result.insert(result.length() - 1, separator);
                }
                upperCount = 0;
            } else {
                if (upperCount == 0 && i > 0) {
                    result.append(separator);
                }
                upperCount++;
            }
            result.append(lc);
        }
        return result.toString();
    }

    /**
     * Whether Jackson skips the member: it carries {@code @JsonIgnore} (not {@code @JsonIgnore(false)}) on any of
     * the places {@link #annotationMapsOf} lists. An ignored member is neither checked nor documented in a JSON body (a multipart part binds by the Java
     * field name and keeps it, WEB-HANDLER-MULTIPART-3).
     *
     * @param dto   the class that declares {@code field}, never {@code null}
     * @param field the member, never {@code null}
     * @return {@code true} when the member is ignored
     */
    static boolean isIgnored(@NotNull KekropClass<?> dto, @NotNull KekropField field) {
        for (ReadOnlyKekropAnnotationMap map : annotationMapsOf(dto, field)) {
            KekropAnnotation ignore = find(map, JSON_IGNORE_QNAME);
            if (ignore != null && !valuesOf(ignore).contains(Boolean.FALSE)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Where Jackson looks for a member's annotations: the field (or record component), the record's accessor
     * (javac copies a {@code METHOD}-target annotation there), a plain class's getter or setter, and a method
     * named like the field that {@code @JsonProperty}, {@code @JsonSetter} or {@code @JsonGetter} makes its
     * accessor. The field's own map is always first.
     *
     * @param dto   the class that declares {@code field}, never {@code null}
     * @param field the member, never {@code null}
     * @return the annotation maps, never {@code null}
     */
    @NotNull
    static List<ReadOnlyKekropAnnotationMap> annotationMapsOf(
            @NotNull KekropClass<?> dto, @NotNull KekropField field) {
        List<ReadOnlyKekropAnnotationMap> maps = new ArrayList<>();
        maps.add(field.getAnnotationMap());
        String name = field.getName();
        String capital = Character.toUpperCase(name.charAt(0)) + name.substring(1);
        for (Object candidate : dto.getDeclaredMethods()) {
            if (!(candidate instanceof KekropPlainMethod method)
                    || method.getModifierList().contains(KekropModifier.STATIC)) {
                continue;
            }
            String methodName = method.getName();
            int parameters = method.getParameterList().size();
            boolean reader =
                    parameters == 0
                            && (methodName.equals(name) && dto instanceof KekropRecord
                                    || methodName.equals("get" + capital)
                                    || methodName.equals("is" + capital));
            boolean writer = parameters == 1 && methodName.equals("set" + capital);
            if (reader || writer || isNamedAccessor(method, name)) {
                maps.add(method.getAnnotationMap());
            }
        }
        return maps;
    }

    /**
     * Whether the method is named like the member and annotated as its accessor, so that Jackson takes the
     * property name from the method name or the annotation.
     *
     * @param method a method of the class or one it inherits from, never {@code null}
     * @param name   the member's Java name, never {@code null}
     * @return {@code true} for a fluent accessor such as {@code @JsonProperty String name()}
     */
    static boolean isNamedAccessor(@NotNull KekropPlainMethod method, @NotNull String name) {
        ReadOnlyKekropAnnotationMap map = method.getAnnotationMap();
        return method.getName().equals(name)
                && method.getParameterList().size() <= 1
                && !method.getModifierList().contains(KekropModifier.STATIC)
                && (find(map, JSON_PROPERTY_QNAME) != null
                        || find(map, JSON_SETTER_QNAME) != null
                        || find(map, JSON_GETTER_QNAME) != null);
    }

    /**
     * The annotation of the given qualified name in {@code map}, matched by name.
     *
     * @param map   the annotations to search, never {@code null}
     * @param qName the annotation's qualified name, never {@code null}
     * @return the annotation, or {@code null} when absent
     */
    @Nullable
    static KekropAnnotation find(@NotNull ReadOnlyKekropAnnotationMap map, @NotNull String qName) {
        for (KekropComplexType type : map.keySet()) {
            if (type.getName().equals(qName)) {
                return map.get(type);
            }
        }
        return null;
    }

    /** Every element of the annotation's {@code value} parameter; empty when it is not written out. */
    @NotNull
    static List<Object> valuesOf(@NotNull KekropAnnotation annotation) {
        KekropAnnotationParameter parameter = annotation.getValues().get("value");
        List<Object> values = new ArrayList<>();
        if (parameter != null) {
            for (Object value : parameter.getValues()) {
                values.add(value);
            }
        }
        return values;
    }
}
