package org.kekrop.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Contract oracle for {@code Outcome} and {@code KekropRefusal}: the two sides of a route's returned value.
 */
// Pins WEB-REFUSAL-1
// Pins WEB-OUTCOME-1
// Pins WEB-OUTCOME-2
// Pins WEB-OUTCOME-3
// Pins WEB-OUTCOME-5
@DisplayName("Outcome and KekropRefusal contract")
class OutcomeContractTest {

    private record InsufficientFunds(String coin, int available) implements KekropRefusal {
        @Override
        public @NotNull String detail() {
            return "Not enough gold";
        }
    }

    @Test
    @DisplayName(
            "KekropRefusal is a public interface with the single abstract method detail() returning String")
    void refusalInterfaceShape() {
        Method[] methods = KekropRefusal.class.getDeclaredMethods();

        assertThat(KekropRefusal.class.isInterface()).isTrue();
        assertThat(Modifier.isPublic(KekropRefusal.class.getModifiers())).isTrue();
        assertThat(methods).hasSize(1);
        assertThat(methods[0].getName()).isEqualTo("detail");
        assertThat(methods[0].getParameterCount()).isZero();
        assertThat(methods[0].getReturnType()).isEqualTo(String.class);
        assertThat(Modifier.isAbstract(methods[0].getModifiers())).isTrue();
    }

    @Test
    @DisplayName("KekropRefusal itself carries neither @StatusCode nor @ErrorCode")
    void refusalInterfaceCarriesNoCodeAnnotations() throws IOException {
        // StatusCode and ErrorCode are RetentionPolicy.CLASS, so reflection never sees them: read
        // the class file.
        ClassModel model;
        try (InputStream in = KekropRefusal.class.getResourceAsStream("KekropRefusal.class")) {
            assertThat(in).isNotNull();
            model = ClassFile.of().parse(in.readAllBytes());
        }

        assertThat(model.findAttribute(Attributes.runtimeInvisibleAnnotations())).isEmpty();
        assertThat(model.findAttribute(Attributes.runtimeVisibleAnnotations())).isEmpty();
    }

    @Test
    @DisplayName("Outcome is a public final class with no public constructor")
    void outcomeShape() {
        assertThat(Modifier.isPublic(Outcome.class.getModifiers())).isTrue();
        assertThat(Modifier.isFinal(Outcome.class.getModifiers())).isTrue();
        assertThat(Outcome.class.getConstructors()).isEmpty();
    }

    @Test
    @DisplayName("ok(response) reports a success and returns that same Response")
    void okCarriesTheSameResponse() {
        Response<String> response = Response.of("hello");

        Outcome<String, InsufficientFunds> outcome = Outcome.ok(response);

        assertThat(outcome.refused()).isFalse();
        assertThat(outcome.response()).isSameAs(response);
    }

    @Test
    @DisplayName("refuse(refusal) reports a refusal and returns that same refusal")
    void refuseCarriesTheSameRefusal() {
        InsufficientFunds refusal = new InsufficientFunds("gold", 5);

        Outcome<String, InsufficientFunds> outcome = Outcome.refuse(refusal);

        assertThat(outcome.refused()).isTrue();
        assertThat(outcome.refusal()).isSameAs(refusal);
    }

    @Test
    @DisplayName("ok() reports a success whose Response has a null body, no header and no cookie")
    void okWithoutArgumentsCarriesAnEmptyResponse() {
        Outcome<Void, InsufficientFunds> outcome = Outcome.ok();

        assertThat(outcome.refused()).isFalse();
        assertThat(outcome.response().body()).isNull();
        assertThat(outcome.response().headers()).isEmpty();
        assertThat(outcome.response().cookies()).isEmpty();
        assertThat(outcome.response().notModified()).isFalse();
    }

    @Test
    @DisplayName("refusal() on the success of ok() throws IllegalStateException")
    void refusalOnBodilessSuccessThrows() {
        Outcome<Void, InsufficientFunds> outcome = Outcome.ok();

        assertThatThrownBy(outcome::refusal).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("a null argument to ok is refused")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    void okRefusesNull() {
        assertThatThrownBy(() -> Outcome.<String, InsufficientFunds>ok(null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("a null argument to refuse is refused")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    void refuseRefusesNull() {
        assertThatThrownBy(() -> Outcome.<String, InsufficientFunds>refuse(null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("response() on a refusal throws IllegalStateException")
    void responseOnRefusalThrows() {
        Outcome<String, InsufficientFunds> outcome =
                Outcome.refuse(new InsufficientFunds("gold", 5));

        assertThatThrownBy(outcome::response).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("refusal() on a success throws IllegalStateException")
    void refusalOnSuccessThrows() {
        Outcome<String, InsufficientFunds> outcome = Outcome.ok(Response.of("hello"));

        assertThatThrownBy(outcome::refusal).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("Outcome declares no status member")
    void outcomeDeclaresNoStatus() {
        assertThat(
                        Arrays.stream(Outcome.class.getDeclaredMethods())
                                .map(m -> m.getName().toLowerCase()))
                .noneMatch(name -> name.contains("status"));
        assertThat(
                        Arrays.stream(Outcome.class.getDeclaredFields())
                                .map(f -> f.getName().toLowerCase()))
                .noneMatch(name -> name.contains("status"));
    }
}
