package org.kekrop.web.core.json;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.Version;
import com.fasterxml.jackson.databind.BeanDescription;
import com.fasterxml.jackson.databind.DeserializationConfig;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.Module;
import com.fasterxml.jackson.databind.PropertyName;
import com.fasterxml.jackson.databind.SerializationConfig;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.cfg.MapperConfig;
import com.fasterxml.jackson.databind.deser.Deserializers;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.fasterxml.jackson.databind.introspect.AnnotatedClass;
import com.fasterxml.jackson.databind.introspect.AnnotatedMember;
import com.fasterxml.jackson.databind.introspect.BeanPropertyDefinition;
import com.fasterxml.jackson.databind.introspect.VirtualAnnotatedMember;
import com.fasterxml.jackson.databind.ser.BeanPropertyWriter;
import com.fasterxml.jackson.databind.ser.BeanSerializerModifier;
import com.fasterxml.jackson.databind.ser.VirtualBeanPropertyWriter;
import com.fasterxml.jackson.databind.util.Annotations;
import com.fasterxml.jackson.databind.util.SimpleBeanPropertyDefinition;
import com.fasterxml.jackson.databind.util.TokenBuffer;
import java.io.IOException;
import java.io.Serial;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.web.Variant;
import org.kekrop.web.Variants;

/**
 * Teaches the one shared mapper to bind a {@link Variants} union by its discriminator property
 * ({@code WEB-CORE-JSON-14} to {@code WEB-CORE-JSON-17}) — and deliberately NOT through Jackson's
 * polymorphic default typing, which stays off ({@code WEB-CORE-JSON-10}).
 *
 * <p>Reading: a deserializer registered for each {@link Variants} interface reads the object, takes the
 * discriminator wherever it stands and binds the object to the record whose {@link Variant} tag equals it.
 * The candidates are exactly the interface's {@link Class#getPermittedSubclasses() permitted subclasses}
 * carrying {@link Variant}; a payload string is only ever compared with those tags, never used to look a
 * class up. Writing: every permitted {@link Variant} record gets the discriminator as its first property,
 * whatever type it is declared as.
 *
 * <p>Failures follow who is at fault. A payload whose discriminator is missing, not a string or unknown is
 * the request's fault and surfaces as a {@link KekropJsonParseException} (through {@link UnionRefusal}).
 * A union the application build would have refused (an interface that is not sealed, a tag shared by two
 * variants, a record permitted by two unions) is a server-side defect and fails with an
 * {@link IllegalStateException} that Jackson does not wrap; a variant record with a member named like the
 * discriminator fails the write with a {@link KekropJsonWriteException}.
 *
 * <p>Stateless and thread-safe; registered once on the shared mapper of {@link KekropJson}.
 */
final class VariantsModule extends Module {

    @Override
    public @NotNull String getModuleName() {
        return "KekropWebCoreVariants";
    }

    @Override
    public @NotNull Version version() {
        return Version.unknownVersion();
    }

    @Override
    public void setupModule(@NotNull SetupContext context) {
        context.addDeserializers(new UnionDeserializers());
        context.addBeanSerializerModifier(new TagFirstModifier());
    }

    /**
     * The tags of a union's permitted variants in permits order, each mapped to its record.
     *
     * @throws IllegalStateException if the union is not sealed, or two permitted subtypes share a tag
     */
    private static @NotNull LinkedHashMap<String, Class<?>> variantsOf(@NotNull Class<?> union) {
        Class<?>[] permitted = union.getPermittedSubclasses();
        if (permitted == null) {
            throw new IllegalStateException(
                    "@Variants interface "
                            + union.getName()
                            + " is not sealed; a union is the closed set of its permitted records (WEB-CORE-JSON-14).");
        }
        LinkedHashMap<String, Class<?>> variants = new LinkedHashMap<>();
        for (Class<?> subtype : permitted) {
            Variant variant = subtype.getAnnotation(Variant.class);
            // A permitted subtype without @Variant has no tag, so it can never be selected
            // (WEB-CORE-JSON-14).
            if (variant == null) {
                continue;
            }
            Class<?> clash = variants.putIfAbsent(variant.value(), subtype);
            if (clash != null) {
                throw new IllegalStateException(
                        "@Variants interface "
                                + union.getName()
                                + ": "
                                + clash.getName()
                                + " and "
                                + subtype.getName()
                                + " share the tag '"
                                + variant.value()
                                + "'; tags must be distinct (WEB-CORE-JSON-14).");
            }
        }
        return variants;
    }

