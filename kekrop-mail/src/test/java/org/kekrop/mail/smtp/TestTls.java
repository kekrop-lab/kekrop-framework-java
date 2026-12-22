package org.kekrop.mail.smtp;

import java.io.IOException;
import java.io.InputStream;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import org.jetbrains.annotations.NotNull;

/**
 * The TLS side of the connector tests (MAIL-CONNECTOR-15): self-signed certificates kept as PKCS12 test
 * resources serve as the test server's identity and as the only trust anchor of the connector under test.
 * The private keys protect nothing outside the tests; the store password is {@code changeit}.
 *
 * <p>How the resources were generated (JDK {@code keytool}, valid 100 years):
 * <pre>
 * keytool -genkeypair -alias smtp-test -keyalg RSA -keysize 2048 -validity 36500 \
 *   -dname "CN=127.0.0.1" -ext "san=ip:127.0.0.1,dns:localhost" -storetype PKCS12 \
 *   -keystore smtp-test-keystore.p12 -storepass changeit
 * keytool -genkeypair -alias smtp-test -keyalg RSA -keysize 2048 -validity 36500 \
 *   -dname "CN=other.example" -ext "san=dns:other.example" -storetype PKCS12 \
 *   -keystore smtp-test-keystore-other-host.p12 -storepass changeit
 * </pre>
 * The first certificate names the loopback address the tests connect to; the second names only another host,
 * so connecting to the loopback address with it must fail the host-name check.
 */
final class TestTls {

    /** The certificate that names {@code 127.0.0.1}. */
    static final String LOOPBACK = "/smtp-test-keystore.p12";

    /** The certificate that names only {@code other.example}. */
    static final String OTHER_HOST = "/smtp-test-keystore-other-host.p12";

    private static final char[] PASSWORD = "changeit".toCharArray();

    private TestTls() {}

    /** The context the server uses (certificate and key) and the client trusts (same certificate). */
    static @NotNull SSLContext context() throws IOException {
        return context(LOOPBACK);
    }

    static @NotNull SSLContext context(@NotNull String keystoreResource) throws IOException {
        try (InputStream in = TestTls.class.getResourceAsStream(keystoreResource)) {
            if (in == null) {
                throw new IOException("Missing test resource " + keystoreResource);
            }
            KeyStore store = KeyStore.getInstance("PKCS12");
            store.load(in, PASSWORD);
            KeyManagerFactory keys =
                    KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            keys.init(store, PASSWORD);
            TrustManagerFactory trust =
                    TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            trust.init(store);
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(keys.getKeyManagers(), trust.getTrustManagers(), null);
            return context;
        } catch (GeneralSecurityException e) {
            throw new IOException("The test keystore could not be loaded", e);
        }
    }
}
