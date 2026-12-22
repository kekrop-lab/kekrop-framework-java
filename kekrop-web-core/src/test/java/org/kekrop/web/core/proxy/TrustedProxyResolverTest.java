package org.kekrop.web.core.proxy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.KekropWebCoreException;

/**
 * Oracle for {@link TrustedProxyResolver} ({@code WEB-CORE-PROXY-3}) — the trusted-peer
 * check itself, and the full resolution
 * algorithm.
 *
 * <p>Pins {@code WEB-CORE-PROXY-1}, {@code WEB-CORE-PROXY-4}, {@code WEB-CORE-PROXY-5}, {@code WEB-CORE-PROXY-9}.
 */
class TrustedProxyResolverTest {

    @Test
    void rejectsAnEntryThatIsNotAValidAddressOrCidr() {
        assertThatThrownBy(() -> new TrustedProxyResolver(List.of("not-an-address")))
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("not-an-address");
    }

    @Test
    void rejectsACidrPrefixOutOfRangeForTheAddressFamily() {
        assertThatThrownBy(() -> new TrustedProxyResolver(List.of("192.0.2.0/33")))
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("192.0.2.0/33");
        assertThatThrownBy(() -> new TrustedProxyResolver(List.of("2001:db8::/129")))
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("2001:db8::/129");
    }

    @Test
    void acceptsPlainIpv4AndIpv6AddressesAndCidrRanges() {
        TrustedProxyResolver resolver =
                new TrustedProxyResolver(
                        List.of("203.0.113.7", "192.0.2.0/24", "2001:db8::1", "2001:db8::/32"));

        assertThat(resolver.isTrusted("203.0.113.7")).isTrue();
        assertThat(resolver.isTrusted("192.0.2.42")).isTrue();
        assertThat(resolver.isTrusted("2001:db8::1")).isTrue();
        assertThat(resolver.isTrusted("2001:db8:abcd::9")).isTrue();
    }

    @Test
    void isTrustedRejectsAnAddressOutsideEveryConfiguredRange() {
        TrustedProxyResolver resolver = new TrustedProxyResolver(List.of("192.0.2.0/24"));

        assertThat(resolver.isTrusted("198.51.100.1")).isFalse();
    }

    @Test
    void isTrustedNeverMatchesAcrossAddressFamilies() {
        TrustedProxyResolver resolver = new TrustedProxyResolver(List.of("0.0.0.0/0"));

        assertThat(resolver.isTrusted("2001:db8::1")).isFalse();
    }

    @Test
    void isTrustedIsFalseForAnUnparseableAddress() {
        TrustedProxyResolver resolver = new TrustedProxyResolver(List.of("0.0.0.0/0"));

        assertThat(resolver.isTrusted("not-an-address")).isFalse();
    }

    @Test
    void anUntrustedPeerHasEveryForwardingHeaderIgnoredEntirely() {
        TrustedProxyResolver resolver = new TrustedProxyResolver(List.of("192.0.2.1"));

        TrustedProxyResolver.Resolution resolution =
                resolver.resolve("203.0.113.9", null, "198.51.100.1", "https");

        assertThat(resolution.address()).isEqualTo("203.0.113.9");
        assertThat(resolution.scheme()).isNull();
    }

    @Test
    void aTrustedPeerWithASpoofedLeftmostValueYieldsTheRightmostUntrustedAddressXForwardedFor() {
        TrustedProxyResolver resolver = new TrustedProxyResolver(List.of("192.0.2.1"));

        // A malicious client could put anything as the leftmost value; only the rightmost,
        // untrusted
        // hop - the one actually observed by our own trusted proxy - is honoured.
        TrustedProxyResolver.Resolution resolution =
                resolver.resolve("192.0.2.1", null, "10.0.0.99, 198.51.100.42", null);

        assertThat(resolution.address()).isEqualTo("198.51.100.42");
    }

    @Test
    void multipleTrustedHopsAreSkippedXForwardedFor() {
        TrustedProxyResolver resolver = new TrustedProxyResolver(List.of("192.0.2.1", "192.0.2.2"));

        TrustedProxyResolver.Resolution resolution =
                resolver.resolve("192.0.2.2", null, "198.51.100.42, 192.0.2.1, 192.0.2.2", null);

        assertThat(resolution.address()).isEqualTo("198.51.100.42");
    }

    @Test
    void allTrustedHopsFallBackToTheLeftmostValue() {
        TrustedProxyResolver resolver = new TrustedProxyResolver(List.of("192.0.2.1", "192.0.2.2"));

        TrustedProxyResolver.Resolution resolution =
                resolver.resolve("192.0.2.2", null, "192.0.2.1, 192.0.2.2", null);

        assertThat(resolution.address()).isEqualTo("192.0.2.1");
    }

    @Test
    void forwardedIsPreferredOverXForwardedForWhenBothArePresent() {
        TrustedProxyResolver resolver = new TrustedProxyResolver(List.of("192.0.2.1"));

        TrustedProxyResolver.Resolution resolution =
                resolver.resolve("192.0.2.1", "for=198.51.100.7", "198.51.100.200", null);

        assertThat(resolution.address()).isEqualTo("198.51.100.7");
    }

