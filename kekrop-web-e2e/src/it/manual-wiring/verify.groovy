/*
 * Pins WEB-E2E-MECHANISM-3, WEB-HANDLER-CLASSPATH-5, MAVEN-PLUGIN-DISCOVERY-21.
 *
 * Post-build oracle for the web manual-wiring sandbox: ONE nested reactor with two modules built from the SAME sources.
 *
 *   single  the former single-dependency build: the descriptor of kekrop-web alone, no handler under the plugin.
 *   manual  the former manual wiring BESIDE the descriptor: kekrop-web-handler is also listed under the
 *           plugin's <dependencies>.
 *
 * The build must succeed (so the engine did not refuse two owners of one annotation), the descriptor alone must
 * produce the feature's output, and the manual module must produce exactly the same output: the same generated
 * classes, rewritten classes and services files, byte for byte. A handler that ran twice would double a
 * generated class or a services entry, or fail the build, and the digests would differ.
 */

import java.security.MessageDigest

// Relative path (with '/') -> SHA-256 of every file under root.
static Map<String, String> digests(File root) {
    Map<String, String> out = new TreeMap<>()
    root.eachFileRecurse(groovy.io.FileType.FILES) { File f ->
        String rel = root.toPath().relativize(f.toPath()).toString().replace('\\', '/')
        out.put(rel, MessageDigest.getInstance("SHA-256").digest(f.bytes).encodeHex().toString())
    }
    return out
}

File log = new File(basedir, "build.log")
assert log.exists() : "build.log not found at ${log} - the invoker did not capture the sub-build output"
assert log.getText("UTF-8").contains("BUILD SUCCESS") :
        "The nested reactor did not build: a handler wired by hand beside its descriptor must not fail the build."

File single = new File(basedir, "single/target/classes")
File manual = new File(basedir, "manual/target/classes")
assert single.isDirectory() : "single/target/classes is missing - the single module did not build"
assert manual.isDirectory() : "manual/target/classes is missing - the manual module did not build"

// The descriptor alone is enough: the feature's services files are generated, each entry once.
["org.kekrop.web.core.server.KekropWebRouteRegistrar", "org.kekrop.web.core.server.KekropSocketRouteRegistrar"].each { String spi ->
    File services = new File(single, "META-INF/services/" + spi)
    assert services.isFile() :
            "The descriptor alone did not wire the handler: single/target/classes/META-INF/services/${spi} " +
            "was not generated. Present: " + digests(single).keySet()
    List<String> entries = services.readLines("UTF-8").findAll { !it.isBlank() }
    assert !entries.isEmpty() : "${spi} in the single module is empty"
    assert entries.size() == entries.toSet().size() : "${spi} in the single module lists an entry twice: ${entries}"
}

// The handler must also have run for the classes of the feature (generated or rewritten), not for none.
Map<String, String> singleDigests = digests(single)
Map<String, String> sourceClassDigests = singleDigests.findAll { k, v -> k.endsWith(".class") }
assert sourceClassDigests.size() >= 3 :
        "Fewer classes than the handler generates in the single module: " + sourceClassDigests.keySet()

// Manual wiring beside the descriptor gives the same output.
Map<String, String> manualDigests = digests(manual)
assert manualDigests.keySet() == singleDigests.keySet() :
        "The manual module's output holds different files than the single module's.\n" +
        "Only in single: " + (singleDigests.keySet() - manualDigests.keySet()) + "\n" +
        "Only in manual: " + (manualDigests.keySet() - singleDigests.keySet())
singleDigests.each { String path, String digest ->
    assert manualDigests[path] == digest :
            "${path} differs between the single and the manual module: the handler wired beside its descriptor " +
            "changed the output (it ran twice or not at all)."
}

println "[kekrop-it] ASSERTION PASSED: web manual-wiring - the descriptor alone builds the feature and the handler wired " +
        "beside it gives the same ${singleDigests.size()} output files, byte for byte."
return true
