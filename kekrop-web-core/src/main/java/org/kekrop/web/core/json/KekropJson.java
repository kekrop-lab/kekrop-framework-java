package org.kekrop.web.core.json;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.AnnotationIntrospector;
import com.fasterxml.jackson.databind.BeanDescription;
import com.fasterxml.jackson.databind.DeserializationConfig;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import com.fasterxml.jackson.databind.cfg.MapperConfig;
import com.fasterxml.jackson.databind.deser.BeanDeserializerModifier;
import com.fasterxml.jackson.databind.deser.std.DelegatingDeserializer;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.fasterxml.jackson.databind.exc.InvalidFormatException;
import com.fasterxml.jackson.databind.introspect.AnnotatedClass;
import com.fasterxml.jackson.databind.introspect.NopAnnotationIntrospector;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.type.LogicalType;
import java.io.IOException;
import java.io.Serial;
import java.lang.reflect.Field;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Currency;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.enum_.code.Code;
import org.kekrop.web.ParameterSource;

/**
 * The JSON layer over Jackson every generated dispatcher calls ({@code WEB-CORE-JSON-1}) —
 * <b>configured once, here</b>, so no consumer ever configures Jackson themselves. Generated code (and
 * this module's own Jetty adapter) calls this layer, never Jackson directly — the same
 * {@code CrudExecutor}-not-JDBC indirection {@code kekrop-database-core} already uses in front of JDBC
 * ({@code WEB-CORE-JSON-4}).
 *
 * <p><b>Jackson is part of the public contract</b> (WEB-CORE-JSON-4): a consumer's own DTO may carry a Jackson
 * annotation (e.g. {@code @JsonFormat}, {@code @JsonProperty}) and this layer honors it, since it reads
 * that DTO with the one shared, ordinarily-configured {@link ObjectMapper} below — nothing here hides
 * or reinterprets a consumer's own Jackson usage.
 *
 * <p><b>Fixed behavior, not configurable</b> — every rule below is set once, in this class, and never
 * exposed as a per-call option:
 * <ul>
 *   <li>an unknown incoming JSON field is ignored, never a deserialization failure
 *       ({@link DeserializationFeature#FAIL_ON_UNKNOWN_PROPERTIES} off);</li>
 *   <li>{@code null} fields are omitted from serialized output ({@link JsonInclude.Include#NON_NULL});</li>
 *   <li>{@link Instant} and {@link LocalDate} — the two {@code java.time} types this framework's own
 *       accepted-type set names ({@link org.kekrop.web.core.parse.ValueParsers}) — serialize to, and
 *       parse from, their own ISO-8601 string form ({@link Instant#toString()}/{@link Instant#parse},
 *       {@link LocalDate#toString()}/{@link LocalDate#parse}), never a numeric timestamp;</li>
 *   <li>an enum is never bound from a JSON number, boolean, object or array, only from a string
 *       ({@link DeserializationFeature#FAIL_ON_NUMBERS_FOR_ENUMS} on, {@code WEB-CORE-JSON-21}), so an
 *       ordinal never binds; the read fails as a {@link KekropJsonParseException};</li>
 *   <li>scalars are read strictly ({@code WEB-CORE-JSON-1}): a number only from a JSON number, a string only
 *       from a JSON string, a boolean only from {@code true}/{@code false}; a fraction or an out-of-range
 *       value never binds an integer type, and a {@code byte} or {@link Byte} binds only -128..127. Each refusal
 *       is a {@link KekropJsonParseException}.</li>
 *   <li>an empty or blank string never binds a {@link UUID}, a {@link Currency} or a {@link Date}
 *       ({@code WEB-CORE-JSON-26}); the read fails as a {@link KekropJsonParseException}.</li>
 * </ul>
 *
 * <p>The first rule holds for a {@link org.kekrop.web.StrictBody @StrictBody} type too: refusing an undeclared
 * member is not done here but by the generated body check, which judges the parsed tree before this layer
 * binds it.
 *
 * <p><b>{@link org.kekrop.web.PatchField} travels in one direction only</b> ({@code WEB-CORE-JSON-23} to
 * {@code WEB-CORE-JSON-25}): read as absent, cleared or a value, never written ({@code PatchFieldModule}).
 *
 * <p><b>{@link ParameterSource} travels as its lowercase wire name</b> ({@code query}, {@code header},
 * {@code cookie}) — the {@code in} member of a {@link org.kekrop.web.KekropViolation} in a problem
 * body. {@code kekrop-web} carries no Jackson dependency, so this layer teaches the one
 * shared mapper the mapping; reading back an unrecognised name is a deserialization failure.
 *
 * <p><b>An enum constant travels as its code</b> ({@code WEB-CORE-JSON-12}): its {@link Code} value, or its
 * Java name without one. The one shared mapper reads {@link Code} through Jackson's own annotation
 * introspection; a constant's Java name that differs from its code is not accepted. An enum whose codes
 * are blank or not distinct fails fast, naming the enum, the constants and the code
 * ({@code WEB-CORE-JSON-13}).
 *
 * <p><b>A {@link org.kekrop.web.Variants @Variants} union travels as one JSON object whose discriminator
 * property names the variant</b> ({@code WEB-CORE-JSON-14} to {@code WEB-CORE-JSON-17}). Wherever a union is
 * the target type, the read takes the discriminator from anywhere in the object and binds the object to the
 * permitted record with that tag; a record of a union is always written with its tag first. A missing,
 * non-string or unknown tag is a {@link KekropJsonParseException} carrying the discriminator and the allowed
 * tags. The mechanism is {@link VariantsModule}'s closed set of permitted records, never Jackson's
 * polymorphic default typing ({@code WEB-CORE-JSON-10}), so a class name in a payload is never resolved.
 *
 * <p><b>Deliberately no dependency on {@code jackson-datatype-jsr310}.</b> That module's own
 * {@code JavaTimeModule} would also enable every OTHER {@code java.time} type (e.g.
 * {@code LocalDateTime}, {@code ZonedDateTime}) that this framework deliberately excludes from its own
 * type universe (a zone-less wall clock in a public API is a design error). A small hand-written
 * {@link SimpleModule} covering exactly the two {@code java.time} types this framework actually accepts
 * keeps that exclusion real for a JSON body too, not only for a path/query/header/cookie parameter, and
 * adds no new third-party dependency to this module's own, already-declared {@code jackson-databind}
 * ({@code WEB-CORE-JSON-6}).
 *
 * <p><b>Write failures are the server's own fault, read failures are the request's own fault</b> — see
 * {@link KekropJsonWriteException} and {@link KekropJsonParseException} for the reasoning; each method
 * below wraps Jackson's own checked {@link JsonProcessingException} into whichever of the two actually
 * applies to it.
 *
 * <p>Not instantiable — every member is static.
 */
