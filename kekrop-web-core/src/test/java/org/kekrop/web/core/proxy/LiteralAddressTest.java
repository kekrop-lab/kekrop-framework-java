package org.kekrop.web.core.proxy;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.ClassFiles;

/**
 * Oracle for {@link LiteralAddress}: literal IPv4 and IPv6 text only, and never a DNS lookup.
 *
 * <p>Pins {@code WEB-CORE-PROXY-8}.
 */
@DisplayName("LiteralAddress")
class LiteralAddressTest {

    @Test
    @DisplayName(
            "IPv4 is four decimal octets of one to three digits, at most 255, with no leading zero")
    void ipv4() {
        assertThat(LiteralAddress.parse("0.0.0.0")).hasSize(4);
        assertThat(LiteralAddress.parse("255.255.255.255"))
                .containsExactly((byte) 255, (byte) 255, (byte) 255, (byte) 255);
        assertThat(LiteralAddress.parse("192.0.2.1")).containsExactly((byte) 192, 0, 2, 1);
        for (String bad :
                new String[] {
                    "01.2.3.4",
                    "1.2.3.04",
                    "1.2.3",
                    "1.2.3.4.5",
                    "256.1.1.1",
                    "1.2.3.1000",
                    "1..2.3",
                    "a.b.c.d",
                    "",
                    "1.2.3.-4",
                    "1.2.3.4 "
                }) {
            assertThat(LiteralAddress.parse(bad)).as("parse(%s)", bad).isNull();
        }
    }

    @Test
    @DisplayName(
            "IPv6 is groups of one to four hex digits with at most one :: standing for at least one group")
    void ipv6() {
        assertThat(LiteralAddress.parse("::")).hasSize(16);
        assertThat(LiteralAddress.parse("::1")).hasSize(16);
        assertThat(LiteralAddress.parse("2001:db8::1")).hasSize(16);
        assertThat(LiteralAddress.parse("1:2:3:4:5:6:7:8")).hasSize(16);
        assertThat(LiteralAddress.parse("1:2:3:4:5:6:7::")).hasSize(16);
        for (String bad :
                new String[] {
                    ":::",
                    "1::2::3",
                    "12345::",
                    "1:2:3:4:5:6:7:8:9",
                    "1:2:3:4:5:6:7:8::",
                    "1:2:3:4:5:6:7::8",
                    "g::1",
                    "1:2",
                    ":1:2:3:4:5:6:7"
                }) {
            assertThat(LiteralAddress.parse(bad)).as("parse(%s)", bad).isNull();
        }
    }

    @Test
    @DisplayName("a %zone suffix is ignored")
    void zoneSuffix() {
        assertThat(LiteralAddress.parse("fe80::1%eth0")).isEqualTo(LiteralAddress.parse("fe80::1"));
    }

    @Test
    @DisplayName(
            "non-ASCII digits, signs and fullwidth letters are not part of a literal (WEB-CORE-PROXY-8)")
    void rejectsNonAsciiAndSigns() {
        for (String bad :
                new String[] {
                    "١٢٧.0.0.1", "１２７.0.0.1", "127.0.0.１", "::+1", "::-0", "::ＦＦ", "::ａ", "::١"
                }) {
            assertThat(LiteralAddress.parse(bad)).as("parse(%s)", bad).isNull();
        }
    }

    @Test
    @DisplayName("ASCII literals still parse (WEB-CORE-PROXY-8)")
    void asciiLiteralsUnchanged() {
        assertThat(LiteralAddress.parse("127.0.0.1")).containsExactly(127, 0, 0, 1);
        assertThat(LiteralAddress.parse("::1")).hasSize(16).endsWith((byte) 1);
        assertThat(LiteralAddress.parse("2001:DB8::1"))
                .isEqualTo(LiteralAddress.parse("2001:db8::1"))
                .isNotNull();
        assertThat(LiteralAddress.parse("fe80::1%eth0")).isNotNull();
    }

    @Test
    @DisplayName("the IPv4-mapped textual form is not supported")
    void ipv4MappedIsUnparseable() {
        assertThat(LiteralAddress.parse("::ffff:192.0.2.1")).isNull();
    }

    @Test
    @DisplayName("the class never references InetAddress, so no DNS lookup can happen")
    void neverTouchesInetAddress() {
        assertThat(ClassFiles.referencedTypes(ClassFiles.bytesOf(LiteralAddress.class)))
                .noneMatch(type -> type.startsWith("java/net/"));
    }
}
