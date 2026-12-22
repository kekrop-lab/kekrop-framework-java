package org.kekrop.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * Oracle for {@link KekropModuleChain}, mirroring {@code kekrop-engine}'s
 * {@code HandlerChainTest}: the validated, deterministically ordered chain built eagerly from the
 * discovered {@code List<KekropModule>}, before any module is initialized.
 * <p>
 * {@code after()} addresses a module by its own concrete class, so — unlike
 * {@code HandlerChain}, where several handler classes can all claim distinct annotations — each graph
 * node under test here needs its own dedicated module class. {@link AlphaModule}/{@link BravoModule}/
 * {@link CharlieModule}/{@link ZuluModule} play that role, with their FQNs deliberately ascending
 * (Alpha &lt; Bravo &lt; Charlie &lt; Zulu) to drive the tie-break assertions.
 * <p>
 * The Bucket-A invariants under test: a duplicate concrete module class fails clearly before start; a
 * cycle in the {@code after()} graph fails clearly, naming the cyclic members; an {@code after()}
 * target discovered by no module is dropped and warned through {@code KekropLogger} (no failure); and
 * the output order is deterministic and independent of input / {@code ServiceLoader} order.
 */
class KekropModuleChainTest {

    /**
     * A configurable module: fixed identity per subclass, optionally declaring {@code after()} targets
     * by class. Concrete subclasses ({@link AlphaModule} etc.) give each logical graph node its own
     * concrete class, since {@code after()} addresses a module by class.
     */
    private abstract static class TestModule implements KekropModule {
        @NotNull private final String id;
        @NotNull private final Set<Class<? extends KekropModule>> afterTargets;

        @SafeVarargs
        TestModule(@NotNull String id, @NotNull Class<? extends KekropModule>... afterTargets) {
            this.id = id;
            this.afterTargets = new LinkedHashSet<>(Arrays.asList(afterTargets));
        }

        @NotNull
        @Override
        public String id() {
            return id;
        }

        @NotNull
        @Override
        public Set<Class<? extends KekropModule>> after() {
            return afterTargets;
        }

        @Override
        public void init(@NotNull KekropModuleRegistry registry) {
            // No-op: ordering, not initialization, is under test here.
        }
    }

    private static final class AlphaModule extends TestModule {
        @SafeVarargs
        AlphaModule(@NotNull String id, @NotNull Class<? extends KekropModule>... afterTargets) {
            super(id, afterTargets);
        }
    }

    private static final class BravoModule extends TestModule {
        @SafeVarargs
        BravoModule(@NotNull String id, @NotNull Class<? extends KekropModule>... afterTargets) {
            super(id, afterTargets);
        }
    }

    private static final class CharlieModule extends TestModule {
        @SafeVarargs
        CharlieModule(@NotNull String id, @NotNull Class<? extends KekropModule>... afterTargets) {
            super(id, afterTargets);
        }
    }

    private static final class ZuluModule extends TestModule {
        @SafeVarargs
        ZuluModule(@NotNull String id, @NotNull Class<? extends KekropModule>... afterTargets) {
            super(id, afterTargets);
        }
    }

    /**
     * A module class never included in a chain's input, standing in for "a class {@code after()} names
     * whose module is not among the discovered set".
     */
    private static final class UndiscoveredModule extends TestModule {
        UndiscoveredModule() {
            super("undiscovered");
        }
    }

    /**
     * A run-first ({@link KekropModule#first()} {@code true}) module class,
     * dedicated exactly like {@link AlphaModule} et al. since {@code after()} addresses a module by class.
     * Not {@code final}, so {@link AnotherFirstModule} can give the "two run-first modules" scenarios
     * their own second, distinct concrete class.
     */
    private static class FirstModule extends TestModule {
        @SafeVarargs
        FirstModule(@NotNull String id, @NotNull Class<? extends KekropModule>... afterTargets) {
            super(id, afterTargets);
        }

        @Override
        public boolean first() {
            return true;
        }
    }

    private static final class AnotherFirstModule extends FirstModule {
        @SafeVarargs
        AnotherFirstModule(
                @NotNull String id, @NotNull Class<? extends KekropModule>... afterTargets) {
            super(id, afterTargets);
        }
    }

    @NotNull
    private static List<String> idsOf(@NotNull KekropModuleChain chain) {
        return chain.modules().stream().map(KekropModule::id).collect(Collectors.toList());
    }

