package org.kekrop.web.handler.route;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.enum_.KekropEnum;
import org.kekrop.model.ast.field.KekropField;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.array.KekropArrayType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.variable.KekropTypeVariable;

/**
 * Assembles the example of a body or payload type from the {@code @Example} values of its members
 * (WEB-HANDLER-OPENAPI-12). It holds every property the schema requires; a required one without an
 * {@code @Example} gets a value made from its type (WEB-HANDLER-OPENAPI-3).
 *
 * <p>The work is bounded however the types refer to each other. Each type is read once into a node, and the
 * smallest value of every node is computed once for the whole graph. The walk that then builds the example
 * starts from those values and adds to them only while its budget of {@link #MAX_VALUES} lasts, so it never
 * fails on a cycle and never grows exponentially. One instance serves one example; not thread-safe.
 */
final class ExampleAssembler {

    /** The largest number of JSON values, containers included, an example may hold. */
    private static final int MAX_VALUES = 1000;

    /** The size of a node that has no value that fits. */
    private static final int NONE = MAX_VALUES + 1;

    /** How many distinct types one example may reach, and how many type names one type may consist of. */
    private static final int MAX_TYPES = 1000;

    private static final int MAX_TYPE_NAMES = 100;

    private static final String LIST = "java.util.List";

    private enum Kind {
        LEAF,
        OBJECT,
        UNION,
        LIST
    }

    /** One type: what it is made of and the size of its smallest value. */
    private static final class Node {

        private final @NotNull String id;
        private final @NotNull KekropType type;
        private Kind kind = Kind.LEAF;
        private @Nullable Object leaf;
        private final @NotNull List<Property> properties = new ArrayList<>();
        private final @NotNull List<Node> variants = new ArrayList<>();
        private @Nullable Node element;
        private @Nullable String tagName;
        private @Nullable String tag;
        private int size = NONE;
        private @Nullable Boolean reachesExample;

        private Node(@NotNull String id, @NotNull KekropType type) {
            this.id = id;
            this.type = type;
        }
    }

    /**
     * One property of an object: a literal from its {@code @Example}, or the node of its type.
     * {@code counts} is false where only a type argument brings the type in.
     */
    private record Property(
            @NotNull String name,
            @Nullable Object literal,
            @Nullable Node node,
            boolean required,
            boolean counts) {}

    private record Value(@Nullable Object json, int size) {}

    private final @NotNull Function<String, KekropClass<?>> resolver;
    private final @NotNull Map<String, Node> nodes = new LinkedHashMap<>();
    private final @NotNull Deque<Node> unread = new ArrayDeque<>();
    private boolean endless;

    private ExampleAssembler(@NotNull Function<String, KekropClass<?>> resolver) {
        this.resolver = resolver;
    }

    /**
     * The example of {@code type}. A type that reaches no {@code @Example} has none, and neither has one for
     * which no value of at most {@link #MAX_VALUES} values fits, or whose type arguments grow without end.
     *
     * @param type      the body or payload type, never {@code null}
     * @param resolver  resolves a qualified type name to its model, {@code null} if unknown; never {@code null} itself
     * @param javaNames {@code true} to key this DTO's members by their Java names and keep a {@code @JsonIgnore}
     *                  member (a multipart body, WEB-HANDLER-MULTIPART-3); types nested below use the default rule
     * @return the example, or {@code null} when the type has none
     * @throws RouteTableException if an {@code @Example} does not parse into its member's type
     */
    @Nullable
    static Object assemble(
            @NotNull KekropType type,
            @NotNull Function<String, KekropClass<?>> resolver,
            boolean javaNames) {
        KekropClass<?> dto = resolver.apply(type.getName());
        if (!OpenApiFragmentGenerator.isDtoLike(dto)) {
            return null;
        }
        ExampleAssembler assembler = new ExampleAssembler(resolver);
        Node root = new Node("root", type);
        assembler.nodes.put(root.id, root);
        assembler.readObject(root, dto, argumentsOf(type), javaNames);
        while (!assembler.unread.isEmpty() && !assembler.endless) {
            assembler.read(assembler.unread.removeFirst());
        }
        if (assembler.endless) {
            return null;
        }
        assembler.measure();
        if (root.size == NONE || !reachesExample(root)) {
            return null;
        }
        Object example = assembler.expand(root, MAX_VALUES, new HashSet<>()).json();
        return example instanceof Map<?, ?> members && !members.isEmpty() ? members : null;
    }