    @Test
    void forwardedHandlesIpv6AndQuotedForms() {
        TrustedProxyResolver resolver = new TrustedProxyResolver(List.of("192.0.2.1"));

        TrustedProxyResolver.Resolution resolution =
                resolver.resolve(
                        "192.0.2.1", "for=\"[2001:db8:cafe::17]\";proto=https", null, null);

        assertThat(resolution.address()).isEqualTo("2001:db8:cafe::17");
        assertThat(resolution.scheme()).isEqualTo("https");
    }

    @Test
    void forwardedWalksMultipleHopsRightToLeftSkippingTrusted() {
        TrustedProxyResolver resolver = new TrustedProxyResolver(List.of("192.0.2.1", "192.0.2.2"));

        TrustedProxyResolver.Resolution resolution =
                resolver.resolve(
                        "192.0.2.2", "for=198.51.100.7, for=192.0.2.1, for=192.0.2.2", null, null);

        assertThat(resolution.address()).isEqualTo("198.51.100.7");
    }

    @Test
    void aGarbageForwardedHeaderFallsBackToTheSocketPeer() {
        TrustedProxyResolver resolver = new TrustedProxyResolver(List.of("192.0.2.1"));

        TrustedProxyResolver.Resolution resolution =
                resolver.resolve("192.0.2.1", "this is not RFC 7239 at all", null, null);

        assertThat(resolution.address()).isEqualTo("192.0.2.1");
        assertThat(resolution.scheme()).isNull();
    }

    @Test
    void aGarbageXForwardedForHeaderFallsBackToTheSocketPeer() {
        TrustedProxyResolver resolver = new TrustedProxyResolver(List.of("192.0.2.1"));

        TrustedProxyResolver.Resolution resolution =
                resolver.resolve("192.0.2.1", null, "198.51.100.7, garbage", null);

        assertThat(resolution.address()).isEqualTo("192.0.2.1");
    }

    @Test
    void protoIsHonouredOnlyFromATrustedPeerXForwardedProto() {
        TrustedProxyResolver trusted = new TrustedProxyResolver(List.of("192.0.2.1"));
        TrustedProxyResolver untrusted = new TrustedProxyResolver(List.of("192.0.2.9"));

        assertThat(trusted.resolve("192.0.2.1", null, "198.51.100.7", "https").scheme())
                .isEqualTo("https");
        assertThat(untrusted.resolve("192.0.2.1", null, "198.51.100.7", "https").scheme()).isNull();
    }

    @Test
    void protoIsIgnoredWhenForwardedIsAbsentAndXForwardedForCarriesNoProto() {
        TrustedProxyResolver resolver = new TrustedProxyResolver(List.of("192.0.2.1"));

        TrustedProxyResolver.Resolution resolution =
                resolver.resolve("192.0.2.1", null, "198.51.100.7", null);

        assertThat(resolution.scheme()).isNull();
    }

    @Test
    void aBareXForwardedProtoFromATrustedPeerIsHonouredWithNoAddressForwardingHeaderAtAll() {
        TrustedProxyResolver resolver = new TrustedProxyResolver(List.of("192.0.2.1"));

        TrustedProxyResolver.Resolution resolution =
                resolver.resolve("192.0.2.1", null, null, "https");

        assertThat(resolution.address()).isEqualTo("192.0.2.1");
        assertThat(resolution.scheme()).isEqualTo("https");
    }

    @Test
    void aBareXForwardedProtoFromAnUntrustedPeerIsIgnored() {
        TrustedProxyResolver resolver = new TrustedProxyResolver(List.of("192.0.2.9"));

        TrustedProxyResolver.Resolution resolution =
                resolver.resolve("192.0.2.1", null, null, "https");

        assertThat(resolution.address()).isEqualTo("192.0.2.1");
        assertThat(resolution.scheme()).isNull();
    }

    @Test
    void aBareForwardedProtoFromATrustedPeerIsHonouredWithNoForAtAll() {
        TrustedProxyResolver resolver = new TrustedProxyResolver(List.of("192.0.2.1"));

        TrustedProxyResolver.Resolution resolution =
                resolver.resolve("192.0.2.1", "proto=https", null, null);

        assertThat(resolution.address()).isEqualTo("192.0.2.1");
        assertThat(resolution.scheme()).isEqualTo("https");
    }

    @Test
    void aBareForwardedProtoFromAnUntrustedPeerIsIgnored() {
        TrustedProxyResolver resolver = new TrustedProxyResolver(List.of("192.0.2.9"));

        TrustedProxyResolver.Resolution resolution =
                resolver.resolve("192.0.2.1", "proto=https", null, null);

        assertThat(resolution.address()).isEqualTo("192.0.2.1");
        assertThat(resolution.scheme()).isNull();
    }

    @Test
    void anEmptyTrustedListTrustsNothingAndIgnoresEveryForwardingHeader() {
        TrustedProxyResolver resolver = new TrustedProxyResolver(List.of());

        TrustedProxyResolver.Resolution resolution =
                resolver.resolve(
                        "203.0.113.9", "for=198.51.100.1;proto=https", "198.51.100.2", "https");

        assertThat(resolver.isTrusted("203.0.113.9")).isFalse();
        assertThat(resolution.address()).isEqualTo("203.0.113.9");
        assertThat(resolution.scheme()).isNull();
    }

