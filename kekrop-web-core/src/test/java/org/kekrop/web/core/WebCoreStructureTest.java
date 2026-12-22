package org.kekrop.web.core;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Structure oracle over the compiled classes of {@code kekrop-web-core}.
 *
 * <p>Pins {@code WEB-CORE-ROUTE-10}, {@code WEB-CORE-STRUCTURE-5}, {@code WEB-CORE-PROXY-6}.
 */
@DisplayName("kekrop-web-core compiled structure")
class WebCoreStructureTest {

    private static final String JETTY = "org/eclipse/jetty/";

    private static boolean inPackage(Path classFile, String packageName) {
        String name = ClassFiles.internalNameOf(classFile);
        return name.startsWith(packageName) && name.indexOf('/', packageName.length()) < 0;
    }

    @Test
    @DisplayName(
            "the route package names only the JDK, the JetBrains annotations and KekropWebCoreException")
    void routePackageImportsNothingFromKekropWebOrJetty() {
        List<String> violations = new ArrayList<>();
        int scanned = 0;
        for (Path classFile : ClassFiles.allMainClassFiles()) {
            if (!inPackage(classFile, "org/kekrop/web/core/route/")) {
                continue;
            }
            scanned++;
            for (String type : ClassFiles.referencedTypes(classFile)) {
                boolean allowed =
                        type.startsWith("java/")
                                || type.startsWith("org/jetbrains/annotations/")
                                || type.startsWith("org/kekrop/web/core/route/")
                                || type.equals("org/kekrop/web/core/KekropWebCoreException");
                if (!allowed) {
                    violations.add(ClassFiles.internalNameOf(classFile) + " -> " + type);
                }
            }
        }

        assertThat(scanned).as("route-package classes scanned").isGreaterThan(5);
        assertThat(violations).isEmpty();
    }

    @Test
    @DisplayName(
            "no Jetty type in a method signature of a reachable class, except the documented ones")
    void jettyTypesAppearInSignaturesOnlyWhereDocumented() {
        Set<String> documented =
                Set.of(
                        "org/kekrop/web/core/server/RequestDispatchHandler",
                        "org/kekrop/web/core/server/MinimumRequestDataRateHandler",
                        "org/kekrop/web/core/server/SocketDispatchHandler",
                        "org/kekrop/web/core/server/RequestExtraction",
                        "org/kekrop/web/core/server/RequestHeadDeadline");
        Set<String> exposed = new TreeSet<>();
        for (Path classFile : ClassFiles.allMainClassFiles()) {
            String owner = ClassFiles.internalNameOf(classFile);
            boolean documentedOwner =
                    documented.stream().anyMatch(d -> owner.equals(d) || owner.startsWith(d + "$"));
            for (ClassFiles.MethodSignature method : ClassFiles.methodsOf(classFile)) {
                boolean namesJetty =
                        method.namedTypes().stream()
                                .anyMatch(type ->
                                        type.startsWith(JETTY)
                                                || type.startsWith("org/eclipse/jetty/websocket/"));
                if (!namesJetty || documentedOwner) {
                    continue;
                }
                // KekropWeb names Jetty types only in private fields, its private constructor and
                // locals;
                // any other class naming one in a non-private method is a reachable-signature leak.
                // Compiler-generated private lambda bodies are private as well.
                if (!method.isPrivate()) {
                    exposed.add(owner + "#" + method.name() + method.descriptor());
                }
            }
        }

        assertThat(exposed).isEmpty();
    }

    @Test
    @DisplayName(
            "the request, response, socket connection and socket address facades hold no Jetty type at all")
    void facadesHoldNoJettyTypeAtAll() {
        for (String simpleName :
                List.of(
                        "KekropWebRequest",
                        "KekropWebResponse",
                        "KekropSocketConnection",
                        "KekropSocketAddress")) {
            Path classFile =
                    ClassFiles.mainClassesDirectory()
                            .resolve("org/kekrop/web/core/server/" + simpleName + ".class");

            assertThat(ClassFiles.referencedTypes(classFile))
                    .as("types named by %s", simpleName)
                    .noneMatch(type -> type.startsWith("org/eclipse/jetty/"));
        }
    }

    @Test
    @DisplayName("X-Forwarded-Host is never read: no compiled class names the header")
    void xForwardedHostIsNeverRead() {
        for (Path classFile : ClassFiles.allMainClassFiles()) {
            String all =
                    String.join("\n", ClassFiles.constantPoolStrings(readBytes(classFile)))
                            .toLowerCase();

            assertThat(all)
                    .as("constants of %s", classFile.getFileName())
                    .doesNotContain("x-forwarded-host");
        }
    }

    @Test
    @DisplayName(
            "the trusted-proxy resolution takes the peer address and three header values, never a host")
    void resolverSignatureCarriesNoHost() throws NoSuchMethodException {
        var resolve =
                org.kekrop.web.core.proxy.TrustedProxyResolver.class.getMethod(
                        "resolve", String.class, String.class, String.class, String.class);

        assertThat(resolve.getParameterCount()).isEqualTo(4);
        assertThat(org.kekrop.web.core.proxy.TrustedProxyResolver.class.getMethods())
                .filteredOn(m -> m.getName().equals("resolve"))
                .hasSize(1);
    }

    private static byte[] readBytes(Path classFile) {
        try {
            return Files.readAllBytes(classFile);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