    /**
     * The union a variant record belongs to, or {@code null} when no {@link Variants} interface permits it.
     *
     * @throws IllegalStateException if two unions permit the record, which would make its tag ambiguous
     */
    private static @Nullable Class<?> unionOf(@NotNull Class<?> record) {
        Class<?> found = null;
        for (Class<?> candidate : record.getInterfaces()) {
            if (!candidate.isAnnotationPresent(Variants.class)) {
                continue;
            }
            Class<?>[] permitted = candidate.getPermittedSubclasses();
            if (permitted == null || !List.of(permitted).contains(record)) {
                continue;
            }
            if (found != null) {
                throw new IllegalStateException(
                        "Variant record "
                                + record.getName()
                                + " is permitted by two unions, "
                                + found.getName()
                                + " and "
                                + candidate.getName()
                                + "; its tag would be ambiguous.");
            }
            found = candidate;
        }
        return found;
    }

    private static final class UnionDeserializers extends Deserializers.Base {
        @Override
        public @Nullable JsonDeserializer<?> findBeanDeserializer(
                @NotNull JavaType type,
                @NotNull DeserializationConfig config,
                @NotNull BeanDescription beanDesc) {
            Class<?> raw = type.getRawClass();
            if (!raw.isInterface() || !raw.isAnnotationPresent(Variants.class)) {
                return null;
            }
            return new UnionDeserializer(raw);
        }
    }

    private static final class UnionDeserializer extends StdDeserializer<Object> {
        @Serial private static final long serialVersionUID = 1L;

        private final @NotNull Class<?> union;
        private final @NotNull String discriminator;
        private final @NotNull LinkedHashMap<String, Class<?>> variants;

        private UnionDeserializer(@NotNull Class<?> union) {
            super(union);
            this.union = union;
            this.discriminator = union.getAnnotation(Variants.class).by();
            this.variants = variantsOf(union);
        }

        @Override
        public Object deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
            if (p.currentToken() != JsonToken.START_OBJECT) {
                // A union is always a JSON object; handleUnexpectedToken throws unless a handler
                // recovers,
                // and none is registered.
                ctxt.handleUnexpectedToken(union, p);
                throw new IllegalStateException(
                        "handleUnexpectedToken returned for " + union.getName());
            }
            // The discriminator may stand anywhere in the object, so the object's tokens are
            // buffered before the
            // variant is chosen and the chosen record is bound from those original tokens, exactly
            // as reading
            // through the record type would (a tree would round a BigDecimal through a double).
            try (TokenBuffer buffer = ctxt.bufferForInputBuffering(p)) {
                buffer.copyCurrentStructure(p);
                Class<?> variant = select(p, buffer);
                try (JsonParser replay = buffer.asParserOnFirstToken()) {
                    return ctxt.readValue(replay, variant);
                }
            }
        }

        private @NotNull Class<?> select(@NotNull JsonParser p, @NotNull TokenBuffer buffer)
                throws IOException {
            JsonToken valueToken = null;
            String tag = null;
            try (JsonParser scan = buffer.asParserOnFirstToken()) {
                // Only the object's own top-level members are looked at: a nested object's member
                // of the same
                // name is skipped with its parent.
                while (scan.nextToken() == JsonToken.FIELD_NAME) {
                    String name = scan.currentName();
                    JsonToken token = scan.nextToken();
                    if (name.equals(discriminator)) {
                        valueToken = token;
                        tag = token == JsonToken.VALUE_STRING ? scan.getText() : null;
                        break;
                    }
                    scan.skipChildren();
                }
            }
            if (valueToken == null) {
                throw refusal(p, "The discriminator is missing.");
            }
            if (tag == null) {
                throw refusal(p, "The discriminator is not a JSON string.");
            }
            Class<?> variant = variants.get(tag);
            if (variant == null) {
                throw refusal(p, "The discriminator names no permitted variant.");
            }
            return variant;
        }

