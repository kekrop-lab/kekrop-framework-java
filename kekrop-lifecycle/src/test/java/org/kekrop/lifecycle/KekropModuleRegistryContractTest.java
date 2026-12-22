package org.kekrop.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Bucket-A contract oracle for {@link KekropModuleRegistry}: the registry is filled once, before the
 * run, and is structurally read-only from a module's own seat.
 */
@DisplayName("KekropModuleRegistry contract")
class KekropModuleRegistryContractTest {

    private interface Marker {}

    private record Settings(String secret) implements Marker {}

    @Test
    @DisplayName("put/get round-trips a type-keyed entry")
    // Pins LIFECYCLE-REGISTRY-2.
    void putGetRoundTrip() {
        Settings settings = new Settings("s3cr3t");

        KekropModuleRegistry registry =
                KekropModuleRegistry.builder().put(Settings.class, settings).build();

        assertThat(registry.get(Settings.class, "test-module")).isSameAs(settings);
    }

    @Test
    @DisplayName("a missing entry fails fast, naming both the type and the asking module")
    // Pins LIFECYCLE-REGISTRY-4.
    void missingEntryIsAddressed() {
        KekropModuleRegistry registry = KekropModuleRegistry.builder().build();

        assertThatThrownBy(() -> registry.get(Settings.class, "auth-module"))
                .isInstanceOf(KekropMissingRegistryEntryException.class)
                .hasMessageContaining("auth-module")
                .hasMessageContaining(Settings.class.getName());
    }

    @Test
    @DisplayName("a second put for the same type overwrites the first")
    // Pins LIFECYCLE-REGISTRY-3.
    void secondPutOverwrites() {
        KekropModuleRegistry registry =
                KekropModuleRegistry.builder()
                        .put(Settings.class, new Settings("first"))
                        .put(Settings.class, new Settings("second"))
                        .build();

        assertThat(registry.get(Settings.class, "test-module").secret()).isEqualTo("second");
    }

    @Test
    @DisplayName(
            "build() snapshots the builder: a later put on the builder never leaks into an already-built registry")
    // Pins LIFECYCLE-REGISTRY-6.
    void buildSnapshotsTheBuilder() {
        KekropModuleRegistry.Builder builder =
                KekropModuleRegistry.builder().put(Settings.class, new Settings("original"));
        KekropModuleRegistry registry = builder.build();

        builder.put(Settings.class, new Settings("mutated-after-build"));

        assertThat(registry.get(Settings.class, "test-module").secret()).isEqualTo("original");
    }

    @Test
    @DisplayName(
            "the built registry declares no write method at all — read-only is structural, not conventional")
    // Pins LIFECYCLE-REGISTRY-5.
    void builtRegistryHasNoWritePath() {
        Method[] methods = KekropModuleRegistry.class.getDeclaredMethods();

        boolean anyMutator =
                Arrays.stream(methods)
                        .anyMatch(m ->
                                m.getName().equals("put")
                                        || m.getName().equals("set")
                                        || m.getName().equals("remove")
                                        || m.getName().equals("clear"));

        assertThat(anyMutator)
                .as(
                        "KekropModuleRegistry must expose no mutator; a module handed this type can only read")
                .isFalse();
    }

    @Test
    @DisplayName("the registry is not a Builder and cannot be cast back into one")
    // Pins LIFECYCLE-REGISTRY-5.
    void registryIsNotItsOwnBuilder() {
        KekropModuleRegistry registry = KekropModuleRegistry.builder().build();

        assertThat(registry).isNotInstanceOf(KekropModuleRegistry.Builder.class);
    }

    @Test
    @DisplayName("tryGet returns the entry put for a present type, type-safely")
    // Pins LIFECYCLE-REGISTRY-7.
    void tryGetReturnsPresentEntry() {
        Settings settings = new Settings("s3cr3t");

        KekropModuleRegistry registry =
                KekropModuleRegistry.builder().put(Settings.class, settings).build();

        assertThat(registry.tryGet(Settings.class)).contains(settings);
    }

    @Test
    @DisplayName("tryGet returns an empty Optional for a missing type, never throwing")
    // Pins LIFECYCLE-REGISTRY-7.
    void tryGetReturnsEmptyForMissingEntry() {
        KekropModuleRegistry registry = KekropModuleRegistry.builder().build();

        assertThat(registry.tryGet(Settings.class)).isEmpty();
    }