    @Test
    void theSchemeComesFromTheLastForwardedElementAndXForwardedProtoIsThenNotRead() {
        TrustedProxyResolver resolver = new TrustedProxyResolver(List.of("192.0.2.1"));

        TrustedProxyResolver.Resolution resolution =
                resolver.resolve(
                        "192.0.2.1",
                        "for=198.51.100.7;proto=http, for=198.51.100.8;proto=https",
                        null,
                        "ftp");

        assertThat(resolution.scheme()).isEqualTo("https");
        assertThat(resolution.address()).isEqualTo("198.51.100.8");
    }

    @Test
    void withoutForwardedTheSchemeIsTheLastCommaSeparatedXForwardedProtoValue() {
        TrustedProxyResolver resolver = new TrustedProxyResolver(List.of("192.0.2.1"));

        assertThat(resolver.resolve("192.0.2.1", null, "198.51.100.7", "http, https").scheme())
                .isEqualTo("https");
        assertThat(resolver.resolve("192.0.2.1", null, null, "http, https").scheme())
                .isEqualTo("https");
    }

    @Test
    void whenForwardedIsPresentWithoutProtoXForwardedProtoIsNotConsulted() {
        TrustedProxyResolver resolver = new TrustedProxyResolver(List.of("192.0.2.1"));

        TrustedProxyResolver.Resolution resolution =
                resolver.resolve("192.0.2.1", "for=198.51.100.7", null, "https");

        assertThat(resolution.scheme()).isNull();
        assertThat(resolution.address()).isEqualTo("198.51.100.7");
    }

    @Test
    void aMalformedChosenAddressHeaderYieldsNoSchemeEvenWhenXForwardedProtoIsPresent() {
        TrustedProxyResolver resolver = new TrustedProxyResolver(List.of("192.0.2.1"));

        TrustedProxyResolver.Resolution resolution =
                resolver.resolve("192.0.2.1", null, "garbage", "https");

        assertThat(resolution.scheme()).isNull();
        assertThat(resolution.address()).isEqualTo("192.0.2.1");
    }

    @Test
    void forwardedParameterNamesAreCaseInsensitive() {
        TrustedProxyResolver resolver = new TrustedProxyResolver(List.of("192.0.2.1"));

        TrustedProxyResolver.Resolution resolution =
                resolver.resolve("192.0.2.1", "FOR=198.51.100.7;PROTO=https", null, null);

        assertThat(resolution.address()).isEqualTo("198.51.100.7");
        assertThat(resolution.scheme()).isEqualTo("https");
    }

    @Test
    void forwardedNodeIdentifiersMayCarryAPortInBracketedAndBareForms() {
        TrustedProxyResolver resolver = new TrustedProxyResolver(List.of("192.0.2.1"));

        assertThat(resolver.resolve("192.0.2.1", "for=198.51.100.7:4711", null, null).address())
                .isEqualTo("198.51.100.7");
        assertThat(
                        resolver.resolve("192.0.2.1", "for=\"[2001:db8::1]:4711\"", null, null)
                                .address())
                .isEqualTo("2001:db8::1");
    }

    @Test
    void ifSomeForwardedElementsLackForThePeerAddressIsUsedWholesale() {
        TrustedProxyResolver resolver = new TrustedProxyResolver(List.of("192.0.2.1"));

        TrustedProxyResolver.Resolution resolution =
                resolver.resolve("192.0.2.1", "for=198.51.100.7, proto=https", null, null);

        assertThat(resolution.address()).isEqualTo("192.0.2.1");
    }

    @Test
    void aSingleAddressEntryIsAFullPrefixRange() {
        TrustedProxyResolver resolver =
                new TrustedProxyResolver(List.of("203.0.113.7", "2001:db8::1"));

        assertThat(resolver.isTrusted("203.0.113.7")).isTrue();
        assertThat(resolver.isTrusted("203.0.113.8")).isFalse();
        assertThat(resolver.isTrusted("2001:db8::1")).isTrue();
        assertThat(resolver.isTrusted("2001:db8::2")).isFalse();
    }

    @Test
    void aRangeMatchesOnTheLeadingPrefixBitsEvenOffAByteBoundary() {
        TrustedProxyResolver ipv4 = new TrustedProxyResolver(List.of("192.0.2.128/25"));
        TrustedProxyResolver ipv6 = new TrustedProxyResolver(List.of("2001:db8::/33"));

        assertThat(ipv4.isTrusted("192.0.2.128")).isTrue();
        assertThat(ipv4.isTrusted("192.0.2.200")).isTrue();
        assertThat(ipv4.isTrusted("192.0.2.127")).isFalse();
        assertThat(ipv4.isTrusted("192.0.2.100")).isFalse();
        assertThat(ipv6.isTrusted("2001:db8:7fff::1")).isTrue();
        assertThat(ipv6.isTrusted("2001:db8:8000::1")).isFalse();
    }
}