        private @NotNull JsonMappingException refusal(
                @NotNull JsonParser p, @NotNull String reason) {
            return new UnionRefusal(
                    p,
                    new KekropJsonParseException(
                            union, discriminator, List.copyOf(variants.keySet()), reason, null));
        }
    }

    /**
     * Carries the typed {@link KekropJsonParseException} through Jackson, which would otherwise wrap a
     * runtime exception thrown while binding a nested member into a plain mapping failure; {@link KekropJson}
     * unwraps it.
     */
    static final class UnionRefusal extends JsonMappingException {
        @Serial private static final long serialVersionUID = 1L;

        private UnionRefusal(@NotNull JsonParser p, @NotNull KekropJsonParseException refusal) {
            super(p, refusal.getMessage(), refusal);
        }

        @NotNull
        KekropJsonParseException refusal() {
            return (KekropJsonParseException) getCause();
        }
    }

    /** Puts the discriminator first among the properties of every variant record of a union. */
    private static final class TagFirstModifier extends BeanSerializerModifier {
        @Serial private static final long serialVersionUID = 1L;

        @Override
        public @NotNull List<BeanPropertyWriter> changeProperties(
                @NotNull SerializationConfig config,
                @NotNull BeanDescription beanDesc,
                @NotNull List<BeanPropertyWriter> beanProperties) {
            Class<?> record = beanDesc.getBeanClass();
            Variant variant = record.getAnnotation(Variant.class);
            Class<?> union = variant == null ? null : unionOf(record);
            if (union == null) {
                return beanProperties;
            }
            String by = union.getAnnotation(Variants.class).by();
            for (BeanPropertyWriter writer : beanProperties) {
                // Writing the key twice would be invalid-by-convention JSON that cannot be read
                // back (the
                // reader never binds the discriminator to a member); a route build refuses this
                // earlier.
                if (writer.getName().equals(by)) {
                    throw new KekropJsonWriteException(
                            record,
                            "the record declares a member named '"
                                    + by
                                    + "', the discriminator property of "
                                    + union.getName()
                                    + "; the key would be written twice (WEB-CORE-JSON-17).");
                }
            }
            JavaType stringType = config.constructType(String.class);
            AnnotatedMember member =
                    new VirtualAnnotatedMember(beanDesc.getClassInfo(), record, by, stringType);
            BeanPropertyDefinition definition =
                    SimpleBeanPropertyDefinition.construct(
                            config, member, PropertyName.construct(by));
            List<BeanPropertyWriter> result = new ArrayList<>(beanProperties.size() + 1);
            result.add(
                    new TagWriter(
                            definition,
                            beanDesc.getClassAnnotations(),
                            stringType,
                            variant.value()));
            result.addAll(beanProperties);
            return result;
        }
    }

    private static final class TagWriter extends VirtualBeanPropertyWriter {
        @Serial private static final long serialVersionUID = 1L;

        private final @NotNull String tag;

        private TagWriter(
                @NotNull BeanPropertyDefinition definition,
                @NotNull Annotations annotations,
                @NotNull JavaType type,
                @NotNull String tag) {
            super(definition, annotations, type);
            this.tag = tag;
        }

        @Override
        protected Object value(Object bean, JsonGenerator gen, SerializerProvider prov) {
            return tag;
        }

        @Override
        public VirtualBeanPropertyWriter withConfig(
                MapperConfig<?> config,
                AnnotatedClass declaringClass,
                BeanPropertyDefinition propDef,
                JavaType type) {
            throw new UnsupportedOperationException(
                    "TagWriter is built directly, never from a @JsonAppend.");
        }
    }
}