    @Test
    @DisplayName("tryGet takes no requestedBy — it never fails, so there is nothing to address")
    // Pins LIFECYCLE-REGISTRY-7.
    void tryGetTakesNoRequestedByArgument() {
        Method[] methods = KekropModuleRegistry.class.getDeclaredMethods();

        Optional<Method> tryGet =
                Arrays.stream(methods).filter(m -> m.getName().equals("tryGet")).findFirst();

        assertThat(tryGet).isPresent();
        assertThat(tryGet.orElseThrow().getParameterCount())
                .as("tryGet has no failure to address, unlike get(Class, String)")
                .isEqualTo(1);
    }

    @Test
    @DisplayName(
            "Builder.put rejects a null type and a null value with a NullPointerException naming the argument")
    @SuppressWarnings(
            "DataFlowIssue") // intentional nulls to @NotNull parameters, asserting fail-fast
    // rejection
    void builderPutRejectsNullTypeAndNullValue() {
        KekropModuleRegistry.Builder builder = KekropModuleRegistry.builder();

        assertThatThrownBy(() -> builder.put(null, "value"))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("type");
        assertThatThrownBy(() -> builder.put(String.class, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("value");
    }

    @Test
    @DisplayName(
            "get rejects a null type and a null requestedBy with a NullPointerException naming the argument")
    @SuppressWarnings(
            "DataFlowIssue") // intentional nulls to @NotNull parameters, asserting fail-fast
    // rejection
    void getRejectsNullTypeAndNullRequestedBy() {
        KekropModuleRegistry registry =
                KekropModuleRegistry.builder().put(Settings.class, new Settings("s")).build();

        assertThatThrownBy(() -> registry.get(null, "module"))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("type");
        assertThatThrownBy(() -> registry.get(Settings.class, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("requestedBy");
    }

    @Test
    @DisplayName("tryGet rejects a null type with a NullPointerException naming the argument")
    @SuppressWarnings(
            "DataFlowIssue") // intentional null to a @NotNull parameter, asserting fail-fast
    // rejection
    void tryGetRejectsNullType() {
        KekropModuleRegistry registry = KekropModuleRegistry.builder().build();

        assertThatThrownBy(() -> registry.tryGet(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("type");
    }

    @Test
    @DisplayName(
            "withEntry returns a new registry holding every existing entry plus one and never mutates the original")
    // Pins LIFECYCLE-RUNNING-8 and the single layered entry of LIFECYCLE-RUNNING-1.
    void withEntryCopiesAndAddsWithoutMutatingTheOriginal() {
        Settings settings = new Settings("s3cr3t");
        KekropModuleRegistry original =
                KekropModuleRegistry.builder().put(Settings.class, settings).build();

        KekropModuleRegistry extended = original.withEntry(String.class, "extra");

        assertThat(extended).isNotSameAs(original);
        assertThat(extended.get(Settings.class, "test-module")).isSameAs(settings);
        assertThat(extended.get(String.class, "test-module")).isEqualTo("extra");
        assertThat(original.tryGet(String.class)).isEmpty();
    }

    @Test
    @DisplayName(
            "the registry class is final with only private constructors, so builder().build() is its only way in")
    // Pins LIFECYCLE-STRUCTURE-2.
    void registryIsFinalWithOnlyPrivateConstructors() {
        assertThat(Modifier.isFinal(KekropModuleRegistry.class.getModifiers())).isTrue();
        assertThat(KekropModuleRegistry.class.getDeclaredConstructors())
                .allSatisfy(constructor ->
                        assertThat(Modifier.isPrivate(constructor.getModifiers())).isTrue());
    }

    @Test
    @DisplayName(
            "KekropMissingRegistryEntryException is a final RuntimeException with the fixed message wording")
    // Pins LIFECYCLE-EXCEPTION-2.
    void missingEntryExceptionIsFinalUncheckedWithFixedWording() {
        KekropMissingRegistryEntryException failure =
                new KekropMissingRegistryEntryException(Settings.class, "auth-module");

        assertThat(failure).isInstanceOf(RuntimeException.class);
        assertThat(Modifier.isFinal(KekropMissingRegistryEntryException.class.getModifiers()))
                .isTrue();
        assertThat(failure)
                .hasMessage(
                        "Module 'auth-module' requested a registry entry of type '"
                                + Settings.class.getName()
                                + "', but the application never put one in before the run.");
    }
}
