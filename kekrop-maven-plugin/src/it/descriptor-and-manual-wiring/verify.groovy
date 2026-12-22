/*
 * Pins MAVEN-PLUGIN-DISCOVERY-21.
 *
 * Post-build oracle for the descriptor-and-manual-wiring sandbox: ONE nested reactor with two modules built from
 * the SAME main and test sources.
 *
 *   single  the descriptor of kekrop-sample alone, no handler under the plugin.
 *   manual  kekrop-sample-handler also listed under the plugin's <dependencies>, beside the descriptor.
 *
 * The build must succeed (the engine must not refuse two owners of one annotation), the sample
 * handler must have rewritten the main and the test class exactly once in each module (the marker method appears
 * once, a second run would be refused as a duplicate method), and the two modules must hold the same files with the
 * same bytes in target/classes and in target/test-classes.
 */

import java.lang.classfile.ClassFile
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

static int markerCount(File classFile) {
    assert classFile.isFile() : "Compiled class not found at ${classFile} - the plugin build did not run"
    def model = ClassFile.of().parse(classFile.bytes)
    return model.methods().count { it.methodName().stringValue() == "kekropSampleMarker" && it.methodType().stringValue() == "()I" }
}

File log = new File(basedir, "build.log")
assert log.exists() : "build.log not found at ${log} - the invoker did not capture the sub-build output"
assert log.getText("UTF-8").contains("BUILD SUCCESS") :
        "The nested reactor did not build: a handler wired by hand beside its descriptor must not fail the build."

["single", "manual"].each { String variant ->
    assert markerCount(new File(basedir, "${variant}/target/classes/org/kekrop/it/wiring/MainTarget.class")) == 1 :
            "${variant}: MainTarget must carry kekropSampleMarker()I exactly once (the handler ran once through 'generate')"
    assert markerCount(new File(basedir, "${variant}/target/test-classes/org/kekrop/it/wiring/TestTarget.class")) == 1 :
            "${variant}: TestTarget must carry kekropSampleMarker()I exactly once (the handler ran once through 'generate-test')"
}

["classes", "test-classes"].each { String dir ->
    Map<String, String> single = digests(new File(basedir, "single/target/${dir}"))
    Map<String, String> manual = digests(new File(basedir, "manual/target/${dir}"))
    assert manual.keySet() == single.keySet() :
            "target/${dir} holds different files.\nOnly in single: ${single.keySet() - manual.keySet()}\n" +
            "Only in manual: ${manual.keySet() - single.keySet()}"
    single.each { String path, String digest ->
        assert manual[path] == digest :
                "${dir}/${path} differs between the single and the manual module: the handler wired beside its " +
                "descriptor changed the output."
    }
}

println "[kekrop-it] ASSERTION PASSED: descriptor-and-manual-wiring - the handler wired beside its descriptor ran " +
        "once for generate and for generate-test and gave byte-identical classes and test-classes."
return true