    // === reading the types
    // ==========================================================================

    /** The node of a type, queued to be read when it is new. */
    @NotNull
    private Node node(@NotNull KekropType type) {
        // Judged before the identity string, which is as long as the type.
        if (typeNames(type, MAX_TYPE_NAMES) <= 0 || nodes.size() >= MAX_TYPES) {
            endless = true;
            return new Node("", type);
        }
        String id =
                type instanceof KekropArrayType array
                        ? OpenApiFragmentGenerator.canonicalTypeId(array.getType()) + "[]"
                        : OpenApiFragmentGenerator.canonicalTypeId(type);
        Node node = nodes.get(id);
        if (node == null) {
            node = new Node(id, type);
            nodes.put(id, node);
            unread.add(node);
        }
        return node;
    }

    /** What is left of {@code budget} after counting the names {@code type} consists of. */
    private static int typeNames(@NotNull KekropType type, int budget) {
        int left = budget - 1;
        if (type instanceof KekropArrayType array) {
            return typeNames(array.getType(), left);
        }
        for (KekropType argument : argumentsOf(type)) {
            if (left <= 0) {
                break;
            }
            left = typeNames(argument, left);
        }
        return left;
    }

    @NotNull
    private static List<KekropType> argumentsOf(@NotNull KekropType type) {
        List<KekropType> arguments = new ArrayList<>();
        if (type instanceof KekropComplexType complex) {
            complex.getArgumentList().forEach(argument -> arguments.add(argument.getType()));
        }
        return arguments;
    }

    private void read(@NotNull Node node) {
        KekropType type = node.type;
        if (type instanceof KekropArrayType array) {
            // The mapper reads byte[] from base64 text and char[] from text.
            switch (array.getType().getName()) {
                case "byte" -> node.leaf = "";
                case "char" -> node.leaf = "a";
                default -> list(node, array.getType());
            }
            return;
        }
        String name = type.getName();
        List<KekropType> arguments = argumentsOf(type);
        if (LIST.equals(name) && arguments.size() == 1) {
            list(node, arguments.getFirst());
            return;
        }
        KekropClass<?> resolved = resolver.apply(name);
        if (OpenApiFragmentGenerator.isDtoLike(resolved) && !isCollection(name)) {
            readObject(node, resolved, arguments, false);
        } else if (UnionSupport.isAnnotated(resolved)) {
            node.kind = Kind.UNION;
            for (UnionSupport.Variant variant :
                    UnionSupport.resolve(resolved, resolver).variants()) {
                node.variants.add(node(typeOf(variant.type())));
            }
        } else if (resolved instanceof KekropEnum enumClass && madeScalar(name) == null) {
            List<String> codes = EnumCodes.codesOf(enumClass);
            node.leaf = codes.isEmpty() ? null : codes.getFirst();
        } else if (isCollection(name)) {
            // Two type arguments, or the name, tell a map from a collection.
            if (arguments.size() == 2 || name.endsWith("Map")) {
                node.leaf = Map.of();
            } else if (arguments.isEmpty()) {
                node.leaf = List.of();
            } else {
                list(node, arguments.getFirst());
            }
        } else {
            Object scalar = madeScalar(name);
            // A JDK type without a made value is one the build cannot vouch for.
            node.leaf =
                    scalar != null || OpenApiFragmentGenerator.isJdkName(name) ? scalar : Map.of();
        }
    }

