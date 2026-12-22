package org.kekrop.web.core.proxy;

import org.jetbrains.annotations.NotNull;

/**
 * One parsed {@code web.trusted-proxies} entry: a single IPv4/IPv6 address, or a CIDR range over
 * one — an address with no {@code /prefix} is treated as a {@code /32} (IPv4) or {@code /128}
 * (IPv6) range of exactly one address, so {@link #contains(byte[])} needs no separate single-address
 * code path.
 */
final class ProxyRange {

    private final byte @NotNull [] network;
    private final int prefixLength;

    private ProxyRange(byte @NotNull [] network, int prefixLength) {
        this.network = network;
        this.prefixLength = prefixLength;
    }

    /**
     * Parses one trusted-proxy entry into a range.
     *
     * @param entry one raw {@code web.trusted-proxies} entry, already trimmed, never {@code null}
     * @return the parsed range, never {@code null}
     * @throws IllegalArgumentException if {@code entry} is not a valid IPv4/IPv6 literal, optionally
     *                                   followed by {@code /} and a prefix length within that address
     *                                   family's own bit width
     */
    static @NotNull ProxyRange parse(@NotNull String entry) {
        int slash = entry.indexOf('/');
        String addressPart = slash >= 0 ? entry.substring(0, slash) : entry;
        byte[] address = LiteralAddress.parse(addressPart);
        if (address == null) {
            throw new IllegalArgumentException("not a valid IPv4/IPv6 address");
        }
        int maxPrefix = address.length * 8;
        int prefixLength = maxPrefix;
        if (slash >= 0) {
            String prefixPart = entry.substring(slash + 1);
            try {
                prefixLength = Integer.parseInt(prefixPart);
            } catch (NumberFormatException notANumber) {
                throw new IllegalArgumentException("CIDR prefix length is not an integer");
            }
            if (prefixLength < 0 || prefixLength > maxPrefix) {
                throw new IllegalArgumentException(
                        "CIDR prefix length must be between 0 and "
                                + maxPrefix
                                + " for this address family");
            }
        }
        return new ProxyRange(address, prefixLength);
    }

    /**
     * Tells whether {@code candidate} lies inside this range.
     *
     * @param candidate a parsed address (4 or 16 raw bytes), never {@code null}
     * @return {@code true} when {@code candidate} falls inside this range — always {@code false} for an
     *         address family mismatch (an IPv4 candidate against an IPv6 range, or vice versa)
     */
    boolean contains(byte @NotNull [] candidate) {
        if (candidate.length != network.length) {
            return false;
        }
        int fullBytes = prefixLength / 8;
        int remainingBits = prefixLength % 8;
        for (int i = 0; i < fullBytes; i++) {
            if (candidate[i] != network[i]) {
                return false;
            }
        }
        if (remainingBits > 0) {
            int mask = (0xFF << (8 - remainingBits)) & 0xFF;
            return (candidate[fullBytes] & mask) == (network[fullBytes] & mask);
        }
        return true;
    }
}
