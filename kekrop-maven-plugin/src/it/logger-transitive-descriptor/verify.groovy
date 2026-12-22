/*
 * Pins MAVEN-PLUGIN-DISCOVERY-22 and LOGGER-HANDLER-DISCOVERY-5.
 *
 * Post-build oracle for the logger-transitive-descriptor sandbox. The project depends only on kekrop-lifecycle;
 * kekrop-logger, whose jar carries the logger handler descriptor, comes in transitively.
 *
 *   1. The descriptor really is on the resolved kekrop-logger jar and names kekrop-logger-handler, so the logger
 *      handler is part of this build. Without this check the next one would hold trivially.
 *   2. The project's own dependencies are only kekrop-lifecycle, and nothing is listed under the plugin.
 *   3. target/classes equals target/baseline-classes (the javac output copied before the plugin ran), byte for
 *      byte, and the build produced no services file: the build produces the same classes with the descriptor
 *      as without it. The one exception is META-INF/kekrop/processed.properties, the marker 'generate' writes
 *      into every module it processed, descriptor or not (MAVEN-PLUGIN-UNPROCESSED-1); javac never writes it.
 */

import java.security.MessageDigest
import java.util.zip.ZipFile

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
assert log.getText("UTF-8").contains("BUILD SUCCESS") : "The sandbox build did not succeed - see build.log"

// 1. The logger descriptor is on the resolved kekrop-logger jar of the isolated repository.
File itRepo = new File(basedir, "../../it-repo")
File loggerDir = new File(itRepo, "org/kekrop/framework/kekrop-logger")
assert loggerDir.isDirectory() : "kekrop-logger was not resolved into the isolated repository ${loggerDir}"
List<File> loggerJars = []
loggerDir.eachFileRecurse(groovy.io.FileType.FILES) { File f ->
    if (f.name.startsWith("kekrop-logger-") && f.name.endsWith(".jar") && !f.name.contains("-sources") && !f.name.contains("-tests")) {
        loggerJars << f
    }
}
assert loggerJars.size() == 1 : "Expected exactly one kekrop-logger jar in ${loggerDir}, found ${loggerJars}"
ZipFile jar = new ZipFile(loggerJars[0])
try {
    def entry = jar.getEntry("META-INF/kekrop/handler.properties")
    assert entry != null :
            "The kekrop-logger jar carries no META-INF/kekrop/handler.properties: the logger descriptor does not " +
            "reach this build (LOGGER-HANDLER-DISCOVERY-5)."
    Properties descriptor = new Properties()
    jar.getInputStream(entry).withReader("UTF-8") { descriptor.load(it) }
    assert descriptor.getProperty("handler").startsWith("org.kekrop.framework:kekrop-logger-handler:") :
            "The logger descriptor names ${descriptor.getProperty('handler')}, not kekrop-logger-handler"
} finally {
    jar.close()
}

// 2. Only kekrop-lifecycle is declared; nothing is wired under the plugin.
String pomText = new File(basedir, "pom.xml").getText("UTF-8")
def artifactIds = (pomText =~ /<dependency>\s*<groupId>[^<]*<\/groupId>\s*<artifactId>([^<]*)<\/artifactId>/)
        .collect { it[1].trim() }
assert artifactIds == ["kekrop-lifecycle"] : "Expected only kekrop-lifecycle to be declared, found ${artifactIds}"

// 3. The classes are the ones javac wrote.
File classes = new File(basedir, "target/classes")
File baseline = new File(basedir, "target/baseline-classes")
assert classes.isDirectory() : "target/classes is missing"
assert baseline.isDirectory() : "target/baseline-classes is missing - the javac-output copy did not run"
Map<String, String> built = digests(classes)
Map<String, String> javac = digests(baseline)
// Only the processed marker, by its exact path: any other file the plugin adds still fails.
built.remove("META-INF/kekrop/processed.properties")
assert built.containsKey("org/kekrop/it/plain/Plain.class") : "Plain.class is missing from target/classes: ${built.keySet()}"
assert built.keySet() == javac.keySet() :
        "The build with the logger descriptor produced different files than javac alone.\n" +
        "Only built: ${built.keySet() - javac.keySet()}\nOnly javac: ${javac.keySet() - built.keySet()}"
javac.each { String path, String digest ->
    assert built[path] == digest :
            "${path} was changed by the plugin although the project uses no @Loggable: the logger descriptor " +
            "reached through kekrop-lifecycle altered the build."
}

println "[kekrop-it] ASSERTION PASSED: logger-transitive-descriptor - the logger descriptor reaches the build through " +
        "kekrop-lifecycle and ${built.size()} output file(s), the processed marker aside, equal the javac output."
return true