    @NotNull
    private static KekropType typeOf(@NotNull KekropClass<?> variant) {
        return new KekropComplexTypeBuilder().withQName(variant.getQName()).build();
    }

    private void list(@NotNull Node node, @NotNull KekropType element) {
        node.kind = Kind.LIST;
        node.element = node(element);
    }

    private boolean isCollection(@NotNull String typeName) {
        return BodyCheckGenerator.isCollectionOrMap(typeName, resolver, new HashSet<>());
    }

    /**
     * A value that fits the type the body check judges, not the application's own constraints
     * (WEB-HANDLER-OPENAPI-3); {@code null} for a type without one.
     */
    @Nullable
    private static Object madeScalar(@NotNull String typeName) {
        return switch (typeName) {
            case "int",
                    "java.lang.Integer",
                    "long",
                    "java.lang.Long",
                    "short",
                    "java.lang.Short",
                    "byte",
                    "java.lang.Byte",
                    "java.math.BigInteger",
                    "java.math.BigDecimal" ->
                    0;
            case "double", "java.lang.Double", "float", "java.lang.Float" -> 0.0;
            case "boolean", "java.lang.Boolean" -> false;
            case "char", "java.lang.Character" -> "a";
            case "java.lang.String", "java.lang.CharSequence" -> "string";
            case "java.time.LocalDate" -> "1970-01-01";
            case "java.time.Instant", "java.util.Date" -> "1970-01-01T00:00:00Z";
            case "java.util.UUID" -> "00000000-0000-0000-0000-000000000000";
            case "java.net.URI", "java.net.URL" -> "https://example.com";
            case "java.util.Locale" -> "en";
            case "java.util.Currency" -> "EUR";
            case "java.lang.Object" -> Map.of();
            default -> null;
        };
    }

    private void readObject(
            @NotNull Node node,
            @NotNull KekropClass<?> dto,
            @NotNull List<KekropType> typeArguments,
            boolean javaNames) {
        node.kind = Kind.OBJECT;
        Map<String, KekropType> substitution = new HashMap<>();
        var declared = OpenApiFragmentGenerator.typeParametersOf(dto);
        for (int i = 0; i < Math.min(declared.size(), typeArguments.size()); i++) {
            substitution.put(declared.get(i).getName(), typeArguments.get(i));
        }
        // A variant record carries its tag first, as its schema does (WEB-HANDLER-VARIANTS-9).
        UnionSupport.Union union = javaNames ? null : UnionSupport.unionOf(dto, resolver);
        UnionSupport.Variant variant = union == null ? null : union.variantOf(dto);
        if (union != null && variant != null) {
            node.tagName = union.by();
            node.tag = variant.tag();
        }
        // The example is a wire body: Jackson names, no @JsonIgnore member
        // (WEB-HANDLER-RECORDS-12).
        String naming = javaNames ? null : JacksonNames.namingStrategyOf(dto);
        for (KekropField field : dto.getFieldMap().values()) {
            if (field.isStatic()
                    || !javaNames && OpenApiFragmentGenerator.isLeftOut(dto, field, resolver)) {
                continue;
            }
            String name =
                    javaNames
                            ? field.getName()
                            : MemberBinding.jsonNames(dto, field, naming).getFirst();
            // A PatchField<T> member is exemplified as a member of type T
            // (WEB-HANDLER-PATCHFIELD-6).
            KekropType declaredType = PatchFieldRules.valueTypeOf(field.getType());
            boolean required = OpenApiFragmentGenerator.isRequiredMember(dto, field);
            KekropAnnotation example = OpenApiFragmentGenerator.exampleOf(field);
            if (example != null) {
                Object literal =
                        OpenApiFragmentGenerator.exampleLiteral(
                                field, declaredType, example, resolver);
                node.properties.add(new Property(name, literal, null, required, true));
                continue;
            }
            addProperty(node, name, declaredType, substitution, required);
        }
        if (!javaNames) {
            for (MemberBinding.ParameterProperty property :
                    MemberBinding.parameterProperties(dto, resolver)) {
                addProperty(
                        node,
                        property.names().getFirst(),
                        PatchFieldRules.valueTypeOf(property.type()),
                        substitution,
                        property.required());
            }
        }
    }

