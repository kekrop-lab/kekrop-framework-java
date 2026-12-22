// Pins WEB-E2E-TESTROUTE-4.
/*
 * Post-build oracle for the kekrop-web-e2e 'test-route' acceptance sandbox.
 * invoker.properties runs 'verify': process-test-classes (generate-test weaves the test-declared
 * TestRouteController into target/test-classes), maven-surefire's 'test' goal (TestRouteEndpointTest
 * starts a real KekropWeb server and asserts over real HTTP), then 'package' (the main jar - built from
 * target/classes, which never received anything from src/test/java).
 *
 * Two things must hold:
 *   1. the build is green AND surefire actually ran TestRouteEndpointTest's two test methods (a build can
 *      report BUILD SUCCESS while surefire silently found nothing to run, which would pass as green for
 *      the wrong reason - the same trap double-run's own verify.groovy is written to avoid);
 *   2. the built main jar carries no META-INF/services/org.kekrop.web.core.server.KekropWebRouteRegistrar
 *      entry and no .class file at all - the woven test route (and every class this fixture declares,
 *      which all live under src/test/java) never reaches the packaged artifact, since generate-test only
 *      ever writes into target/test-classes. The archiver's own META-INF/maven/** bookkeeping (pom.xml/
 *      pom.properties) is expected and not asserted against - this fixture has no src/main, but every
 *      ordinary jar carries that bookkeeping regardless.
 *
 * A thrown AssertionError fails the invoker build.
 */

import java.util.jar.JarFile
import java.util.jar.JarEntry

File log = new File(basedir, "build.log")
assert log.exists() : "build.log not found at ${log} - the invoker did not capture the sub-build output"
String logText = log.getText("UTF-8")
assert logText.contains("BUILD SUCCESS") :
        "The test-route build did NOT succeed. See build.log:\n" + logText

// Surefire's own summary line, e.g. "Tests run: 2, Failures: 0, Errors: 0, Skipped: 0" - never merely
// "BUILD SUCCESS" alone, which a build with zero tests actually run would also produce.
assert logText =~ /Tests run:\s*2,\s*Failures:\s*0,\s*Errors:\s*0,\s*Skipped:\s*0/ :
        "Expected surefire to report 'Tests run: 2, Failures: 0, Errors: 0, Skipped: 0' " +
        "(TestRouteEndpointTest's two test methods) - either they did not run, or one failed. " +
        "See build.log:\n" + logText

File[] jars = new File(basedir, "target").listFiles({ File f -> f.name.endsWith(".jar") } as FileFilter)
assert jars != null && jars.length == 1 :
        "Expected exactly one built jar under ${new File(basedir, "target")}, found " +
        (jars == null ? 0 : jars.length)

Set<String> jarEntries = new HashSet<>()
new JarFile(jars[0]).withCloseable { jar ->
    jar.entries().each { JarEntry entry -> if (!entry.directory) { jarEntries.add(entry.name) } }
}

assert jarEntries.find { it.startsWith("META-INF/services/") } == null :
        "The main jar carries a META-INF/services entry - the woven test route (or its registrar) leaked " +
        "into the packaged artifact. Entries: " + jarEntries

// This fixture has no src/main at all, so target/classes - and therefore the jar - should carry no
// compiled class at all (every class here lives under src/test/java, woven into target/test-classes only).
assert jarEntries.find { it.endsWith(".class") } == null :
        "The main jar carries a .class entry - test-source output leaked into the packaged artifact. " +
        "Entries: " + jarEntries

println "[kekrop-it] ASSERTION PASSED: generate-test wove the test-only @Route controller, " +
        "TestRouteEndpointTest proved the interceptor and its refusal path over real HTTP, and the main " +
        "jar carries nothing from test sources."
return true
