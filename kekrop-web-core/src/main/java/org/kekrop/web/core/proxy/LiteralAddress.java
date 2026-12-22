package org.kekrop.web.core.proxy;

import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Parses an IPv4/IPv6 literal address string into its raw network-order bytes — {@code NEVER} through
 * {@link java.net.InetAddress#getByName(String)}, which falls back to a real DNS lookup for anything it
 * cannot parse as a literal: a {@code web.trusted-proxies} entry, or a forwarded-header
 * value, that turns out not to be a valid address must fail fast and locally, never trigger a network
 * call at request-handling or startup-validation time.
 *
 * <p><b>Scope.</b> Accepts ASCII characters only (WEB-CORE-PROXY-8). Supports plain dotted-quad IPv4 ({@code 203.0.113.7}, no leading
 * zeros — those are ambiguous with octal in some contexts and are rejected rather than guessed) and
 * standard colon-hex IPv6, including {@code ::} compression and an optional {@code %zone} suffix (which
 * is stripped, never validated — a zone id is only ever meaningful on the local host that produced it).
 * Does <b>not</b> support the IPv4-mapped IPv6 textual form ({@code ::ffff:192.0.2.1}) or any other
 * embedded-IPv4 shorthand; an entry needing that form is out of scope.
 *
 * <p>Not instantiable — every member is static.
 */
final class LiteralAddress {

    private LiteralAddress() {}

    /**
     * Parses {@code literal} as an IPv4 or IPv6 address literal.
     *
     * @param literal the candidate literal address, never {@code null}
     * @return the parsed address as 4 (IPv4) or 16 (IPv6) raw bytes, or {@code null} when {@code literal}
     *         is not a valid IPv4/IPv6 literal in the scope described above
     */
    static byte @Nullable [] parse(@NotNull String literal) {
        byte[] ipv4 = parseIPv4(literal);
        if (ipv4 != null) {
            return ipv4;
        }
        return parseIPv6(literal);
    }

    private static byte @Nullable [] parseIPv4(@NotNull String literal) {
        String[] octets = literal.split("\\.", -1);
        if (octets.length != 4) {
            return null;
        }
        byte[] result = new byte[4];
        for (int i = 0; i < 4; i++) {
            String octet = octets[i];
            if (octet.isEmpty() || octet.length() > 3 || !isAllDigits(octet)) {
                return null;
            }
            if (octet.length() > 1 && octet.charAt(0) == '0') {
                // No leading zeros - ambiguous with octal in some historic parsers, rejected rather
                // than
                // guessed at (the same "never a partial guess" discipline the forwarded-header
                // algorithm uses
                // for an unparseable forwarded-header value).
                return null;
            }
            int value = 0;
            for (int j = 0; j < octet.length(); j++) {
                value =
                        value * 10
                                + (octet.charAt(j)
                                        - '0'); // safe: isAllDigits admitted ASCII 0-9 only
            }
            if (value > 255) {
                return null;
            }
            result[i] = (byte) value;
        }
        return result;
    }

    private static byte @Nullable [] parseIPv6(@NotNull String literal) {
        String withoutZone = literal;
        int percent = withoutZone.indexOf('%');
        if (percent >= 0) {
            withoutZone = withoutZone.substring(0, percent);
        }
        if (!withoutZone.contains(":")) {
            return null;
        }
        int firstDoubleColon = withoutZone.indexOf("::");
        if (firstDoubleColon >= 0 && withoutZone.indexOf("::", firstDoubleColon + 1) >= 0) {
            return null; // more than one "::" is never valid
        }
        String head;
        String tail;
        boolean compressed = firstDoubleColon >= 0;
        if (compressed) {
            head = withoutZone.substring(0, firstDoubleColon);
            tail = withoutZone.substring(firstDoubleColon + 2);
        } else {
            head = withoutZone;
            tail = "";
        }
        List<String> headGroups = head.isEmpty() ? List.of() : splitGroups(head);
        List<String> tailGroups = tail.isEmpty() ? List.of() : splitGroups(tail);
        if (headGroups == null || tailGroups == null) {
            return null;
        }
        int totalGroups = headGroups.size() + tailGroups.size();
        if (!compressed && totalGroups != 8) {
            return null;
        }
        if (compressed && totalGroups >= 8) {
            return null; // "::" must stand for at least one group, or it is not really compressed
        }
        byte[] result = new byte[16];
        int index = 0;
        for (String group : headGroups) {
            int value = parseHexGroup(group);
            if (value < 0) {
                return null;
            }
            result[index++] = (byte) (value >> 8);
            result[index++] = (byte) value;
        }
        index = 16 - tailGroups.size() * 2;
        for (String group : tailGroups) {
            int value = parseHexGroup(group);
            if (value < 0) {
                return null;
            }
            result[index++] = (byte) (value >> 8);
            result[index++] = (byte) value;
        }
        return result;
    }

    /**
     * Splits a run of colon-separated hex groups, rejecting an empty group (a lone leading/trailing
     * colon, or "::" already having been handled) rather than silently ignoring it.
     */
    private static @Nullable List<String> splitGroups(@NotNull String run) {
        String[] parts = run.split(":", -1);
        List<String> groups = new ArrayList<>(parts.length);
        for (String part : parts) {
            if (part.isEmpty()) {
                return null;
            }
            groups.add(part);
        }
        return groups;
    }

    private static int parseHexGroup(@NotNull String group) {
        if (group.isEmpty() || group.length() > 4) {
            return -1;
        }
        int value = 0;
        for (int i = 0; i < group.length(); i++) {
            int digit = hexValue(group.charAt(i));
            if (digit < 0) {
                return -1; // also rejects a sign and non-ASCII digits/letters (WEB-CORE-PROXY-8)
            }
            value = value * 16 + digit;
        }
        return value;
    }

    /** ASCII-only hex digit value, or -1; never the Unicode-aware {@code Character.digit}. */
    private static int hexValue(char c) {
        if (c >= '0' && c <= '9') {
            return c - '0';
        }
        if (c >= 'a' && c <= 'f') {
            return c - 'a' + 10;
        }
        if (c >= 'A' && c <= 'F') {
            return c - 'A' + 10;
        }
        return -1;
    }

    private static boolean isAllDigits(@NotNull String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < '0' || c > '9') { // ASCII only; Character.isDigit accepts every Unicode script
                return false;
            }
        }
        return true;
    }
}
