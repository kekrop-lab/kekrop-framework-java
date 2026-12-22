package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.annotation.Annotation;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.kekrop.engine.Handler;
import org.kekrop.engine.HandlerLoader;

/**
 * Oracle for this module's own {@code ServiceLoader} registration: every {@link Handler}
 * this module's built artifact registers via {@code @AutoService(Handler.class)} MUST claim a
 * DISTINCT {@link Handler#handles()} annotation — the engine's "one annotation, one handler" rule,
 * checked the way it is actually enforced in production, through {@link java.util.ServiceLoader}, not
 * by instantiating handler classes directly.
 * <p>
 * <b>Why a direct-instantiation unit test would not have caught the original defect.</b>
 * Before the fix, each of the seven
 * verb annotations was independently claimed by BOTH an {@code XxxDispatcherHandler} and an {@code
 * XxxOpenApiHandler} — fourteen live {@code @AutoService}-registered providers for seven annotations.
 * A test that merely {@code new}s two handler classes and calls {@code handles()} on each proves
 * nothing about whether the engine's real discovery path — {@link HandlerLoader#load}, which goes
 * through {@link java.util.ServiceLoader} against this module's own compiled {@code
 * META-INF/services/org.kekrop.engine.Handler} — actually produces two providers for one annotation.
 * This test discovers handlers the SAME way the real plugin does (the {@code kekrop-web-e2e}
 * rig confirms it end-to-end; this is the fast, in-module confirmation of the same fact) and would have
 * failed loudly against the fourteen-registration state.
 */
class HandlerServiceLoaderRegistrationTest {

    // Pins WEB-HANDLER-HANDLERS-1: the module registers exactly twelve handlers, each claiming its
    // own annotation.
    @Test
    void theModuleRegistersExactlyOneHandlerPerVerbPerSocketAndPerGroupMarker() {
        List<String> claimed =
                HandlerLoader.load(getClass().getClassLoader()).stream()
                        .filter(handler ->
                                handler.getClass().getName().startsWith("org.kekrop.web.handler."))
                        .map(handler -> handler.handles().getName())
                        .toList();

        assertThat(claimed)
                .containsExactlyInAnyOrder(
                        org.kekrop.web.Get.class.getName(), org.kekrop.web.Post.class.getName(),
                        org.kekrop.web.Put.class.getName(), org.kekrop.web.Patch.class.getName(),
                        org.kekrop.web.Delete.class.getName(),
                                org.kekrop.web.Options.class.getName(),
                        org.kekrop.web.Head.class.getName(), org.kekrop.web.Socket.class.getName(),
                        org.kekrop.web.PathGroup.class.getName(),
                                org.kekrop.web.QueryGroup.class.getName(),
                        org.kekrop.web.HeaderGroup.class.getName(),
                                org.kekrop.web.CookieGroup.class.getName());
    }

    // Pins WEB-HANDLER-HANDLERS-1.
    @Test
    void everyServiceLoaderDiscoveredHandlerClaimsADistinctAnnotation() {
        List<Handler> handlers = HandlerLoader.load(getClass().getClassLoader());

        // Guard against a vacuously-passing empty discovery (a broken META-INF/services file would
        // silently produce zero providers, and zero providers has zero duplicates too).
        assertThat(handlers).isNotEmpty();

        Map<Class<? extends Annotation>, List<Handler>> byAnnotation =
                handlers.stream().collect(Collectors.groupingBy(Handler::handles));

        List<String> duplicateClaims =
                byAnnotation.entrySet().stream()
                        .filter(entry -> entry.getValue().size() > 1)
                        .map(entry ->
                                entry.getKey().getName()
                                        + " claimed by "
                                        + entry.getValue().stream()
                                                .map(handler -> handler.getClass().getName())
                                                .collect(Collectors.joining(", ")))
                        .toList();

        assertThat(duplicateClaims)
                .as(
                        "each Handler#handles() annotation discovered via ServiceLoader must be claimed by"
                                + " exactly one live Handler provider (the engine's own 'one annotation, one"
                                + " handler' rule) — a non-empty list here means the real plugin build would"
                                + " fail with 'Duplicate handler for annotation ...' before generation starts")
                .isEmpty();
    }
}
