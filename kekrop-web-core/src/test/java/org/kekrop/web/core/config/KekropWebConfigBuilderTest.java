package org.kekrop.web.core.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.KekropWebCoreException;

/**
 * Oracle for {@link KekropWebConfig#builder()}.
 *
 * <p>Pins {@code WEB-CORE-CONFIG-16}, {@code WEB-CORE-CONFIG-17}, {@code WEB-CORE-CONFIG-18}; the validation it delegates to is
 * {@code WEB-CORE-CONFIG-4}, {@code WEB-CORE-CONFIG-5}, {@code WEB-CORE-CONFIG-6}, the copy semantics
 * {@code WEB-CORE-CONFIG-7}, the defaults {@code WEB-CORE-CONFIG-2}.
 */
@DisplayName("KekropWebConfig.builder()")
class KekropWebConfigBuilderTest {

    /** One record component: its documented default and a valid, different value. */
    private record Member(@NotNull Object defaultValue, @NotNull Object changedValue) {}

    /** Every record component by name. A new component must be added here, which the coverage test enforces. */
    private static @NotNull Map<String, Member> members() {
        Map<String, Member> members = new LinkedHashMap<>();
        members.put("port", new Member(KekropWebConfig.DEFAULT_PORT, 9090));
        members.put(
                "maxUploadSizePerFileBytes",
                new Member(KekropWebConfig.DEFAULT_MAX_UPLOAD_SIZE_PER_FILE_BYTES, 2048L));
        members.put(
                "maxUploadSizePerRequestBytes",
                new Member(
                        KekropWebConfig.DEFAULT_MAX_UPLOAD_SIZE_PER_REQUEST_BYTES,
                        20L * 1024 * 1024));
        members.put(
                "corsAllowedOrigins",
                new Member(
                        KekropWebConfig.DEFAULT_CORS_ALLOWED_ORIGINS,
                        List.of("https://a.example")));
        members.put(
                "corsExposedHeaders",
                new Member(
                        KekropWebConfig.DEFAULT_CORS_EXPOSED_HEADERS,
                        List.of("ETag", "Retry-After")));
        members.put(
                "corsAllowCredentials",
                new Member(KekropWebConfig.DEFAULT_CORS_ALLOW_CREDENTIALS, true));
        members.put(
                "corsMaxAgeSeconds", new Member(KekropWebConfig.DEFAULT_CORS_MAX_AGE_SECONDS, 60));
        members.put(
                "corsAllowWildcardWithCredentials",
                new Member(KekropWebConfig.DEFAULT_CORS_ALLOW_WILDCARD_WITH_CREDENTIALS, true));
        members.put(
                "secureCookiesRelaxed",
                new Member(KekropWebConfig.DEFAULT_SECURE_COOKIES_RELAXED, true));
        members.put(
                "accessLogEnabled", new Member(KekropWebConfig.DEFAULT_ACCESS_LOG_ENABLED, false));
        members.put(
                "accessLogLevel",
                new Member(
                        KekropWebConfig.DEFAULT_ACCESS_LOG_LEVEL,
                        KekropWebConfig.AccessLogLevel.DETAILED));
        members.put(
                "apiDocumentServedOverHttp",
                new Member(KekropWebConfig.DEFAULT_API_DOCUMENT_SERVED_OVER_HTTP, true));
        members.put(
                "apiDocumentTitle",
                new Member(KekropWebConfig.DEFAULT_API_DOCUMENT_TITLE, "Orders API"));
        members.put(
                "apiDocumentVersion",
                new Member(KekropWebConfig.DEFAULT_API_DOCUMENT_VERSION, "2.0"));
        members.put(
                "maxBodySizeBytes", new Member(KekropWebConfig.DEFAULT_MAX_BODY_SIZE_BYTES, 2048L));
        members.put("minThreads", new Member(KekropWebConfig.DEFAULT_MIN_THREADS, 4));
        members.put("maxThreads", new Member(KekropWebConfig.DEFAULT_MAX_THREADS, 400));
        members.put(
                "idleTimeoutSeconds", new Member(KekropWebConfig.DEFAULT_IDLE_TIMEOUT_SECONDS, 60));
        members.put(
                "maxHeaderSizeBytes",
                new Member(KekropWebConfig.DEFAULT_MAX_HEADER_SIZE_BYTES, 16384));
        members.put("maxConnections", new Member(KekropWebConfig.DEFAULT_MAX_CONNECTIONS, 500));
        members.put(
                "minRequestDataRateBytesPerSecond",
                new Member(KekropWebConfig.DEFAULT_MIN_REQUEST_DATA_RATE_BYTES_PER_SECOND, 2048L));
        members.put("pageSizeMax", new Member(KekropWebConfig.DEFAULT_PAGE_SIZE_MAX, 200));
        members.put(
                "trustedProxies",
                new Member(KekropWebConfig.DEFAULT_TRUSTED_PROXIES, List.of("10.0.0.0/8")));
        return members;
    }

