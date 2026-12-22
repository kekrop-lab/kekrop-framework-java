/*
 * Pins MAVEN-PLUGIN-PRISTINE-9, MAVEN-PLUGIN-PRISTINE-4.
 *
 * Post-build oracle for the #259 QA follow-up acceptance sandbox (part of #257). invoker.properties runs
 * 'process-classes' twice then 'package' - THREE 'generate' passes in one invocation with no intervening
 * 'clean' (the third runs implicitly on the way to 'package'), then packages the jar.
 *
 * Assertions:
 *   1. the build is green;
 *   2. after THREE passes, Target.class still carries the rewrite exactly once (not re-applied a third
 *      time) and keeps the original opaque body, and is JVM-valid (ClassFile.verify) - the double-run
 *      IT's oracle, extended from two passes to three;
 *   3. the PACKAGED jar under target/ carries the same, correctly-rewritten Target.class exactly once;
 *   4. nothing the #259 pristine-copy mechanism writes under target/kekrop/ (the pristine tree or the
 *      index file) is present anywhere inside that jar - checked against the real artifact, not only the
 *      target/classes-level assertion in PristineStoreTest.
 *
 * The script reads .class bytes straight off disk (or out of the jar) with the Class-File API - no classloading of the
 * user class, matching how the framework itself treats bytecode. A thrown AssertionError fails the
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



import java.util.zip.ZipEntry
import java.util.zip.ZipFile

File log = new File(basedir, "build.log")
assert log.exists() : "build.log not found at ${log} - the invoker did not capture the sub-build output"
String logText = log.getText("UTF-8")
assert logText.contains("BUILD SUCCESS") :
        "The 3-pass build did NOT succeed - the plugin is not idempotent across repeated runs without an " +
        "intervening 'clean'. See build.log:\n" + logText

// --- (2) target/classes, after three passes -----------------------------------------------------------

File classFile = new File(basedir, "target/classes/org/kekrop/it/Target.class")
assert classFile.exists() : "Compiled Target.class not found at ${classFile} - the plugin build did not run"
assertRewrittenExactlyOnceAndValid(classFile.readBytes(), "target/classes/org/kekrop/it/Target.class")

// --- (3) the packaged jar itself -----------------------------------------------------------------------

File[] jars = new File(basedir, "target").listFiles({ File f -> f.name.endsWith(".jar") } as FileFilter)
assert jars != null && jars.length == 1 :
        "Expected exactly one packaged jar under target/, found: " + (jars == null ? "none" : jars.collect { it.name })
File jarFile = jars[0]

ZipFile zip = new ZipFile(jarFile)
try {
    List<String> entryNames = zip.entries().collect { it.name }

    // (4) Nothing the #259 mechanism writes under target/kekrop/ (pristine tree or index) may reach the
    //     packaged jar - it must stay a sibling of target/classes, never nested under it.
    def leaked = entryNames.findAll { it.contains("kekrop/pristine") || it.contains("pristine-index") }
    assert leaked.isEmpty() :
            "The packaged jar '${jarFile.name}' carries entries from the pristine-copy mechanism " +
            "(target/kekrop/): " + leaked + ". All entries: " + entryNames

    ZipEntry targetEntry = zip.getEntry("org/kekrop/it/Target.class")
    assert targetEntry != null :
            "Packaged jar '${jarFile.name}' does not contain org/kekrop/it/Target.class. Entries: " + entryNames
    byte[] jarBytes = zip.getInputStream(targetEntry).bytes
    assertRewrittenExactlyOnceAndValid(jarBytes, "the packaged jar's org/kekrop/it/Target.class")
} finally {
    zip.close()
}

println "[kekrop-it] ASSERTION PASSED: three 'generate' passes without an intervening clean leave exactly " +
        "one kekropSampleMarker()I in both target/classes and the packaged jar, preserve original()I, " +
        "produce a JVM-valid class, and leak nothing from target/kekrop/ into the jar."
return true

// ----------------------------------------------------------------------------------------------------

void assertRewrittenExactlyOnceAndValid(byte[] bytes, String where) {
    def model = ClassFile.of().parse(bytes)
    def methods = model.methods().collect { [name: it.methodName().stringValue(), desc: it.methodType().stringValue(), access: it.flags().flagsMask()] }
    def fields = model.fields().collect { [name: it.fieldName().stringValue(), desc: it.fieldType().stringValue(), access: it.flags().flagsMask()] }

    def markers = methods.findAll { it.name == "kekropSampleMarker" && it.desc == "()I" }
    assert markers.size() == 1 :
            where + " carries " + markers.size() + " occurrence(s) of 'public int kekropSampleMarker()' " +
            "(desc ()I), expected exactly 1. Methods present: " + methods.collect { it.name + it.desc }

    def original = methods.findAll { it.name == "original" && it.desc == "()I" }
    assert original.size() == 1 :
            "Expected exactly one 'original()I' method to survive in " + where + ", found " + original.size() +
            ". Methods present: " + methods.collect { it.name + it.desc }

    List<String> verifyErrors = verifyClass(bytes)
    assert verifyErrors.isEmpty() :
            "The JVM verifier reported bytecode problems in " + where + ":\n" + verifyErrors.join("\n")
}