    private void addProperty(
            @NotNull Node node,
            @NotNull String name,
            @NotNull KekropType declaredType,
            @NotNull Map<String, KekropType> substitution,
            boolean required) {
        KekropType type = OpenApiFragmentGenerator.substituteType(declaredType, substitution);
        // A file has no JSON value: left out, and the example stays (WEB-HANDLER-OPENAPI-3).
        // An optional property can show only what an @Example below it says.
        if (isFilePart(type) || !required && !mayHoldExample(type)) {
            return;
        }
        node.properties.add(
                new Property(name, null, node(type), required, !mentionsVariable(declaredType)));
    }

    private boolean mayHoldExample(@NotNull KekropType type) {
        if (LIST.equals(type.getName()) && argumentsOf(type).size() == 1) {
            return mayHoldExample(argumentsOf(type).getFirst());
        }
        return OpenApiFragmentGenerator.isDtoLike(resolver.apply(type.getName()))
                && !isCollection(type.getName());
    }

    private static boolean isFilePart(@NotNull KekropType type) {
        String uploadedFile = OpenApiFragmentGenerator.UPLOADED_FILE;
        return uploadedFile.equals(type.getName())
                || LIST.equals(type.getName())
                        && argumentsOf(type).stream()
                                .anyMatch(element -> uploadedFile.equals(element.getName()));
    }

    private static boolean mentionsVariable(@NotNull KekropType type) {
        return switch (type) {
            case KekropTypeVariable _ -> true;
            case KekropArrayType array -> mentionsVariable(array.getType());
            default -> argumentsOf(type).stream().anyMatch(ExampleAssembler::mentionsVariable);
        };
    }

    // === the smallest values
    // ========================================================================

    /**
     * Sets every node's size to that of its smallest value: an object holds its required properties, a union its
     * smallest variant and a list nothing. Sizes only ever fall, and an object is larger than each of its required
     * values, so following the smallest values always ends.
     */
    private void measure() {
        List<Node> pending = new ArrayList<>(nodes.values()).reversed();
        boolean changed = true;
        while (changed) {
            changed = false;
            for (Node node : pending) {
                int size = sizeOf(node);
                if (size < node.size) {
                    node.size = size;
                    changed = true;
                }
            }
        }
    }

    private static int sizeOf(@NotNull Node node) {
        return switch (node.kind) {
            case LEAF -> node.leaf == null ? NONE : 1;
            case LIST -> 1;
            case UNION -> node.variants.stream().mapToInt(v -> v.size).min().orElse(NONE);
            case OBJECT -> {
                int size = node.tag == null ? 1 : 2;
                for (Property property : node.properties) {
                    if (property.required()) {
                        size += property.node() == null ? 1 : property.node().size;
                        size = Math.min(size, NONE);
                    }
                }
                yield size;
            }
        };
    }

    @NotNull
    private static Node smallestVariant(@NotNull Node union) {
        Node smallest = union.variants.getFirst();
        for (Node variant : union.variants) {
            if (variant.size < smallest.size) {
                smallest = variant;
            }
        }
        return smallest;
    }

    /** The smallest value of a node whose size is within bounds. */
    @Nullable
    private static Object smallest(@NotNull Node node) {
        return switch (node.kind) {
            case LEAF -> node.leaf;
            case LIST -> List.of();
            case UNION -> smallest(smallestVariant(node));
            case OBJECT -> {
                Map<String, Object> members = tagged(node);
                for (Property property : node.properties) {
                    if (property.required()) {
                        members.put(
                                property.name(),
                                property.node() == null
                                        ? property.literal()
                                        : smallest(property.node()));
                    }
                }
                yield members;
            }
        };
    }

