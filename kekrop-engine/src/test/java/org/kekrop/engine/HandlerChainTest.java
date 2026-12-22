package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.annotation.Annotation;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * Oracle for {@link HandlerChain}: the validated, deterministically ordered chain
 * built eagerly from the discovered {@code List<Handler>}, before any handler runs.
 * <p>
 * This is the risky algorithmic core of the engine, so it is tested directly. The four
 * Bucket-A invariants are encoded here:
 * <ul>
 *   <li><b>duplicate {@code handles()}</b> across two handlers fails clearly before start
 *       (architecture invariant: one annotation &harr; one handler);</li>
 *   <li><b>cycle</b> in the {@code after()} graph fails clearly, naming the cyclic members;</li>
 *   <li>an {@code after()} <b>target owned by no loaded handler</b> is dropped and warned via
 *       {@link EngineLog} (no failure — partial feature sets must keep working);</li>
 *   <li>the output order is <b>deterministic and independent of input / {@code ServiceLoader}
 *       order</b> — a shuffled input yields a stable chain, tie-broken by handled-annotation FQN.</li>
 * </ul>
 * Ordering is verified through the public {@link HandlerChain#of(List, EngineLog)} factory and the
 * {@link HandlerChain#handlers()} accessor only; the chain is identified by each handler's
 * {@link Handler#handles()} type, never by {@code ServiceLoader} position.
 * <p>
 * The fixtures and the assertions are written against the {@link HandlerChain} and {@link EngineLog}
 * contract.
 */
class HandlerChainTest {

    // --- Fixture annotations. The engine reads only their names; FQN ascending order is
    // Alpha < Bravo < Charlie < Zulu, which is the tie-break the deterministic-order test relies
    // on.

    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.TYPE)
    @interface AlphaMark {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.TYPE)
    @interface BravoMark {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.TYPE)
    @interface CharlieMark {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.TYPE)
    @interface ZuluMark {}

    /**
     * A configurable handler: it owns one annotation and optionally declares {@code after()} targets.
     * Used for every scenario except the duplicate-{@code handles()} one, which needs two genuinely
     * distinct handler classes so the failure can name both.
     */
    private static final class FakeHandler implements Handler {
        @NotNull private final Class<? extends Annotation> handled;
        @NotNull private final Set<Class<? extends Annotation>> afterTargets;

        @SafeVarargs
        FakeHandler(
                @NotNull Class<? extends Annotation> handled,
                @NotNull Class<? extends Annotation>... afterTargets) {
            this.handled = handled;
            this.afterTargets = new LinkedHashSet<>(Arrays.asList(afterTargets));
        }

        @NotNull
        @Override
        public Class<? extends Annotation> handles() {
            return handled;
        }

        @NotNull
        @Override
        public Set<Class<? extends Annotation>> after() {
            return afterTargets;
        }

        @Override
        public void handle(@NotNull Context ctx) {
            // No-op: ordering, not execution, is under test here.
        }
    }

    /**
     * One of two distinct handler classes that both claim {@link AlphaMark}, so the duplicate failure
     * can name both classes.
     */
    private static final class DuplicateHandlerOne implements Handler {
        @NotNull
        @Override
        public Class<? extends Annotation> handles() {
            return AlphaMark.class;
        }

        @Override
        public void handle(@NotNull Context ctx) {
            // No-op.
        }
    }

    /**
     * The second handler colliding on {@link AlphaMark} (see {@link DuplicateHandlerOne}).
     */
    private static final class DuplicateHandlerTwo implements Handler {
        @NotNull
        @Override
        public Class<? extends Annotation> handles() {
            return AlphaMark.class;
        }

        @Override
        public void handle(@NotNull Context ctx) {
            // No-op.
        }
    }

    /**
     * A real (non-mock) capturing {@link EngineLog}: it records every {@code info} / {@code warn}
     * line so a test can assert the dropped-target warning was emitted. Mocking is reserved for
     * infrastructure boundaries; a sink this trivial is better verified with a real fake.
     */
    private static final class CapturingLog implements EngineLog {
        // Symmetric recording fixture: both channels are captured so any test can assert either;
        // this
        // test asserts on `warns`, so `infos` is written but deliberately not queried.
        @SuppressWarnings("MismatchedQueryAndUpdateOfCollection")
        @NotNull
        final List<String> infos = new ArrayList<>();

        @NotNull final List<String> warns = new ArrayList<>();

        @Override
        public void info(@NotNull String message) {
            infos.add(message);
        }

        @Override
        public void warn(@NotNull String message) {
            warns.add(message);
        }
    }

    @NotNull
    private static List<Class<? extends Annotation>> handledOrder(@NotNull HandlerChain chain) {
        return chain.handlers().stream().map(Handler::handles).collect(Collectors.toList());
    }

    /**
     * Builds a contract-violating {@link Handler} via a JDK dynamic proxy, faithfully modelling a
     * misbehaving third-party SPI implementation arriving over the {@code ServiceLoader} trust
     * boundary. A proxy (rather than a concrete fixture) is used so the deliberate {@code null} — a
     * {@code null} {@link Handler#handles()} or a {@code null} element in {@link Handler#after()} —
     * carries no source-level {@code @NotNull} inspection warning, while still exercising the guard
     * the engine owns against external handlers it does not control.
     */
    @NotNull
    private static Handler malformedHandler(
            @Nullable Class<? extends Annotation> handles,
            @NotNull Set<Class<? extends Annotation>> after) {
        return (Handler)
                Proxy.newProxyInstance(
                        HandlerChainTest.class.getClassLoader(),
                        new Class<?>[] {Handler.class},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "handles" -> handles;
                                    case "after" -> after;
                                    case "handle" ->
                                            null; // void, never reached: of() rejects before any
                                    // handler runs
                                    case "toString" -> "malformedHandler";
                                    case "hashCode" -> System.identityHashCode(proxy);
                                    case "equals" -> proxy == args[0];
                                    default ->
                                            throw new UnsupportedOperationException(
                                                    method.getName());
                                });
    }

    /**
     * Runs {@link HandlerChain#of(List, EngineLog)} expecting a cycle and returns the failure message,
     * so a test can assert the message is stable across input shuffles. Version-independent (no
     * dependency on a particular {@code catchThrowableOfType} overload).
     */
    @NotNull
    private static String cycleMessageOf(@NotNull List<Handler> handlers) {
        try {
            HandlerChain.of(handlers, new CapturingLog());
        } catch (EngineException cycle) {
            return cycle.getMessage();
        }
        throw new AssertionError("expected a cycle EngineException, but of() returned normally");
    }

    // Pins ENGINE-CHAIN-2.
    // Pins ENGINE-CHAIN-2
    @Test
    void ordersIndependentlyOfInputOrderByHandledAnnotationFqn() {
        // Given three handlers with no relative after() constraint, in three different input
        // orders.
        Handler alpha = new FakeHandler(AlphaMark.class);
        Handler bravo = new FakeHandler(BravoMark.class);
        Handler charlie = new FakeHandler(CharlieMark.class);

        List<Class<? extends Annotation>> expected =
                List.of(AlphaMark.class, BravoMark.class, CharlieMark.class);

        // When / Then: every input permutation collapses to the same FQN-ascending chain, proving
        // discovery (ServiceLoader) order is not relied upon.
        assertThat(
                        handledOrder(
                                HandlerChain.of(
                                        List.of(charlie, bravo, alpha), new CapturingLog())))
                .isEqualTo(expected);
        assertThat(
                        handledOrder(
                                HandlerChain.of(
                                        List.of(bravo, alpha, charlie), new CapturingLog())))
                .isEqualTo(expected);
        assertThat(
                        handledOrder(
                                HandlerChain.of(
                                        List.of(alpha, charlie, bravo), new CapturingLog())))
                .isEqualTo(expected);
    }

    // Pins ENGINE-CHAIN-2.
    @Test
    void topologicalOrderRespectsAfterOverridingTheFqnTieBreak() {
        // Given the Alpha handler must run after Bravo. FQN order alone would place Alpha first;
        // after() must override that.
        Handler alphaAfterBravo = new FakeHandler(AlphaMark.class, BravoMark.class);
        Handler bravo = new FakeHandler(BravoMark.class);

        HandlerChain chain = HandlerChain.of(List.of(alphaAfterBravo, bravo), new CapturingLog());

        assertThat(handledOrder(chain)).containsExactly(BravoMark.class, AlphaMark.class);
    }

    // Pins ENGINE-CHAIN-2.
    @Test
    void topologicalOrderPropagatesTransitivelyAcrossMultipleLevels() {
        // Given a transitive chain: Alpha after Bravo, Bravo after Charlie. The order must honour
        // the
        // full chain (Charlie, Bravo, Alpha), exercising Kahn's indegree propagation past a single
        // edge — FQN order alone (Alpha < Bravo < Charlie) would invert it.
        Handler alphaAfterBravo = new FakeHandler(AlphaMark.class, BravoMark.class);
        Handler bravoAfterCharlie = new FakeHandler(BravoMark.class, CharlieMark.class);
        Handler charlie = new FakeHandler(CharlieMark.class);

        HandlerChain chain =
                HandlerChain.of(
                        List.of(alphaAfterBravo, bravoAfterCharlie, charlie), new CapturingLog());

        assertThat(handledOrder(chain))
                .containsExactly(CharlieMark.class, BravoMark.class, AlphaMark.class);
    }

    // Pins ENGINE-CHAIN-2.
    @Test
    void diamondGraphBreaksMidLevelTiesByFqnDeterministically() {
        // A diamond: Bravo and Charlie both run after Alpha, and Zulu runs after both. When Alpha
        // is
        // emitted it releases Bravo and Charlie together; the tie among that ready set must be
        // broken
        // by FQN (Bravo < Charlie), then Zulu last. Shuffling the input must not change the result.
        Handler alpha = new FakeHandler(AlphaMark.class);
        Handler bravoAfterAlpha = new FakeHandler(BravoMark.class, AlphaMark.class);
        Handler charlieAfterAlpha = new FakeHandler(CharlieMark.class, AlphaMark.class);
        Handler zuluAfterBoth = new FakeHandler(ZuluMark.class, BravoMark.class, CharlieMark.class);

        List<Class<? extends Annotation>> expected =
                List.of(AlphaMark.class, BravoMark.class, CharlieMark.class, ZuluMark.class);

        assertThat(
                        handledOrder(
                                HandlerChain.of(
                                        List.of(
                                                zuluAfterBoth,
                                                charlieAfterAlpha,
                                                bravoAfterAlpha,
                                                alpha),
                                        new CapturingLog())))
                .isEqualTo(expected);
        assertThat(
                        handledOrder(
                                HandlerChain.of(
                                        List.of(
                                                alpha,
                                                bravoAfterAlpha,
                                                charlieAfterAlpha,
                                                zuluAfterBoth),
                                        new CapturingLog())))
                .isEqualTo(expected);
    }

    // Pins ENGINE-CHAIN-5.
    @Test
    void selfReferentialAfterIsACycleNamingThatHandler() {
        // A handler whose after() names its own annotation is a one-node self-loop: it can never
        // have
        // its predecessor satisfied, so construction must fail naming exactly that handler.
        Handler alphaAfterItself = new FakeHandler(AlphaMark.class, AlphaMark.class);

        assertThatThrownBy(() -> HandlerChain.of(List.of(alphaAfterItself), new CapturingLog()))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(AlphaMark.class.getName());
    }

    // Pins ENGINE-CHAIN-4.
    // Pins ENGINE-CHAIN-4
    @Test
    void duplicateHandlesAcrossTwoHandlersFailsBeforeStart() {
        // Given two distinct handler classes both claiming AlphaMark (one annotation -> one
        // handler).
        Handler one = new DuplicateHandlerOne();
        Handler two = new DuplicateHandlerTwo();

        assertThatThrownBy(() -> HandlerChain.of(List.of(one, two), new CapturingLog()))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(DuplicateHandlerOne.class.getSimpleName())
                .hasMessageContaining(DuplicateHandlerTwo.class.getSimpleName())
                .hasMessageContaining(AlphaMark.class.getSimpleName());
    }

    // Pins ENGINE-CHAIN-5.
    @Test
    void cycleInTheAfterGraphFailsNamingTheCycle() {
        // Given Alpha after Bravo and Bravo after Alpha: a two-node cycle in the after() graph.
        Handler alphaAfterBravo = new FakeHandler(AlphaMark.class, BravoMark.class);
        Handler bravoAfterAlpha = new FakeHandler(BravoMark.class, AlphaMark.class);

        assertThatThrownBy(() ->
                        HandlerChain.of(
                                List.of(alphaAfterBravo, bravoAfterAlpha), new CapturingLog()))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(AlphaMark.class.getSimpleName())
                .hasMessageContaining(BravoMark.class.getSimpleName());
    }

    // Pins ENGINE-CHAIN-5.
    // Pins ENGINE-CHAIN-5
    @Test
    void cycleMessageNamesOnlyTheCycleNotDownstreamConsumers() {
        // Alpha <-> Bravo is the real cycle; Charlie merely runs after Alpha and is only blocked by
        // it, not part of it. The message must name the cycle members, not the downstream consumer.
        Handler alphaAfterBravo = new FakeHandler(AlphaMark.class, BravoMark.class);
        Handler bravoAfterAlpha = new FakeHandler(BravoMark.class, AlphaMark.class);
        Handler charlieAfterAlpha = new FakeHandler(CharlieMark.class, AlphaMark.class);

        assertThatThrownBy(() ->
                        HandlerChain.of(
                                List.of(alphaAfterBravo, bravoAfterAlpha, charlieAfterAlpha),
                                new CapturingLog()))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(AlphaMark.class.getSimpleName())
                .hasMessageContaining(BravoMark.class.getSimpleName())
                .hasMessageNotContaining(CharlieMark.class.getSimpleName());
    }

    // Pins ENGINE-CHAIN-5.
    @Test
    void cycleMemberOrderIsDeterministicUnderInputShuffle() {
        // A three-node cycle Alpha -> Bravo -> Charlie -> Alpha: every node is genuinely on the
        // cycle.
        // The reported members must come out FQN-ascending (Alpha < Bravo < Charlie) regardless of
        // the
        // discovery order, so the cycle diagnostic is reproducible (module determinism invariant).
        Handler alphaAfterCharlie = new FakeHandler(AlphaMark.class, CharlieMark.class);
        Handler bravoAfterAlpha = new FakeHandler(BravoMark.class, AlphaMark.class);
        Handler charlieAfterBravo = new FakeHandler(CharlieMark.class, BravoMark.class);

        String oneOrder =
                cycleMessageOf(List.of(alphaAfterCharlie, bravoAfterAlpha, charlieAfterBravo));
        String shuffled =
                cycleMessageOf(List.of(charlieAfterBravo, alphaAfterCharlie, bravoAfterAlpha));

        // Identical message regardless of input order ...
        assertThat(shuffled).isEqualTo(oneOrder);
        // ... with the cycle members listed FQN-ascending.
        assertThat(oneOrder.indexOf(AlphaMark.class.getName()))
                .isLessThan(oneOrder.indexOf(BravoMark.class.getName()));
        assertThat(oneOrder.indexOf(BravoMark.class.getName()))
                .isLessThan(oneOrder.indexOf(CharlieMark.class.getName()));
    }

    // Pins ENGINE-CHAIN-8.
    // Pins ENGINE-CHAIN-8
    @Test
    void handlerReturningNullFromHandlesFailsNamingItBeforeStart() {
        // A third-party handler violating the @NotNull handles() contract must surface as a clear
        // pre-start EngineException naming the offender, not an opaque NPE.
        Handler malformed = malformedHandler(null, Set.of());

        assertThatThrownBy(() -> HandlerChain.of(List.of(malformed), new CapturingLog()))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(malformed.getClass().getName());
    }

    // Pins ENGINE-CHAIN-8.
    @Test
    void handlerWithNullAfterTargetFailsNamingItBeforeStart() {
        // A null element inside after() likewise must fail clearly, naming the offending handler.
        Set<Class<? extends Annotation>> afterWithNull = new LinkedHashSet<>();
        afterWithNull.add(null);
        Handler malformed = malformedHandler(AlphaMark.class, afterWithNull);

        assertThatThrownBy(() -> HandlerChain.of(List.of(malformed), new CapturingLog()))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(malformed.getClass().getName());
    }

    // Pins ENGINE-CHAIN-7.
    // Pins ENGINE-CHAIN-7
    @Test
    void afterTargetOwnedByNoHandlerIsDroppedAndWarned() {
        // Given the only handler declares after(ZuluMark), but no handler owns ZuluMark.
        CapturingLog log = new CapturingLog();
        Handler alphaAfterZulu = new FakeHandler(AlphaMark.class, ZuluMark.class);

        // When: building must succeed (partial feature sets keep working) ...
        HandlerChain chain = HandlerChain.of(List.of(alphaAfterZulu), log);

        // Then: the handler survives and a warning names the dropped target.
        assertThat(handledOrder(chain)).containsExactly(AlphaMark.class);
        assertThat(log.warns)
                .anySatisfy(w -> assertThat(w).contains(ZuluMark.class.getSimpleName()));
    }

    // Pins ENGINE-CHAIN-9.
    @Test
    void returnedChainIsImmutable() {
        HandlerChain chain =
                HandlerChain.of(List.of(new FakeHandler(AlphaMark.class)), new CapturingLog());

        assertThatThrownBy(() -> chain.handlers().add(new FakeHandler(BravoMark.class)))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    // Pins ENGINE-CHAIN-9.
    @Test
    void emptyHandlerListYieldsEmptyChainWithoutWarning() {
        CapturingLog log = new CapturingLog();

        HandlerChain chain = HandlerChain.of(List.of(), log);

        assertThat(chain.handlers()).isEmpty();
        assertThat(log.warns).isEmpty();
    }

    @Test
    // Intentional null arguments: this test verifies the fail-fast guard rejects them.
    @SuppressWarnings("DataFlowIssue")
    void rejectsNullArgumentsToFailFast() {
        assertThatThrownBy(() -> HandlerChain.of(null, new CapturingLog()))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("handlers");

        assertThatThrownBy(() -> HandlerChain.of(List.of(), null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("log");
    }

    // Pins ENGINE-CHAIN-9.
    @Test
    void handlerChainIsFinal() {
        assertThat(Modifier.isFinal(HandlerChain.class.getModifiers())).isTrue();
    }

    // --- handledAnnotationNames() exposes the chain's owned annotation FQNs -------------------

    // Pins ENGINE-CHAIN-9.
    @Test
    void handledAnnotationNamesExposesTheFqnsOfEveryOwnedAnnotation() {
        // The chain already indexes the FQN each handler owns; the engine builds its
        // AnnotationScanner from this authoritative set rather than re-deriving the names itself.
        HandlerChain chain =
                HandlerChain.of(
                        List.of(
                                new FakeHandler(AlphaMark.class),
                                new FakeHandler(BravoMark.class),
                                new FakeHandler(CharlieMark.class)),
                        new CapturingLog());

        assertThat(chain.handledAnnotationNames())
                .containsExactlyInAnyOrder(
                        AlphaMark.class.getName(),
                        BravoMark.class.getName(),
                        CharlieMark.class.getName());
    }

    // Pins ENGINE-CHAIN-9.
    @Test
    void handledAnnotationNamesSetIsImmutable() {
        // Bucket-A: the accessor returns the chain's own owner-index key snapshot. Mutating it
        // must be rejected so a caller (e.g. the engine's AnnotationScanner) cannot corrupt the
        // chain's
        // authoritative handled-annotation set. Mirrors returnedChainIsImmutable for handlers().
        HandlerChain chain =
                HandlerChain.of(List.of(new FakeHandler(AlphaMark.class)), new CapturingLog());

        assertThatThrownBy(() -> chain.handledAnnotationNames().add(BravoMark.class.getName()))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    // Pins ENGINE-CHAIN-9.
    @Test
    void handledAnnotationNamesIsEmptyForAnEmptyChain() {
        // No handlers -> no handled annotations. The engine reads this as "nothing is ever
        // selected", so no class is taken into the model.
        HandlerChain chain = HandlerChain.of(List.of(), new CapturingLog());

        assertThat(chain.handledAnnotationNames()).isEmpty();
    }
}
