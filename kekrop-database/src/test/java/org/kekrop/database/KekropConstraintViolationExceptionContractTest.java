package org.kekrop.database;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

// Pins DATABASE-EXCEPTION-3.
/**
 * Bucket-A contract oracle for {@link KekropConstraintViolationException}, pinning the
 * contract: it extends {@link KekropDatabaseException} (so it is unchecked
 * transitively via {@link RuntimeException}), and it carries exactly the pinned {@code (String)} /
 * {@code (String, Throwable)} constructor pair.
 */
@DisplayName("KekropConstraintViolationException contract")
class KekropConstraintViolationExceptionContractTest {

    @Test
    @DisplayName("extends KekropDatabaseException directly")
    void extendsKekropDatabaseExceptionDirectly() {
        assertThat(KekropConstraintViolationException.class.getSuperclass())
                .isEqualTo(KekropDatabaseException.class);
    }

    @Test
    @DisplayName("is unchecked (a RuntimeException) via its KekropDatabaseException parent")
    // Statically "always true" IS the point of this probe: it proves the runtime-checkable
    // uncheckedness contract end-to-end, not merely by class-hierarchy inspection.
    @SuppressWarnings("ConstantValue")
    void isUnchecked() {
        assertThat(
                        RuntimeException.class.isAssignableFrom(
                                KekropConstraintViolationException.class))
                .isTrue();
    }

    @Test
    @DisplayName("declares exactly two public constructors")
    void declaresExactlyTwoConstructors() {
        assertThat(KekropConstraintViolationException.class.getDeclaredConstructors()).hasSize(2);
    }

    @Test
    @DisplayName("(String) constructor sets the message and leaves the cause null")
    void stringConstructorSetsMessageOnly() throws ReflectiveOperationException {
        Constructor<KekropConstraintViolationException> ctor =
                KekropConstraintViolationException.class.getDeclaredConstructor(String.class);

        KekropConstraintViolationException exception = ctor.newInstance("null in notNull column");

        assertThat(exception.getMessage()).isEqualTo("null in notNull column");
        assertThat(exception.getCause()).isNull();
    }

    @Test
    @DisplayName("(String, Throwable) constructor sets both message and cause")
    void stringThrowableConstructorSetsMessageAndCause() throws ReflectiveOperationException {
        Constructor<KekropConstraintViolationException> ctor =
                KekropConstraintViolationException.class.getDeclaredConstructor(
                        String.class, Throwable.class);
        IllegalStateException cause = new IllegalStateException("root cause");

        KekropConstraintViolationException exception =
                ctor.newInstance("null in notNull column", cause);

        assertThat(exception.getMessage()).isEqualTo("null in notNull column");
        assertThat(exception.getCause()).isSameAs(cause);
    }

    @Test
    @DisplayName("pins the serialVersionUID to the recorded literal 1L")
    void serialVersionUidIsPinnedToOne() throws ReflectiveOperationException {
        Field serialVersionUid =
                KekropConstraintViolationException.class.getDeclaredField("serialVersionUID");
        serialVersionUid.setAccessible(true);

        assertThat(serialVersionUid.getLong(null)).isEqualTo(1L);
    }

    @Test
    @DisplayName("survives a real Java-serialization round trip, preserving message and cause")
    void survivesASerializationRoundTrip() throws IOException, ClassNotFoundException {
        IllegalStateException cause = new IllegalStateException("root cause");
        KekropConstraintViolationException original =
                new KekropConstraintViolationException("null in notNull column", cause);

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(original);
        }
        KekropConstraintViolationException roundTripped;
        try (ObjectInputStream in =
                new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            roundTripped = (KekropConstraintViolationException) in.readObject();
        }

        assertThat(roundTripped.getMessage()).isEqualTo("null in notNull column");
        assertThat(roundTripped.getCause()).isInstanceOf(IllegalStateException.class);
        assertThat(roundTripped.getCause().getMessage()).isEqualTo("root cause");
        assertThat(roundTripped).isInstanceOf(KekropDatabaseException.class);
    }
}