    @NotNull
    private static Map<String, Object> tagged(@NotNull Node node) {
        Map<String, Object> members = new LinkedHashMap<>();
        if (node.tagName != null) {
            members.put(node.tagName, node.tag);
        }
        return members;
    }

    /** Whether an {@code @Example} is in the node or below it. */
    private static boolean reachesExample(@NotNull Node start) {
        if (start.reachesExample == null) {
            Set<Node> seen = new HashSet<>();
            Deque<Node> open = new ArrayDeque<>(List.of(start));
            boolean reaches = false;
            while (!reaches && !open.isEmpty()) {
                Node node = open.removeFirst();
                if (!seen.add(node)) {
                    continue;
                }
                if (node.element != null) {
                    open.add(node.element);
                }
                for (Property property : node.properties) {
                    if (property.node() == null) {
                        reaches = true;
                    } else if (property.counts()) {
                        open.add(property.node());
                    }
                }
            }
            start.reachesExample = reaches;
        }
        return start.reachesExample;
    }

    // === the example
    // ================================================================================

    /**
     * The value of a node with what the {@code @Example}s below it say, of at most {@code allowance} values.
     * {@code allowance} is never below the node's size, and a node already being expanded above gets its smallest
     * value.
     */
    @NotNull
    private Value expand(@NotNull Node node, int allowance, @NotNull Set<Node> above) {
        return switch (node.kind) {
            case LEAF -> new Value(node.leaf, 1);
            case LIST -> expandList(node, allowance, above);
            case UNION ->
                    above.contains(node)
                            ? new Value(smallest(node), node.size)
                            : expandUnion(node, allowance, above);
            case OBJECT ->
                    above.contains(node)
                            ? new Value(smallest(node), node.size)
                            : expandObject(node, allowance, above);
        };
    }

    @NotNull
    private Value expandList(@NotNull Node node, int allowance, @NotNull Set<Node> above) {
        Node element = node.element;
        if (element == null || element.size >= allowance || above.contains(element)) {
            return new Value(List.of(), 1);
        }
        Value value = expand(element, allowance - 1, above);
        // An element whose size fits the allowance has a value.
        return new Value(List.of(Objects.requireNonNull(value.json())), value.size() + 1);
    }

    @NotNull
    private Value expandUnion(@NotNull Node node, int allowance, @NotNull Set<Node> above) {
        above.add(node);
        Value value = expand(smallestVariant(node), allowance, above);
        above.remove(node);
        return value;
    }

    @NotNull
    private Value expandObject(@NotNull Node node, int allowance, @NotNull Set<Node> above) {
        above.add(node);
        // What the required values need is reserved; the rest is shared out in declaration order.
        int spare = allowance - node.size;
        Map<String, Object> members = tagged(node);
        for (Property property : node.properties) {
            Node type = property.node();
            if (type == null) {
                if (property.required()) {
                    members.put(property.name(), property.literal());
                } else if (spare > 0) {
                    members.put(property.name(), property.literal());
                    spare--;
                }
            } else if (property.required()) {
                Value value = expand(type, type.size + spare, above);
                members.put(property.name(), value.json());
                spare -= value.size() - type.size;
            } else if (type.size <= spare && !above.contains(type) && reachesExample(type)) {
                Value value = expand(type, spare, above);
                if (!isEmpty(value.json())) {
                    members.put(property.name(), value.json());
                }
                // Charged also when nothing is shown: the budget bounds the work, not only the
                // size.
                spare -= value.size();
            }
        }
        above.remove(node);
        return new Value(members, allowance - spare);
    }

    private static boolean isEmpty(@Nullable Object json) {
        return json instanceof Map<?, ?> map && map.isEmpty()
                || json instanceof List<?> list && list.isEmpty();
    }
}
