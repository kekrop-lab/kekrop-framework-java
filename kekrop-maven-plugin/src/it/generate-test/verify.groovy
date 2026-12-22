/*
 * Pins MAVEN-PLUGIN-GENERATETEST-2.
 *
 * Post-build oracle for the kekrop-maven-plugin 'generate-test' acceptance sandbox (Task #559, Issue
 * #558). invoker.properties runs the full lifecycle (through 'package') TWICE in one build with no
 * intervening 'clean' (invoker.goals = package package), mirroring double-run's own proof that the #259
 * idempotent-re-run mechanism holds - here, for BOTH generate's own target/kekrop/pristine state AND
 * generate-test's own, separate target/kekrop/pristine-test state.
 *
 * Three things must hold:
 *   1. target/classes/.../MainTarget.class (woven by 'generate') carries the marker method EXACTLY ONCE,
 *      keeps its original() body, and is JVM-valid - 'generate' is unaffected by 'generate-test' existing
 *      alongside it.
 *   2. target/test-classes/.../WovenTestTarget.class (woven by 'generate-test') carries the SAME marker
 *      EXACTLY ONCE (proving the second pass did not re-apply it - the test-side idempotent-re-run proof),
 *      keeps its original() body, and is JVM-valid.
 *   3. The built main jar contains MainTarget.class but NOT WovenTestTarget.class, and carries no
 *      META-INF/services entry at all - the main jar is unchanged by test-source weaving.
 *
 * The script reads every .class straight off disk (or out of the jar) with the JDK Class-File API (no classloading of the
 * user classes), matching how the framework itself treats bytecode. A thrown AssertionError fails the
 * invoker build.
 */

import java.lang.classfile.ClassFile
import java.lang.classfile.ClassHierarchyResolver
import java.lang.constant.ClassDesc
import java.util.function.Function

// Verifies the class with the JDK's own verifier (ClassFile.verify). The class under verification is part of its
// own hierarchy; every other type is resolved as bytes from the JDK and from the given class-path roots, and is
// never loaded or initialised. Returns the verifier's error messages (empty when the class is valid).
static List<String> verifyClass(byte[] bytes, URL... roots) {
    ClassDesc self = ClassFile.of().parse(bytes).thisClass().asSymbol()
    URLClassLoader loader = new URLClassLoader(roots, ClassLoader.getPlatformClassLoader())
    try {
        ClassHierarchyResolver resolver = ClassHierarchyResolver
                .ofResourceParsing({ ClassDesc desc -> self == desc ? new ByteArrayInputStream(bytes) : null } as Function)
                .orElse(ClassHierarchyResolver.ofResourceParsing(loader))
                .orElse(ClassHierarchyResolver.defaultResolver())
        return ClassFile.of(ClassFile.ClassHierarchyResolverOption.of(resolver)).verify(bytes).collect { it.message }
    } finally {
        loader.close()
    }
}


import java.util.jar.JarFile
import java.util.jar.JarEntry


static void assertMarkerExactlyOnce(File classFile, String label) {
    assert classFile.exists() : "${label}: compiled class not found at ${classFile} - the plugin build did not run"

    byte[] bytes = classFile.readBytes()
    def model = ClassFile.of().parse(bytes)
    def methods = model.methods().collect { [name: it.methodName().stringValue(), desc: it.methodType().stringValue(), access: it.flags().flagsMask()] }
    def fields = model.fields().collect { [name: it.fieldName().stringValue(), desc: it.fieldType().stringValue(), access: it.flags().flagsMask()] }

    def markers = methods.findAll { it.name == "kekropSampleMarker" && it.desc == "()I" }
    assert markers.size() == 1 :
            "${label}: expected exactly 1 occurrence of 'public int kekropSampleMarker()' (desc ()I), " +
            "found " + markers.size() + ". Methods present: " + methods.collect { it.name + it.desc }

    def original = methods.findAll { it.name == "original" && it.desc == "()I" }
    assert original.size() == 1 :
            "${label}: expected exactly one 'original()I' method to survive, found " + original.size() +
            ". Methods present: " + methods.collect { it.name + it.desc }

    List<String> verifyErrors = verifyClass(bytes)
    assert verifyErrors.isEmpty() :
            "${label}: The JVM verifier reported bytecode problems:\n" + verifyErrors.join("\n")
}

// (1) generate's own weaving of src/main is unaffected by generate-test existing alongside it.
File mainClass = new File(basedir, "target/classes/org/kekrop/it/testgoal/MainTarget.class")
assertMarkerExactlyOnce(mainClass, "target/classes/MainTarget.class")

// (2) generate-test's own weaving of src/test, idempotent across the two invoker passes.
File testClass = new File(basedir, "target/test-classes/org/kekrop/it/testgoal/WovenTestTarget.class")
assertMarkerExactlyOnce(testClass, "target/test-classes/WovenTestTarget.class")

// (3) The main jar carries nothing from test sources and no test service file.
File[] jars = new File(basedir, "target").listFiles({ File f -> f.name.endsWith(".jar") } as FileFilter)
assert jars != null && jars.length == 1 :
        "Expected exactly one built jar under ${new File(basedir, "target")}, found " +
        (jars == null ? 0 : jars.length)

Set<String> jarEntries = new HashSet<>()
new JarFile(jars[0]).withCloseable { jar ->
    jar.entries().each { JarEntry entry -> jarEntries.add(entry.name) }
}

assert jarEntries.contains("org/kekrop/it/testgoal/MainTarget.class") :
        "The main jar is missing org/kekrop/it/testgoal/MainTarget.class - 'generate' output did not " +
        "reach the packaged artifact. Entries: " + jarEntries

assert !jarEntries.contains("org/kekrop/it/testgoal/WovenTestTarget.class") :
        "The main jar carries org/kekrop/it/testgoal/WovenTestTarget.class - test-source output leaked " +
        "into the packaged artifact. Entries: " + jarEntries

assert jarEntries.find { it.startsWith("META-INF/services/") } == null :
        "The main jar carries a META-INF/services entry - none is expected for this fixture " +
        "(SampleHandler emits no registrar). Entries: " + jarEntries

println "[kekrop-it] ASSERTION PASSED: 'generate' still weaves target/classes, 'generate-test' weaves " +
        "target/test-classes idempotently, and the main jar carries nothing from test sources."
return true
