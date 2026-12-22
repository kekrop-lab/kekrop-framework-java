package org.kekrop.database;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

// Pins DATABASE-EXCEPTION-5.
/**
 * Bucket-A contract oracle for {@link KekropRowNotFoundException}: it extends {@link
 * KekropDatabaseException} (so it is unchecked transitively via {@link RuntimeException}), exposes
 * the entity class and id as typed accessors (not only inside the message text), and states its
 * message in the consumer's terms. Mirrors {@link KekropOptimisticLockExceptionContractTest}
 * shape-for-shape, per the design record naming it as this type's precedent.
 */
@DisplayName("KekropRowNotFoundException contract")
class KekropRowNotFoundExceptionContractTest {

    private static final class Probe {}

    @Test
    @DisplayName("extends KekropDatabaseException directly")
    void extendsKekropDatabaseExceptionDirectly() {
        assertThat(KekropRowNotFoundException.class.getSuperclass())
                .isEqualTo(KekropDatabaseException.class);
    }

    @Test
    @DisplayName("is unchecked (a RuntimeException) via its KekropDatabaseException parent")
    // Statically "always true" IS the point of this probe: it proves the runtime-checkable
    // uncheckedness contract end-to-end, not merely by class-hierarchy inspection.
    @SuppressWarnings("ConstantValue")
    void isUnchecked() {
        assertThat(RuntimeException.class.isAssignableFrom(KekropRowNotFoundException.class))
                .isTrue();
    }

    @Test
    @DisplayName("declares exactly two public constructors")
    void declaresExactlyTwoConstructors() {
        Constructor<?>[] constructors = KekropRowNotFoundException.class.getDeclaredConstructors();

        assertThat(constructors).hasSize(2);
        assertThat(constructors)
                .allSatisfy(constructor ->
                        assertThat(Modifier.isPublic(constructor.getModifiers())).isTrue());
    }

    @Test
    @DisplayName(
            "(Class, Long) constructor exposes both via typed accessors and leaves the cause null")
    void classIdConstructorSetsTypedAccessorsOnly() {
        KekropRowNotFoundException exception = new KekropRowNotFoundException(Probe.class, 42L);

        assertThat(exception.entityClass()).isEqualTo(Probe.class);
        assertThat(exception.id()).isEqualTo(42L);
        assertThat(exception.getCause()).isNull();
    }

    @Test
    @DisplayName("(Class, Long, Throwable) constructor sets the typed accessors and the cause")
    void classIdThrowableConstructorSetsAccessorsAndCause() {
        IllegalStateException cause = new IllegalStateException("root cause");

        KekropRowNotFoundException exception =
                new KekropRowNotFoundException(Probe.class, 42L, cause);

        assertThat(exception.entityClass()).isEqualTo(Probe.class);
        assertThat(exception.id()).isEqualTo(42L);
        assertThat(exception.getCause()).isSameAs(cause);
    }

    @Test
    @DisplayName("message names the entity class and id in the consumer's terms, not SQL terms")
    void messageIsInConsumerTerms() {
        KekropRowNotFoundException exception = new KekropRowNotFoundException(Probe.class, 42L);

        assertThat(exception.getMessage())
                .contains(Probe.class.getName())
                .contains("42")
                .doesNotContainIgnoringCase("sql")
                .doesNotContainIgnoringCase("select")
                .doesNotContainIgnoringCase("delete")
                .doesNotContainIgnoringCase("update");
    }

    @Test
    @DisplayName("both constructors reject a null entity class or id")
    // A fail-fast null guard cannot be exercised without passing null to the parameter its own
    // @NotNull annotation forbids, and this contract test constructs the exception to inspect the
    // thrown NPE rather than to throw the exception itself — both inspections correctly describe
    // what this test deliberately does.
    @SuppressWarnings({"DataFlowIssue", "ThrowableNotThrown"})
    void constructorsRejectNullArguments() {
        assertThat(catchNpe(() -> new KekropRowNotFoundException(null, 42L))).isNotNull();
        assertThat(catchNpe(() -> new KekropRowNotFoundException(Probe.class, null))).isNotNull();
        assertThat(catchNpe(() -> new KekropRowNotFoundException(null, 42L, null))).isNotNull();
        assertThat(catchNpe(() -> new KekropRowNotFoundException(Probe.class, null, null)))
                .isNotNull();
    }

    private static NullPointerException catchNpe(Runnable action) {
        try {
            action.run();
            return null;
        } catch (NullPointerException e) {
            return e;
        }
    }

    @Test
    @DisplayName("declares two private final fields backing the typed accessors")
    void declaresTwoPrivateFinalFields() throws ReflectiveOperationException {
        Field entityClassField = KekropRowNotFoundException.class.getDeclaredField("entityClass");
        Field idField = KekropRowNotFoundException.class.getDeclaredField("id");

        assertThat(entityClassField.getType()).isEqualTo(Class.class);
        assertThat(idField.getType()).isEqualTo(Long.class);
        assertThat(entityClassField.getModifiers())
                .satisfies(modifiers -> {
                    assertThat(Modifier.isPrivate(modifiers)).isTrue();
                    assertThat(Modifier.isFinal(modifiers)).isTrue();
                });
        assertThat(idField.getModifiers())
                .satisfies(modifiers -> {
                    assertThat(Modifier.isPrivate(modifiers)).isTrue();
                    assertThat(Modifier.isFinal(modifiers)).isTrue();
                });
    }

    @Test
    @DisplayName("pins the serialVersionUID to the recorded literal 1L")
    void serialVersionUidIsPinnedToOne() throws ReflectiveOperationException {
        Field serialVersionUid =
                KekropRowNotFoundException.class.getDeclaredField("serialVersionUID");
        serialVersionUid.setAccessible(true);

        assertThat(serialVersionUid.getLong(null)).isEqualTo(1L);
    }

    @Test
    @DisplayName(
            "survives a real Java-serialization round trip, preserving the entity class, id and cause")
    void survivesASerializationRoundTrip() throws IOException, ClassNotFoundException {
        IllegalStateException cause = new IllegalStateException("root cause");
        KekropRowNotFoundException original =
                new KekropRowNotFoundException(Probe.class, 42L, cause);

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(original);
        }
        KekropRowNotFoundException roundTripped;
        try (ObjectInputStream in =
                new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            roundTripped = (KekropRowNotFoundException) in.readObject();
        }

        assertThat(roundTripped.entityClass()).isEqualTo(Probe.class);
        assertThat(roundTripped.id()).isEqualTo(42L);
        assertThat(roundTripped.getCause()).isInstanceOf(IllegalStateException.class);
        assertThat(roundTripped.getCause().getMessage()).isEqualTo("root cause");
        assertThat(roundTripped).isInstanceOf(KekropDatabaseException.class);
    }
}