    /**
     * Builds a contract-violating {@link KekropModule} via a JDK dynamic proxy, faithfully modelling a
     * misbehaving third-party SPI implementation arriving over the {@code ServiceLoader} trust
     * boundary — the same technique {@code HandlerChainTest} uses for {@code Handler}.
     */
    @NotNull
    private static KekropModule malformedModule(
            @Nullable String id, @Nullable Set<Class<? extends KekropModule>> after) {
        return (KekropModule)
                Proxy.newProxyInstance(
                        KekropModuleChainTest.class.getClassLoader(),
                        new Class<?>[] {KekropModule.class},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "id" -> id;
                                    case "after" -> after;
                                    case "init" ->
                                            null; // void, never reached: of() rejects before any
                                    // module runs
                                    case "shutdown" -> null; // void, unreachable default method
                                    case "toString" -> "malformedModule";
                                    case "hashCode" -> System.identityHashCode(proxy);
                                    case "equals" -> proxy == args[0];
                                    default ->
                                            throw new UnsupportedOperationException(
                                                    method.getName());
                                });
    }

    /**
     * Runs {@link KekropModuleChain#of(List)} expecting a cycle and returns the
     * failure message, so a test can assert the message is stable across input shuffles.
     */
    @NotNull
    private static String cycleMessageOf(@NotNull List<KekropModule> modules) {
        try {
            KekropModuleChain.of(modules);
        } catch (KekropLifecycleException cycle) {
            return cycle.getMessage();
        }
        throw new AssertionError(
                "expected a cycle KekropLifecycleException, but of() returned normally");
    }

    @Test
    // Pins LIFECYCLE-ORDERING-3.
    void ordersIndependentlyOfInputOrderByConcreteClassName() {
        // Given three modules with no relative after() constraint, in three different input orders.
        KekropModule alpha = new AlphaModule("alpha");
        KekropModule bravo = new BravoModule("bravo");
        KekropModule charlie = new CharlieModule("charlie");

        List<String> expected = List.of("alpha", "bravo", "charlie");

        // When / Then: every input permutation collapses to the same class-name-ascending chain,
        // proving discovery (ServiceLoader) order is not relied upon.
        assertThat(idsOf(KekropModuleChain.of(List.of(charlie, bravo, alpha)))).isEqualTo(expected);
        assertThat(idsOf(KekropModuleChain.of(List.of(bravo, alpha, charlie)))).isEqualTo(expected);
        assertThat(idsOf(KekropModuleChain.of(List.of(alpha, charlie, bravo)))).isEqualTo(expected);
    }

    @Test
    // Pins LIFECYCLE-ORDERING-3.
    void topologicalOrderRespectsAfterOverridingTheClassNameTieBreak() {
        // Given Alpha must come up after Bravo. Class-name order alone would place Alpha first;
        // after() must override that.
        KekropModule alphaAfterBravo = new AlphaModule("alpha", BravoModule.class);
        KekropModule bravo = new BravoModule("bravo");

        KekropModuleChain chain = KekropModuleChain.of(List.of(alphaAfterBravo, bravo));

        assertThat(idsOf(chain)).containsExactly("bravo", "alpha");
    }

    @Test
    // Pins LIFECYCLE-ORDERING-3.
    void topologicalOrderPropagatesTransitivelyAcrossMultipleLevels() {
        // Given a transitive chain: Alpha after Bravo, Bravo after Charlie. Class-name order alone
        // (Alpha < Bravo < Charlie) would invert it.
        KekropModule alphaAfterBravo = new AlphaModule("alpha", BravoModule.class);
        KekropModule bravoAfterCharlie = new BravoModule("bravo", CharlieModule.class);
        KekropModule charlie = new CharlieModule("charlie");

        KekropModuleChain chain =
                KekropModuleChain.of(List.of(alphaAfterBravo, bravoAfterCharlie, charlie));

        assertThat(idsOf(chain)).containsExactly("charlie", "bravo", "alpha");
    }

    @Test
    // Pins LIFECYCLE-ORDERING-3.
    void diamondGraphBreaksMidLevelTiesByClassNameDeterministically() {
        // A diamond: Bravo and Charlie both run after Alpha, and Zulu runs after both. When Alpha
        // is
        // emitted it releases Bravo and Charlie together; the tie among that ready set must be
        // broken
        // by class name (Bravo < Charlie), then Zulu last. Shuffling the input must not change it.
        KekropModule alpha = new AlphaModule("alpha");
        KekropModule bravoAfterAlpha = new BravoModule("bravo", AlphaModule.class);
        KekropModule charlieAfterAlpha = new CharlieModule("charlie", AlphaModule.class);
        KekropModule zuluAfterBoth = new ZuluModule("zulu", BravoModule.class, CharlieModule.class);

        List<String> expected = List.of("alpha", "bravo", "charlie", "zulu");

        assertThat(
                        idsOf(
                                KekropModuleChain.of(
                                        List.of(
                                                zuluAfterBoth,
                                                charlieAfterAlpha,
                                                bravoAfterAlpha,
                                                alpha))))
                .isEqualTo(expected);
        assertThat(
                        idsOf(
                                KekropModuleChain.of(
                                        List.of(
                                                alpha,
                                                bravoAfterAlpha,
                                                charlieAfterAlpha,
                                                zuluAfterBoth))))
                .isEqualTo(expected);
    }

    @Test
    // Pins LIFECYCLE-ORDERING-4.
    void selfReferentialAfterIsACycleNamingThatModule() {
        // A module whose after() names its own class is a one-node self-loop: it can never have its
        // predecessor satisfied, so construction must fail naming exactly that class.
        KekropModule alphaAfterItself = new AlphaModule("alpha", AlphaModule.class);

        assertThatThrownBy(() -> KekropModuleChain.of(List.of(alphaAfterItself)))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining(AlphaModule.class.getName());
    }

    @Test
    // Pins LIFECYCLE-ORDERING-1.
    void duplicateConcreteModuleClassFailsBeforeStart() {
        // Given two discovered instances of the SAME class (a plausible misconfiguration: the same
        // module jar included twice). after() addresses a module unambiguously by class,
        // so two owners of that class must fail before any ordering work.
        KekropModule one = new AlphaModule("alpha-one");
        KekropModule two = new AlphaModule("alpha-two");

        assertThatThrownBy(() -> KekropModuleChain.of(List.of(one, two)))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining(AlphaModule.class.getName())
                .hasMessageContaining("alpha-one")
                .hasMessageContaining("alpha-two");
    }

    @Test
    // Pins LIFECYCLE-ORDERING-4.
    void cycleInTheAfterGraphFailsNamingTheCycle() {
        // Given Alpha after Bravo and Bravo after Alpha: a two-node cycle in the after() graph.
        KekropModule alphaAfterBravo = new AlphaModule("alpha", BravoModule.class);
        KekropModule bravoAfterAlpha = new BravoModule("bravo", AlphaModule.class);

        assertThatThrownBy(() -> KekropModuleChain.of(List.of(alphaAfterBravo, bravoAfterAlpha)))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining(AlphaModule.class.getSimpleName())
                .hasMessageContaining(BravoModule.class.getSimpleName());
    }

    @Test
    // Pins LIFECYCLE-ORDERING-4.
    void cycleMessageNamesOnlyTheCycleNotDownstreamConsumers() {
        // Alpha <-> Bravo is the real cycle; Charlie merely runs after Alpha and is only blocked by
        // it,
        // not part of it. The message must name the cycle members, not the downstream consumer.
        KekropModule alphaAfterBravo = new AlphaModule("alpha", BravoModule.class);
        KekropModule bravoAfterAlpha = new BravoModule("bravo", AlphaModule.class);
        KekropModule charlieAfterAlpha = new CharlieModule("charlie", AlphaModule.class);

        assertThatThrownBy(() ->
                        KekropModuleChain.of(
                                List.of(alphaAfterBravo, bravoAfterAlpha, charlieAfterAlpha)))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining(AlphaModule.class.getSimpleName())
                .hasMessageContaining(BravoModule.class.getSimpleName())
                .hasMessageNotContaining(CharlieModule.class.getSimpleName());
    }

    @Test
    // Pins LIFECYCLE-ORDERING-4.
    void cycleMemberOrderIsDeterministicUnderInputShuffle() {
        // A three-node cycle Alpha -> Bravo -> Charlie -> Alpha: every node is genuinely on the
        // cycle.
        // The reported members must come out class-name-ascending regardless of discovery order.
        KekropModule alphaAfterCharlie = new AlphaModule("alpha", CharlieModule.class);
        KekropModule bravoAfterAlpha = new BravoModule("bravo", AlphaModule.class);
        KekropModule charlieAfterBravo = new CharlieModule("charlie", BravoModule.class);

        String oneOrder =
                cycleMessageOf(List.of(alphaAfterCharlie, bravoAfterAlpha, charlieAfterBravo));
        String shuffled =
                cycleMessageOf(List.of(charlieAfterBravo, alphaAfterCharlie, bravoAfterAlpha));

        // Identical message regardless of input order ...
        assertThat(shuffled).isEqualTo(oneOrder);
        // ... with the cycle members listed class-name-ascending.
        assertThat(oneOrder.indexOf(AlphaModule.class.getName()))
                .isLessThan(oneOrder.indexOf(BravoModule.class.getName()));
        assertThat(oneOrder.indexOf(BravoModule.class.getName()))
                .isLessThan(oneOrder.indexOf(CharlieModule.class.getName()));
    }

    @Test
    // Pins LIFECYCLE-ORDERING-7.
    void moduleReturningNullFromIdFailsNamingItBeforeStart() {
        // A third-party module violating the @NotNull id() contract must surface as a clear
        // pre-start
        // failure naming the offending class, not an opaque NPE.
        KekropModule malformed = malformedModule(null, Set.of());

        assertThatThrownBy(() -> KekropModuleChain.of(List.of(malformed)))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining(malformed.getClass().getName());
    }

    @Test
    // Pins LIFECYCLE-ORDERING-7.
    void moduleWithNullAfterTargetFailsNamingItBeforeStart() {
        // A null element inside after() likewise must fail clearly, naming the offending module.
        Set<Class<? extends KekropModule>> afterWithNull = new LinkedHashSet<>();
        afterWithNull.add(null);
        KekropModule malformed = malformedModule("malformed", afterWithNull);

        assertThatThrownBy(() -> KekropModuleChain.of(List.of(malformed)))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining(malformed.getClass().getName());
    }

    @Test
    // Pins LIFECYCLE-ORDERING-5 and LIFECYCLE-ORDERING-6.
    void afterTargetDiscoveredByNoModuleIsDroppedAndWarned() {
        // Given the only module declares after(UndiscoveredModule), but no discovered module is
        // that
        // class.
        CapturingLog log = new CapturingLog();
        KekropModule alphaAfterUndiscovered = new AlphaModule("alpha", UndiscoveredModule.class);

        // When: building must succeed (a partial/valid configuration keeps working) ...
        KekropModuleChain chain = KekropModuleChain.of(List.of(alphaAfterUndiscovered));

        // Then: the module survives and a warning names the dropped target — never silent.
        assertThat(idsOf(chain)).containsExactly("alpha");
        assertThat(log.warns)
                .anySatisfy(w -> assertThat(w).contains(UndiscoveredModule.class.getName()));
    }

    @Test
    // Pins LIFECYCLE-ORDERING-12.
    void returnedChainIsImmutable() {
        KekropModuleChain chain = KekropModuleChain.of(List.of(new AlphaModule("alpha")));

        assertThatThrownBy(() -> chain.modules().add(new BravoModule("bravo")))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    // Pins LIFECYCLE-ORDERING-12.
    void emptyModuleListOrdersToAnEmptyChain() {
        KekropModuleChain chain = KekropModuleChain.of(Collections.emptyList());

        assertThat(chain.modules()).isEmpty();
    }

    @Test
    // Pins LIFECYCLE-ORDERING-8.
    void runFirstModuleIsOrderedBeforeEveryNonFirstModule() {
        // A run-first module with no after() relation to the others at all —
        // class-name order alone (Alpha < Bravo < First...) would place it elsewhere; first() must
        // still
        // put it first.
        KekropModule first = new FirstModule("first");
        KekropModule alpha = new AlphaModule("alpha");
        KekropModule bravo = new BravoModule("bravo");

        KekropModuleChain chain = KekropModuleChain.of(List.of(bravo, alpha, first));

        assertThat(idsOf(chain)).containsExactly("first", "alpha", "bravo");
    }

    @Test
    // Pins LIFECYCLE-ORDERING-8.
    void twoRunFirstModulesOrderAmongThemselvesByAfterAsUsual() {
        // first-one still orders after first-two, exactly like an ordinary after() edge would
        // between two
        // non-first modules — being run-first only affects ordering against NON-run-first modules.
        KekropModule firstOneAfterFirstTwo = new FirstModule("first-one", AnotherFirstModule.class);
        KekropModule firstTwo = new AnotherFirstModule("first-two");
        KekropModule alpha = new AlphaModule("alpha");

        KekropModuleChain chain =
                KekropModuleChain.of(List.of(alpha, firstOneAfterFirstTwo, firstTwo));

        assertThat(idsOf(chain)).containsExactly("first-two", "first-one", "alpha");
    }

    @Test
    // Pins LIFECYCLE-ORDERING-8.
    void twoRunFirstModulesWithNoAfterRelationTieBreakByClassNameLikeAnyOtherPair() {
        // Neither run-first module names the other in after(): both still precede alpha, and the
        // tie
        // between them is broken by concrete class name, exactly as it would be for any other pair.
        KekropModule first = new FirstModule("first");
        KekropModule anotherFirst = new AnotherFirstModule("another-first");
        KekropModule alpha = new AlphaModule("alpha");

        KekropModuleChain chain = KekropModuleChain.of(List.of(alpha, anotherFirst, first));

        assertThat(idsOf(chain)).containsExactly("another-first", "first", "alpha");
    }

    @Test
    // Pins LIFECYCLE-ORDERING-10.
    void nonFirstModuleDeclaringAfterAgainstAFirstModuleIsRedundantButNeverAContradiction() {
        // The run-first ordering already guarantees "first before alpha"; declaring it explicitly
        // too
        // (a non-first module naming a run-first module in after()) must not fail — it is
        // redundant, not
        // contradictory.
        KekropModule first = new FirstModule("first");
        KekropModule alphaAfterFirst = new AlphaModule("alpha", FirstModule.class);

        KekropModuleChain chain = KekropModuleChain.of(List.of(alphaAfterFirst, first));

        assertThat(idsOf(chain)).containsExactly("first", "alpha");
    }

    @Test
    // Pins LIFECYCLE-ORDERING-9.
    void runFirstModuleDeclaringAfterAgainstANonFirstModuleFailsLikeACycle() {
        // A run-first module asking to come up before every other module (first()) while ALSO
        // declaring
        // after() against a specific non-first module contradicts itself — this must fail exactly
        // like an
        // ordinary cycle in the after() graph (KekropModule#first()'s own documented rule), not
        // silently
        // pick one constraint over the other.
        KekropModule firstAfterAlpha = new FirstModule("first", AlphaModule.class);
        KekropModule alpha = new AlphaModule("alpha");

        assertThatThrownBy(() -> KekropModuleChain.of(List.of(firstAfterAlpha, alpha)))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining(FirstModule.class.getSimpleName())
                .hasMessageContaining(AlphaModule.class.getSimpleName());
    }

    @Test
    void twoModulesOfDifferentClassesMayShareAnId() {
        // Pins LIFECYCLE-ORDERING-2: the chain keys by concrete class, id() is only a label and is
        // not
        // checked for uniqueness.
        KekropModule alpha = new AlphaModule("same-id");
        KekropModule bravo = new BravoModule("same-id");

        KekropModuleChain chain = KekropModuleChain.of(List.of(bravo, alpha));

        assertThat(idsOf(chain)).containsExactly("same-id", "same-id");
        assertThat(chain.modules()).containsExactly(alpha, bravo);
    }

    @Test
    @SuppressWarnings(
            "DataFlowIssue") // intentional nulls to @NotNull parameters, asserting fail-fast
    // rejection
    void aNullModulesListIsRejectedNamingTheArgument() {
        // Pins LIFECYCLE-ORDERING-14.
        assertThatThrownBy(() -> KekropModuleChain.of(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("modules");
    }

    @Test
    void moduleReturningANullAfterSetFailsNamingItAndSayingAfterMustNeverBeNull() {
        // Pins LIFECYCLE-ORDERING-14: a null after() set (not merely a null element) is a contract
        // violation reported as a KekropLifecycleException, not a blind NullPointerException.
        KekropModule malformed = malformedModule("malformed", null);

        assertThatThrownBy(() -> KekropModuleChain.of(List.of(malformed)))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining(malformed.getClass().getName())
                .hasMessageContaining("after() must never be null");
    }
}
