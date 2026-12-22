package org.kekrop.web.core.json;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.Version;
import com.fasterxml.jackson.databind.BeanDescription;
import com.fasterxml.jackson.databind.DeserializationConfig;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.Module;
import com.fasterxml.jackson.databind.SerializationConfig;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.deser.Deserializers;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.fasterxml.jackson.databind.ser.Serializers;
import java.io.IOException;
import java.io.Serial;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.web.PatchField;

/**
 * Teaches the one shared mapper the tri-state {@link PatchField} ({@code WEB-CORE-JSON-23} to
 * {@code WEB-CORE-JSON-25}).
 *
 * <p>Reading: an omitted record component is {@link PatchField#absent()} (Jackson asks the deserializer for its
 * absent value when a creator property is missing), a JSON {@code null} is {@link PatchField#cleared()}, and any
 * other token is read as the type argument {@code T} would be, with its full generic type, and wrapped by
 * {@link PatchField#of(Object)}. A plain-class field is never defaulted: Jackson asks for an absent value of
 * creator properties only, so an unset field stays {@code null}.
 *
 * <p>Writing: refused with a {@link KekropJsonWriteException} naming the type; a silent shape is worse than a
 * clear failure. Stateless and thread-safe.
 */
final class PatchFieldModule extends Module {

    @Override
    public @NotNull String getModuleName() {
        return "KekropWebCorePatchField";
    }

    @Override
    public @NotNull Version version() {
        return Version.unknownVersion();
    }

    @Override
    public void setupModule(@NotNull SetupContext context) {
        context.addDeserializers(new PatchFieldDeserializers());
        context.addSerializers(new PatchFieldSerializers());
    }

    private static final class PatchFieldDeserializers extends Deserializers.Base {
        @Override
        public @Nullable JsonDeserializer<?> findBeanDeserializer(
                @NotNull JavaType type,
                @NotNull DeserializationConfig config,
                @NotNull BeanDescription beanDesc) {
            if (type.getRawClass() != PatchField.class) {
                return null;
            }
            // A raw PatchField has no type argument; it is then read as Object, like any raw
            // container.
            return new PatchFieldDeserializer(type, type.containedTypeOrUnknown(0));
        }
    }

    private static final class PatchFieldDeserializer extends StdDeserializer<PatchField<?>> {
        @Serial private static final long serialVersionUID = 1L;

        private final @NotNull JavaType valueType;

        private PatchFieldDeserializer(@NotNull JavaType type, @NotNull JavaType valueType) {
            super(type);
            this.valueType = valueType;
        }

        /**
         * Reads the current token as the type argument and wraps it in {@link PatchField#of(Object)}.
         *
         * @throws IOException if the token does not bind to the type argument; the failure is Jackson's own and
         *                     reaches the caller as a {@link KekropJsonParseException}, never as a cleared field
         */
        @Override
        public PatchField<?> deserialize(JsonParser p, DeserializationContext ctxt)
                throws IOException {
            // Never reached for a JSON null (getNullValue answers it), so the value is always a
            // real token.
            Object value = ctxt.readValue(p, valueType);
            return value == null ? PatchField.cleared() : PatchField.of(value);
        }

        @Override
        public PatchField<?> getNullValue(DeserializationContext ctxt) {
            return PatchField.cleared();
        }

        @Override
        public Object getAbsentValue(DeserializationContext ctxt) {
            // Jackson's default would reuse the null value, which would make an omitted member
            // "cleared".
            return PatchField.absent();
        }
    }

    private static final class PatchFieldSerializers extends Serializers.Base {
        @Override
        public @Nullable JsonSerializer<?> findSerializer(
                @NotNull SerializationConfig config,
                @NotNull JavaType type,
                @NotNull BeanDescription beanDesc) {
            return type.getRawClass() == PatchField.class ? new RefusingSerializer() : null;
        }
    }

    private static final class RefusingSerializer extends JsonSerializer<Object> {
        @Override
        public void serialize(Object value, JsonGenerator gen, SerializerProvider serializers) {
            throw new KekropJsonWriteException(
                    PatchField.class,
                    "a PatchField is a request-body type and is never "
                            + "written as JSON (WEB-CORE-JSON-25).");
        }
    }
}
