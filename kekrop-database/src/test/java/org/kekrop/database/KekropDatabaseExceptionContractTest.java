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

// Pins DATABASE-EXCEPTION-1.
/**
 * Bucket-A contract oracle for {@link KekropDatabaseException}, pinning the contract:
 * it is unchecked (extends {@link RuntimeException} directly), and it carries exactly the
 * pinned {@code (String)} / {@code (String, Throwable)} constructor pair.
 */
@DisplayName("KekropDatabaseException contract")
class KekropDatabaseExceptionContractTest {

    @Test
    @DisplayName("extends RuntimeException directly (unchecked)")
    void extendsRuntimeExceptionDirectly() {
        assertThat(KekropDatabaseException.class.getSuperclass()).isEqualTo(RuntimeException.class);
    }

    @Test
    @DisplayName("declares exactly two public constructors")
    void declaresExactlyTwoConstructors() {
        assertThat(KekropDatabaseException.class.getDeclaredConstructors()).hasSize(2);
    }

    @Test
    @DisplayName("(String) constructor sets the message and leaves the cause null")
    void stringConstructorSetsMessageOnly() throws ReflectiveOperationException {
        Constructor<KekropDatabaseException> ctor =
                KekropDatabaseException.class.getDeclaredConstructor(String.class);

        KekropDatabaseException exception = ctor.newInstance("boom");

        assertThat(exception.getMessage()).isEqualTo("boom");
        assertThat(exception.getCause()).isNull();
    }

    @Test
    @DisplayName("(String, Throwable) constructor sets both message and cause")
    void stringThrowableConstructorSetsMessageAndCause() throws ReflectiveOperationException {
        Constructor<KekropDatabaseException> ctor =
                KekropDatabaseException.class.getDeclaredConstructor(String.class, Throwable.class);
        IllegalStateException cause = new IllegalStateException("root cause");

        KekropDatabaseException exception = ctor.newInstance("boom", cause);

        assertThat(exception.getMessage()).isEqualTo("boom");
        assertThat(exception.getCause()).isSameAs(cause);
    }

    @Test
    @DisplayName("pins the serialVersionUID to the recorded literal 1L")
    void serialVersionUidIsPinnedToOne() throws ReflectiveOperationException {
        Field serialVersionUid = KekropDatabaseException.class.getDeclaredField("serialVersionUID");
        serialVersionUid.setAccessible(true);

        assertThat(serialVersionUid.getLong(null)).isEqualTo(1L);
    }

    @Test
    @DisplayName("survives a real Java-serialization round trip, preserving message and cause")
    void survivesASerializationRoundTrip() throws IOException, ClassNotFoundException {
        IllegalStateException cause = new IllegalStateException("root cause");
        KekropDatabaseException original = new KekropDatabaseException("boom", cause);

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(original);
        }
        KekropDatabaseException roundTripped;
        try (ObjectInputStream in =
                new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            roundTripped = (KekropDatabaseException) in.readObject();
        }

        assertThat(roundTripped.getMessage()).isEqualTo("boom");
        assertThat(roundTripped.getCause()).isInstanceOf(IllegalStateException.class);
        assertThat(roundTripped.getCause().getMessage()).isEqualTo("root cause");
    }
}
