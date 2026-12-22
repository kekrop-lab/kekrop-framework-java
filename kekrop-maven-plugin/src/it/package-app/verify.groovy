/*
 * Pins MAVEN-PLUGIN-PACKAGING-6, MAVEN-PLUGIN-PACKAGING-8, MAVEN-PLUGIN-PACKAGING-9.
 *
 * Post-build oracle for the Task #557 (Issue #555) package-app acceptance sandbox.
 *
 * invoker.properties runs 'package' TWICE, with no intervening 'clean' - proving the goal's idempotent
 * re-run (it owns target/app/ and clears it before writing). This script inspects only the FINAL state,
 * after both passes, so an exact match against the expected file/manifest content also proves the
 * second pass reproduced the identical tree rather than accumulating or drifting from the first.
 *
 * Assertions:
 *   1. app/target/app/<finalName>.jar exists; its manifest carries the configured Main-Class and a
 *      Class-Path naming exactly the lib/ entries actually present (encoded, space-separated, wrapped
 *      transparently by java.util.jar.Manifest - never hand-wrapped).
 *   2. app/target/app/lib/ holds exactly the four fixed-name dependencies (lib-a/lib-b, and the two
 *      dup-a/dup-b naming-collision fixtures) plus the kekrop-api, kekrop-lifecycle and kekrop-logger jars, matched by name PATTERN
 *      (the framework's own version changes across releases, so it is never hardcoded here) - and NONE
 *      of the three excluded-scope fixtures (QA, Task #557: provided/test/system, named explicitly by
 *      the design as never copied).
 *   3. app/target/<finalName>.jar - the project's OWN main artifact, built by maven-jar-plugin - is
 *      untouched: its own manifest carries no Class-Path, proving 'install'/'deploy' of a consumer would
 *      see this artifact completely unchanged.
 *   4. 'java -jar target/app/<finalName>.jar', run with the working directory set to target/app (so a
 *      consumer's own 'cd target/app && java -jar <name>.jar' recipe is exactly what this proves), exits
 *      0 and prints every expected discovered line: both KekropModule ids (lib-a, lib-b), both config-key
 *      descriptor keys (liba.greeting, libb.token), and both naming-collision markers (dupgroupone,
 *      dupgrouptwo) - proving every 'lib/' jar the goal wrote is genuinely on the runtime classpath, not
 *      merely present on disk.
 */

import java.util.jar.Attributes
import java.util.jar.JarFile

File appDir = new File(basedir, "app")
File appTarget = new File(appDir, "target")
File appOutputDir = new File(appTarget, "app")
String finalName = "package-app-app-1.0-SNAPSHOT"

File mainJar = new File(appTarget, finalName + ".jar")
assert mainJar.exists() :
        "The project's own main artifact was not found at ${mainJar} - maven-jar-plugin did not run"

File packagedJar = new File(appOutputDir, finalName + ".jar")
assert packagedJar.exists() : "package-app did not write ${packagedJar}"

File libDir = new File(appOutputDir, "lib")
assert libDir.isDirectory() : "package-app did not write a 'lib' directory at ${libDir}"

// --- (2) lib/ file set -----------------------------------------------------------------------------

List<String> libNames = libDir.list().toList().sort()
List<String> fixedExpected = [
        "org.kekrop.it-package-app-lib-a-1.0-SNAPSHOT.jar",
        "org.kekrop.it-package-app-lib-b-1.0-SNAPSHOT.jar",
        "org.kekrop.it.dupgroupone-package-app-shared-1.0-SNAPSHOT.jar",
        "org.kekrop.it.dupgrouptwo-package-app-shared-1.0-SNAPSHOT.jar",
]
assert fixedExpected.every { libNames.contains(it) } :
        "lib/ is missing one of the expected fixed-name dependencies. Expected (at least): ${fixedExpected}, " +
        "found: ${libNames}"