public final class KekropJson {

    private static final ObjectMapper MAPPER = buildMapper();

    private KekropJson() {}

    private static @NotNull ObjectMapper buildMapper() {
        SimpleModule javaTimeModule = new SimpleModule("KekropWebCoreJavaTime");
        javaTimeModule.addSerializer(Instant.class, new InstantSerializer());
        javaTimeModule.addDeserializer(Instant.class, new InstantDeserializer());
        javaTimeModule.addSerializer(LocalDate.class, new LocalDateSerializer());
        javaTimeModule.addDeserializer(LocalDate.class, new LocalDateDeserializer());

        // kekrop-web carries no Jackson dependency, so the lowercase wire form of ParameterSource
        // (the
        // "in" member of an errors[] entry) is taught to the one shared mapper here.
        SimpleModule violationModule = new SimpleModule("KekropWebCoreViolation");
        violationModule.addSerializer(ParameterSource.class, new ParameterSourceSerializer());
        violationModule.addDeserializer(ParameterSource.class, new ParameterSourceDeserializer());

        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(javaTimeModule);
        mapper.registerModule(violationModule);
        // A @Variants union binds by its discriminator property from its closed set of permitted
        // records; this
        // is not polymorphic default typing, which stays off (WEB-CORE-JSON-10).
        mapper.registerModule(new VariantsModule());
        SimpleModule strictModule = new SimpleModule("KekropWebCoreStrictScalars");
        strictModule.setDeserializerModifier(new StrictByteModifier());
        mapper.registerModule(strictModule);
        mapper.registerModule(new PatchFieldModule());
        // Jackson's own introspection hook for enum wire names, paired over the default
        // introspector: ours
        // receives the names the default already derived and replaces the coded ones.
        mapper.setAnnotationIntrospector(
                AnnotationIntrospector.pair(
                        new EnumCodeIntrospector(),
                        mapper.getSerializationConfig().getAnnotationIntrospector()));
        mapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        // A JSON integer must never bind an enum by its ordinal: the ordinal is not part of the
        // wire contract
        // (WEB-CORE-JSON-21), coded or not.
        mapper.configure(DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS, true);
        // Scalars are read strictly (WEB-CORE-JSON-1): a number only from a JSON number, a string
        // only from a
        // JSON string, a boolean only from true/false. The per-type coercion configuration fails
        // every
        // cross-kind input shape for each logical type (string or empty string for a number or
        // boolean,
        // number or boolean for a string, fraction for an integer); an empty string is a shape of
        // its own,
        // which Jackson would otherwise read as null or 0/false. A char is configured by its class:
        // it has no
        // logical type of its own that separates it from a string. Every refusal is a
        // MismatchedInputException, hence a KekropJsonParseException.
        mapper.coercionConfigFor(LogicalType.Integer)
                .setCoercion(CoercionInputShape.String, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.EmptyString, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Float, CoercionAction.Fail);
        mapper.coercionConfigFor(LogicalType.Float)
                .setCoercion(CoercionInputShape.String, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.EmptyString, CoercionAction.Fail);
        mapper.coercionConfigFor(LogicalType.Boolean)
                .setCoercion(CoercionInputShape.String, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.EmptyString, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Float, CoercionAction.Fail);
        for (Class<?> charType : List.of(Character.class, char.class)) {
            mapper.coercionConfigFor(charType)
                    .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.EmptyString, CoercionAction.Fail);
        }
        mapper.coercionConfigFor(LogicalType.Textual)
                .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail);
        // Jackson reads an empty or blank string of these three as null, which would hand a route a
        // null for a required member (WEB-CORE-JSON-26).
        for (Class<?> valueType : List.of(UUID.class, Currency.class, Date.class)) {
            mapper.coercionConfigFor(valueType)
                    .setCoercion(CoercionInputShape.EmptyString, CoercionAction.Fail);
        }
        mapper.configure(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS, false);
        mapper.setSerializationInclusion(JsonInclude.Include.NON_NULL);
        return mapper;
    }

    /**
     * Serializes {@code value} to a JSON string.
     *
     * @param value the value to serialize, never {@code null}
     * @return the JSON representation, never {@code null}
     * @throws KekropJsonWriteException if {@code value} cannot be serialized to JSON, or is a
     *                                  {@link org.kekrop.web.Variant @Variant} record that declares a member
     *                                  named like its union's discriminator ({@code WEB-CORE-JSON-17})
     * @throws NullPointerException if {@code value} is {@code null}
     */
    public static @NotNull String writeValueAsString(@NotNull Object value) {
        Objects.requireNonNull(value, "value");
        try {
            return MAPPER.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new KekropJsonWriteException(value.getClass(), e);
        }
    }

    /**
     * Serializes {@code value} to JSON, as UTF-8 bytes (RFC 8259 mandates UTF-8 as JSON's own
     * transport encoding, so there is no charset to choose) — the shape an HTTP response body actually
     * needs, without an intermediate {@link String} and a second, redundant encode step.
     *
     * @param value the value to serialize, never {@code null}
     * @return the JSON representation, UTF-8 encoded, never {@code null}
     * @throws KekropJsonWriteException if {@code value} cannot be serialized to JSON, or is a
     *                                  {@link org.kekrop.web.Variant @Variant} record that declares a member
     *                                  named like its union's discriminator ({@code WEB-CORE-JSON-17})
     * @throws NullPointerException if {@code value} is {@code null}
     */
    public static byte @NotNull [] writeValueAsBytes(@NotNull Object value) {
        Objects.requireNonNull(value, "value");
        try {
            return MAPPER.writeValueAsBytes(value);
        } catch (JsonProcessingException e) {
            throw new KekropJsonWriteException(value.getClass(), e);
        }
    }

    /**
     * Deserializes a JSON string as {@code type}.
     *
     * @param <T>  the target type
     * @param json the JSON text, never {@code null}
     * @param type the target type, never {@code null}; a {@link org.kekrop.web.Variants @Variants} interface
     *             is bound by its discriminator
     * @return the deserialized value, never {@code null}
     * @throws KekropJsonParseException if {@code json} is malformed, does not match {@code type}, is
     *                                   the JSON literal {@code null}, or holds a union whose discriminator
     *                                   is missing, not a string or unknown ({@code WEB-CORE-JSON-16})
     * @throws NullPointerException if {@code json} or {@code type} is {@code null}
     */
    public static <T> @NotNull T readValue(@NotNull String json, @NotNull Class<T> type) {
        Objects.requireNonNull(json, "json");
        Objects.requireNonNull(type, "type");
        try {
            return requireNonNullResult(MAPPER.readValue(json, type), type);
        } catch (JsonProcessingException e) {
            throw parseFailure(type, e);
        }
    }

    /**
     * Deserializes JSON bytes (UTF-8, per RFC 8259) as {@code type} — the shape an HTTP request body
     * actually arrives in, without a caller-chosen decode step first.
     *
     * @param <T>  the target type
     * @param json the JSON bytes, never {@code null}
     * @param type the target type, never {@code null}; a {@link org.kekrop.web.Variants @Variants} interface
     *             is bound by its discriminator
     * @return the deserialized value, never {@code null}
     * @throws KekropJsonParseException if {@code json} is malformed, does not match {@code type}, is
     *                                   the JSON literal {@code null}, or holds a union whose discriminator
     *                                   is missing, not a string or unknown ({@code WEB-CORE-JSON-16})
     * @throws NullPointerException if {@code json} or {@code type} is {@code null}
     */
    public static <T> @NotNull T readValue(byte @NotNull [] json, @NotNull Class<T> type) {
        Objects.requireNonNull(json, "json");
        Objects.requireNonNull(type, "type");
        try {
            return requireNonNullResult(MAPPER.readValue(json, type), type);
        } catch (JsonProcessingException e) {
            throw parseFailure(type, e);
        } catch (IOException e) {
            // ObjectMapper#readValue(byte[], Class) is declared to throw the broader IOException
            // (the
            // same signature family as its InputStream overload), but never actually crosses a real
            // I/O
            // boundary reading from an in-memory array - every real failure is a
            // JsonProcessingException.
            // Wrapped defensively rather than silently widening this method's own
            // checked-exception-free
            // contract.
            throw parseFailure(type, e);
        }
    }

    /**
     * Deserializes JSON bytes (UTF-8, per RFC 8259) as the type a canonical type string names, keeping every
     * type argument (for example {@code java.util.List<com.acme.Item>}), so a generic body binds with its
     * typed elements ({@code WEB-CORE-JSON-18}). The {@link Class} overload cannot do this: a class literal
     * erases the arguments, and the elements would bind as maps. Everything else is as in
     * {@link #readValue(byte[], Class)}: the same mapper, so enum codes, {@code @Variants} unions and the
     * {@code Instant}/{@code LocalDate} forms apply to the elements too.
     *
     * <p><b>Trust boundary:</b> {@code canonicalType} is a build-time constant written by the code generator,
     * never request data ({@code WEB-CORE-JSON-20}); resolving it loads a class by name, so it must never be
     * derived from a request.
     *
     * <p><b>Unchecked result:</b> {@code T} is inferred by the caller and is not checked against the string,
     * so a mismatch surfaces as a {@link ClassCastException} at the caller, not here. Generated code, the only
     * intended caller, casts to the declared type it rendered the string from.
     *
     * @param <T>           the target type, as the caller expects it; not verified against {@code canonicalType}
     * @param json          the JSON bytes, never {@code null}
     * @param canonicalType the canonical type string, never {@code null}
     * @return the deserialized value, never {@code null}
     * @throws IllegalArgumentException if {@code canonicalType} is malformed or names a type that cannot be
     *                                  resolved, a defect of the caller rather than of the body; the message
     *                                  names the string ({@code WEB-CORE-JSON-19})
     * @throws KekropJsonParseException if {@code json} is malformed, does not match the type, a union
     *                                  discriminator is refused, or the body is the JSON literal {@code null};
     *                                  its {@link KekropJsonParseException#targetType() targetType()} is the
     *                                  raw class of the resolved type, or the union for a refused
     *                                  discriminator
     * @throws NullPointerException     if {@code json} or {@code canonicalType} is {@code null}
     */
    public static <T> @NotNull T readValue(byte @NotNull [] json, @NotNull String canonicalType) {
        Objects.requireNonNull(json, "json");
        Objects.requireNonNull(canonicalType, "canonicalType");
        JavaType type;
        try {
            type = MAPPER.getTypeFactory().constructFromCanonical(canonicalType);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(
                    "Not a resolvable canonical type: '" + canonicalType + "'.", e);
        }
        Class<?> target = type.getRawClass();
        try {
            T value = MAPPER.readValue(json, type);
            if (value == null) {
                throw new KekropJsonParseException(
                        target, "the request body was the JSON literal 'null'.");
            }
            return value;
        } catch (JsonProcessingException e) {
            throw parseFailure(target, e);
        } catch (IOException e) {
            // Same defensive wrap as the Class overload: an in-memory array never crosses a real
            // I/O boundary.
            throw parseFailure(target, e);
        }
    }

    // A union refusal keeps its typed discriminator and tags however deep in the body it happened;
    // every other
    // Jackson failure is the generic parse failure of the target type.
    private static @NotNull KekropJsonParseException parseFailure(
            @NotNull Class<?> type, @NotNull Throwable failure) {
        for (Throwable t = failure; t != null; t = t.getCause()) {
            if (t instanceof VariantsModule.UnionRefusal refusal) {
                return refusal.refusal();
            }
        }
        return new KekropJsonParseException(type, failure);
    }

    private static <T> @NotNull T requireNonNullResult(T value, @NotNull Class<T> type) {
        if (value == null) {
            throw new KekropJsonParseException(
                    type, "the request body was the JSON literal 'null'.");
        }
        return value;
    }

    /**
     * Returns the current token's text, or reports a non-string token through the context. Without this
     * check an object/array token (notably as the whole body) yields a {@code null} text and the
     * {@code parse} call throws a bare {@link NullPointerException} instead of a deserialization
     * failure ({@code WEB-CORE-JSON-2}).
     *
     * @throws com.fasterxml.jackson.databind.exc.MismatchedInputException if the current token is not a
     *                                                                     JSON string
     */
    private static @NotNull String requireStringToken(
            @NotNull JsonParser p, @NotNull DeserializationContext ctxt, @NotNull Class<?> target)
            throws IOException {
        if (p.currentToken() != JsonToken.VALUE_STRING) {
            // handleUnexpectedToken throws a MismatchedInputException unless a problem handler
            // recovers;
            // none is registered, so a non-throwing return is a contract violation.
            ctxt.handleUnexpectedToken(target, p);
            throw new IllegalStateException(
                    "handleUnexpectedToken returned for " + target.getName());
        }
        return p.getText();
    }

    /**
     * Closes the one gap the coercion configuration cannot: Jackson's own {@code byte} reading accepts
     * 128..255 (an unsigned byte) and no coercion setting limits a range. Wraps the standard deserializer, so
     * null handling and everything else stay Jackson's.
     */
    private static final class StrictByteModifier extends BeanDeserializerModifier {

        @Serial private static final long serialVersionUID = 1L;

        @Override
        public JsonDeserializer<?> modifyDeserializer(
                DeserializationConfig config,
                BeanDescription beanDesc,
                JsonDeserializer<?> deserializer) {
            Class<?> raw = beanDesc.getBeanClass();
            if (raw == byte.class || raw == Byte.class) {
                return new StrictByteDeserializer(deserializer);
            }
            return deserializer;
        }
    }

    /**
     * Refuses an integer JSON number outside {@code -128..127} before the wrapped deserializer reads it; every
     * other token goes to the delegate unchanged, so a non-number is refused by the coercion configuration, not
     * here. The refusal is an {@link InvalidFormatException}, hence a {@link KekropJsonParseException}.
     */
    private static final class StrictByteDeserializer extends DelegatingDeserializer {

        @Serial private static final long serialVersionUID = 1L;

        StrictByteDeserializer(@NotNull JsonDeserializer<?> delegate) {
            super(delegate);
        }

        @Override
        protected JsonDeserializer<?> newDelegatingInstance(JsonDeserializer<?> newDelegatee) {
            return new StrictByteDeserializer(newDelegatee);
        }

        @Override
        public Object deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
            if (p.currentToken() == JsonToken.VALUE_NUMBER_INT) {
                int value = p.getIntValue();
                if (value < Byte.MIN_VALUE || value > Byte.MAX_VALUE) {
                    throw InvalidFormatException.from(
                            p,
                            "the number "
                                    + value
                                    + " is outside the byte range "
                                    + Byte.MIN_VALUE
                                    + ".."
                                    + Byte.MAX_VALUE
                                    + ".",
                            value,
                            Byte.class);
                }
            }
            return super.deserialize(p, ctxt);
        }
    }

    /**
     * Gives every enum constant carrying {@link Code} that code as its JSON name, and rejects an enum whose
     * resulting names are blank or not distinct (an enum the build never checked).
     *
     * <p>Why an introspector and not a custom (de)serializer: Jackson derives the name table of an enum
     * once and reuses it for values, map keys and lists alike, so this one hook covers every place an enum
     * travels. Why {@link IllegalStateException}: a broken enum is a server-side defect (WEB-CORE-JSON-13),
     * and Jackson wraps only an {@link IllegalArgumentException} raised while it builds a (de)serializer
     * into a {@code JsonMappingException}, which {@link KekropJson} would then report as a request or write
     * failure; this type reaches the caller unwrapped.
     */
    private static final class EnumCodeIntrospector extends NopAnnotationIntrospector {
        @Serial private static final long serialVersionUID = 1L;

        /**
         * Returns the JSON name of each constant of the enum: its code, or the name Jackson already
         * derived for a constant without one.
         *
         * @param config         Jackson's configuration, never {@code null}
         * @param annotatedClass the enum being introspected, never {@code null}
         * @param enumValues     the constants in declaration order, never {@code null}
         * @param names          the names Jackson derived, parallel to {@code enumValues}, never
         *                       {@code null}; an entry may be {@code null}
         * @return {@code names} itself when no constant carries a code (an enum without codes is left
         *         untouched), otherwise a new array of the same length with no entry blank or repeated
         * @throws IllegalStateException if a resulting name is blank, if two constants end up with one name,
         *                               or if a constant has no public field of its name
         */
        @Override
        public String @NotNull [] findEnumValues(
                @NotNull MapperConfig<?> config,
                @NotNull AnnotatedClass annotatedClass,
                Enum<?> @NotNull [] enumValues,
                String @NotNull [] names) {
            Class<?> enumType = annotatedClass.getRawType();
            boolean anyCode = false;
            String[] result = names.clone();
            for (int i = 0; i < enumValues.length; i++) {
                Code code = codeOf(enumType, enumValues[i]);
                if (code != null) {
                    anyCode = true;
                    result[i] = code.value();
                }
            }
            if (!anyCode) {
                return names;
            }
            Map<String, String> seen = new HashMap<>();
            for (int i = 0; i < enumValues.length; i++) {
                String constant = enumValues[i].name();
                String code = result[i] != null ? result[i] : constant;
                result[i] = code;
                if (code == null || code.isBlank()) {
                    throw new IllegalStateException(
                            "Enum "
                                    + enumType.getName()
                                    + ": constant "
                                    + constant
                                    + " has a blank code '"
                                    + code
                                    + "'; a code must not be blank (WEB-CORE-JSON-13).");
                }
                String first = seen.putIfAbsent(code, constant);
                if (first != null) {
                    throw new IllegalStateException(
                            "Enum "
                                    + enumType.getName()
                                    + ": constants "
                                    + first
                                    + " and "
                                    + constant
                                    + " share the code '"
                                    + code
                                    + "'; codes must be distinct (WEB-CORE-JSON-13).");
                }
            }
            return result;
        }

        // The annotation is read from the constant's public field: an enum constant is always a
        // public
        // static field, so a missing one means the class is not the enum it claims to be.
        private static @Nullable Code codeOf(
                @NotNull Class<?> enumType, @NotNull Enum<?> constant) {
            try {
                Field field = enumType.getField(constant.name());
                return field.getAnnotation(Code.class);
            } catch (NoSuchFieldException e) {
                throw new IllegalStateException(
                        "Enum "
                                + enumType.getName()
                                + " has no field for constant "
                                + constant.name()
                                + ".",
                        e);
            }
        }
    }

    private static final class InstantSerializer extends JsonSerializer<Instant> {
        @Override
        public void serialize(Instant value, JsonGenerator gen, SerializerProvider serializers)
                throws IOException {
            gen.writeString(value.toString());
        }
    }

    private static final class InstantDeserializer extends StdDeserializer<Instant> {
        @Serial private static final long serialVersionUID = 1L;

        private InstantDeserializer() {
            super(Instant.class);
        }

        @Override
        public Instant deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
            String text = requireStringToken(p, ctxt, Instant.class);
            try {
                return Instant.parse(text);
            } catch (DateTimeParseException e) {
                throw InvalidFormatException.from(
                        p, "Not a valid ISO-8601 Instant: '" + text + "'.", text, Instant.class);
            }
        }
    }

    private static final class ParameterSourceSerializer extends JsonSerializer<ParameterSource> {
        @Override
        public void serialize(
                ParameterSource value, JsonGenerator gen, SerializerProvider serializers)
                throws IOException {
            gen.writeString(value.wireName());
        }
    }

    private static final class ParameterSourceDeserializer
            extends StdDeserializer<ParameterSource> {
        @Serial private static final long serialVersionUID = 1L;

        private ParameterSourceDeserializer() {
            super(ParameterSource.class);
        }

        @Override
        public ParameterSource deserialize(JsonParser p, DeserializationContext ctxt)
                throws IOException {
            String text = p.getValueAsString();
            ParameterSource source = text == null ? null : ParameterSource.fromWireName(text);
            if (source == null) {
                throw InvalidFormatException.from(
                        p,
                        "Not a valid parameter source: '" + text + "'.",
                        text,
                        ParameterSource.class);
            }
            return source;
        }
    }

    private static final class LocalDateSerializer extends JsonSerializer<LocalDate> {
        @Override
        public void serialize(LocalDate value, JsonGenerator gen, SerializerProvider serializers)
                throws IOException {
            gen.writeString(value.toString());
        }
    }

    private static final class LocalDateDeserializer extends StdDeserializer<LocalDate> {
        @Serial private static final long serialVersionUID = 1L;

        private LocalDateDeserializer() {
            super(LocalDate.class);
        }

        @Override
        public LocalDate deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
            String text = requireStringToken(p, ctxt, LocalDate.class);
            try {
                return LocalDate.parse(text);
            } catch (DateTimeParseException e) {
                throw InvalidFormatException.from(
                        p,
                        "Not a valid ISO-8601 LocalDate: '" + text + "'.",
                        text,
                        LocalDate.class);
            }
        }
    }
}