    private static @NotNull Object read(
            @NotNull KekropWebConfig config, @NotNull RecordComponent component) {
        try {
            return component.getAccessor().invoke(config);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static @NotNull KekropWebConfig.Builder set(
            @NotNull KekropWebConfig.Builder builder,
            @NotNull RecordComponent component,
            @NotNull Object value) {
        try {
            Method setter =
                    KekropWebConfig.Builder.class.getMethod(
                            component.getName(), component.getType());
            assertThat(setter.getReturnType())
                    .as("return type of %s", setter)
                    .isEqualTo(KekropWebConfig.Builder.class);
            return (KekropWebConfig.Builder) setter.invoke(builder, value);
        } catch (NoSuchMethodException | IllegalAccessException e) {
            throw new AssertionError(
                    "no setter named like the component " + component.getName(), e);
        } catch (InvocationTargetException e) {
            throw new AssertionError(e.getCause());
        }
    }

    @Test
    @DisplayName(
            "the table here names exactly the record components, so a new component cannot go untested")
    void tableCoversEveryRecordComponent() {
        List<String> components = new ArrayList<>();
        for (RecordComponent component : KekropWebConfig.class.getRecordComponents()) {
            components.add(component.getName());
        }

        assertThat(members().keySet()).containsExactlyInAnyOrderElementsOf(components);
    }

    @Test
    @DisplayName("builder().build() carries the documented default of every member")
    void emptyBuilderYieldsAllDefaults() {
        KekropWebConfig config = KekropWebConfig.builder().build();

        for (RecordComponent component : KekropWebConfig.class.getRecordComponents()) {
            assertThat(read(config, component))
                    .as(component.getName())
                    .isEqualTo(members().get(component.getName()).defaultValue());
        }
    }

    @Test
    @DisplayName("builder() returns a new builder on every call")
    void builderReturnsAFreshBuilder() {
        KekropWebConfig.Builder first = KekropWebConfig.builder();
        KekropWebConfig.Builder second = KekropWebConfig.builder();

        first.port(1234);

        assertThat(second).isNotSameAs(first);
        assertThat(second.build().port()).isEqualTo(KekropWebConfig.DEFAULT_PORT);
    }

    @Test
    @DisplayName("each setter changes only its own member; every other member keeps its default")
    void aSingleSetterChangesOnlyThatMember() {
        Map<String, Member> members = members();
        for (RecordComponent changed : KekropWebConfig.class.getRecordComponents()) {
            KekropWebConfig config =
                    set(
                                    KekropWebConfig.builder(),
                                    changed,
                                    members.get(changed.getName()).changedValue())
                            .build();

            for (RecordComponent other : KekropWebConfig.class.getRecordComponents()) {
                Member member = members.get(other.getName());
                Object expected =
                        other.getName().equals(changed.getName())
                                ? member.changedValue()
                                : member.defaultValue();
                assertThat(read(config, other))
                        .as("%s after setting only %s", other.getName(), changed.getName())
                        .isEqualTo(expected);
            }
        }
    }

    @Test
    @DisplayName("setters chain, and the last value set for a member wins")
    void settersChainAndLastValueWins() {
        KekropWebConfig config =
                KekropWebConfig.builder().port(1).port(2).accessLogEnabled(false).build();

        assertThat(config.port()).isEqualTo(2);
        assertThat(config.accessLogEnabled()).isFalse();
    }

    @Test
    @DisplayName(
            "an invalid value set through the builder is rejected by build() with the constructor's exception")
    void invalidPortIsRejectedWithTheConstructorsException() {
        KekropWebConfig.Builder builder = KekropWebConfig.builder().port(70000);

        assertThatThrownBy(builder::build)
                .isExactlyInstanceOf(KekropWebCoreException.class)
                .hasMessage(
                        "KekropWebConfig.port must be 0 (any free port) or in range 1..65535, got 70000.");
    }

    @Test
    @DisplayName(
            "a rule across two members is enforced at build(): minThreads above the default maxThreads")
    void crossMemberRuleIsEnforced() {
        KekropWebConfig.Builder builder =
                KekropWebConfig.builder().minThreads(KekropWebConfig.DEFAULT_MAX_THREADS + 1);

        assertThatThrownBy(builder::build)
                .isExactlyInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("minThreads");
    }

    @Test
    @DisplayName(
            "a blank title, an unparsable trusted proxy and a too-small page maximum are rejected at build()")
    void otherInvalidValuesAreRejected() {
        assertThatThrownBy(() -> KekropWebConfig.builder().apiDocumentTitle(" ").build())
                .isExactlyInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("apiDocumentTitle");
        assertThatThrownBy(() ->
                        KekropWebConfig.builder().trustedProxies(List.of("not-an-address")).build())
                .isExactlyInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("not-an-address");
        assertThatThrownBy(() ->
                        KekropWebConfig.builder()
                                .pageSizeMax(KekropWebConfig.MIN_PAGE_SIZE_MAX - 1)
                                .build())
                .isExactlyInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("pageSizeMax");
    }

    @Test
    @DisplayName(
            "a CORS origin list set through the builder is copied: later mutation of the source changes nothing")
    void corsOriginsSetterCopiesItsArgument() {
        List<String> source = new ArrayList<>(List.of("https://a.example"));
        KekropWebConfig.Builder builder = KekropWebConfig.builder().corsAllowedOrigins(source);
        KekropWebConfig before = builder.build();

        source.add("https://b.example");
        KekropWebConfig after = builder.build();

        assertThat(before.corsAllowedOrigins()).containsExactly("https://a.example");
        assertThat(after.corsAllowedOrigins()).containsExactly("https://a.example");
        assertThatThrownBy(() -> after.corsAllowedOrigins().add("https://c.example"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName(
            "a trusted-proxy list set through the builder is copied: later mutation of the source changes nothing")
    void trustedProxiesSetterCopiesItsArgument() {
        List<String> source = new ArrayList<>(List.of("203.0.113.7"));
        KekropWebConfig.Builder builder = KekropWebConfig.builder().trustedProxies(source);
        KekropWebConfig before = builder.build();

        source.add("198.51.100.1");
        KekropWebConfig after = builder.build();

        assertThat(before.trustedProxies()).containsExactly("203.0.113.7");
        assertThat(after.trustedProxies()).containsExactly("203.0.113.7");
        assertThatThrownBy(() -> after.trustedProxies().add("192.0.2.1"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName(
            "two build() calls give independent, equal configs; a change to the builder after the first does not reach it")
    void buildCallsAreIndependent() {
        KekropWebConfig.Builder builder = KekropWebConfig.builder().port(8081);

        KekropWebConfig first = builder.build();
        KekropWebConfig second = builder.build();
        builder.port(8082).corsMaxAgeSeconds(5);
        KekropWebConfig third = builder.build();

        assertThat(second).isNotSameAs(first).isEqualTo(first);
        assertThat(first.port()).isEqualTo(8081);
        assertThat(first.corsMaxAgeSeconds())
                .isEqualTo(KekropWebConfig.DEFAULT_CORS_MAX_AGE_SECONDS);
        assertThat(third.port()).isEqualTo(8082);
        assertThat(third.corsMaxAgeSeconds()).isEqualTo(5);
    }

    @Test
    @DisplayName("the canonical constructor stays public and not deprecated (WEB-CORE-CONFIG-17)")
    void canonicalConstructorStaysPublic() {
        var constructors = KekropWebConfig.class.getDeclaredConstructors();

        assertThat(constructors).hasSize(1);
        assertThat(Modifier.isPublic(constructors[0].getModifiers())).isTrue();
        assertThat(constructors[0].isAnnotationPresent(Deprecated.class)).isFalse();
    }
}