List<String> remaining = libNames.findAll { !fixedExpected.contains(it) }
assert remaining.size() == 3 :
        "lib/ does not carry exactly three extra files (the kekrop-api, kekrop-lifecycle and kekrop-logger " +
        "jars: lifecycle brings the other two) alongside the four fixed-name dependencies. lib/ contents: ${libNames}"
["kekrop-api", "kekrop-lifecycle", "kekrop-logger"].each { artifact ->
    assert remaining.any { it.startsWith("org.kekrop.framework-" + artifact + "-") && it.endsWith(".jar") } :
            "lib/ has no ${artifact} jar (version-agnostic name match) - lib/ contents: ${libNames}"
}

// The design names these three scopes explicitly as excluded from lib/ ("never provided, test, or
// system") - assert none of the three excluded-scope fixtures ever made it in, by artifactId substring
// (never an exact-name match, since a wrongly-included file could still legally carry this substring).
List<String> excludedMarkers = ["package-app-excluded-provided", "package-app-excluded-test",
                                 "package-app-excluded-system"]
excludedMarkers.each { marker ->
    assert !libNames.any { it.contains(marker) } :
            "lib/ wrongly contains a file for the excluded-scope fixture '${marker}' - package-app must " +
            "never copy a provided/test/system-scoped dependency. lib/ contents: ${libNames}"
}

// --- (1) the packaged jar's own manifest -----------------------------------------------------------

String expectedClassPath = libNames.collect { "lib/" + it }.join(" ")

JarFile packaged = new JarFile(packagedJar)
try {
    Attributes attrs = packaged.getManifest().getMainAttributes()
    assert attrs.getValue(Attributes.Name.MAIN_CLASS) == "org.kekrop.it.packageapp.App" :
            "packaged jar's Main-Class was '${attrs.getValue(Attributes.Name.MAIN_CLASS)}', expected " +
            "'org.kekrop.it.packageapp.App'"
    assert attrs.getValue(Attributes.Name.CLASS_PATH) == expectedClassPath :
            "packaged jar's Class-Path did not match.\nexpected: ${expectedClassPath}\nactual:   " +
            "${attrs.getValue(Attributes.Name.CLASS_PATH)}"
} finally {
    packaged.close()
}

// --- (3) the project's OWN main artifact is untouched ------------------------------------------------

JarFile original = new JarFile(mainJar)
try {
    def originalManifest = original.getManifest()
    Attributes attrs = originalManifest != null ? originalManifest.getMainAttributes() : null
    assert attrs == null || attrs.getValue(Attributes.Name.CLASS_PATH) == null :
            "The project's OWN target/${finalName}.jar carries a Class-Path attribute - package-app must " +
            "never modify the main artifact maven-jar-plugin built."
} finally {
    original.close()
}

// --- (4) java -jar, run from target/app ---------------------------------------------------------------

String javaBin = new File(new File(System.getProperty("java.home"), "bin"), "java").absolutePath
ProcessBuilder builder = new ProcessBuilder(javaBin, "-jar", packagedJar.name)
builder.directory(appOutputDir)
builder.redirectErrorStream(true)
Process process = builder.start()
String output = process.inputStream.getText("UTF-8")
int exitCode = process.waitFor()

assert exitCode == 0 :
        "'java -jar ${packagedJar.name}' (run from ${appOutputDir}) exited ${exitCode}. Output:\n${output}"

List<String> lines = output.readLines()
List<String> expectedLines = [
        "MODULE:lib-a",
        "MODULE:lib-b",
        "CONFIG:liba.greeting",
        "CONFIG:libb.token",
        "MARKER:dupgroupone",
        "MARKER:dupgrouptwo",
        "APP_OK",
]
assert expectedLines.every { lines.contains(it) } :
        "java -jar output did not contain every expected line.\nexpected (each present): ${expectedLines}\n" +
        "actual output:\n${output}"

println "[kekrop-it] ASSERTION PASSED: package-app produced a thin jar + lib/ under target/app, left the " +
        "project's own main artifact untouched, and 'java -jar' from target/app discovered every " +
        "KekropModule/config-key descriptor/naming-collision marker on the runtime classpath."
return true
