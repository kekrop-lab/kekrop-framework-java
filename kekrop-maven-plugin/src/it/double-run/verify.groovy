/*
 * Pins MAVEN-PLUGIN-PRISTINE-9.
 *
 * Post-build oracle for the kekrop-maven-plugin idempotent-re-run acceptance sandbox (#259, part of
 * #257). invoker.properties runs the process-classes-bound 'generate' goal TWICE in one build with no
 * intervening 'clean' (invoker.goals = process-classes process-classes), reproducing "a second mvn verify
 * in the same working directory".
 *
 * Two things must hold once the plugin is idempotent:
 *   1. the build is green (invoker.buildResult defaults to 'success' - a build failure here already fails
 *      the invoker run before this script gets a chance to assert anything more specific);
 *   2. the sample handler's rewrite is present EXACTLY ONCE in the final Target.class - not zero (the
 *      rewrite must survive both passes) and not twice (the second pass must not re-apply it).
 *
 * On the current, unfixed plugin the SECOND 'generate' execution re-runs SampleHandler against its own
 * first-pass output and the build fails outright with "duplicate method kekropSampleMarker in class
 * org.kekrop.it.Target" (verified empirically against the installed SNAPSHOT before this fixture was
 * written) - so this IT is red today for reason (1) alone. Assertion (2) is kept as defence-in-depth: it
 * would also catch a future regression that silently double-applies the rewrite without erroring.
 *
 * The script reads the .class straight off disk with the JDK Class-File API (no classloading of the user class), matching
 * how the framework itself treats bytecode. A thrown AssertionError fails the invoker build.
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



File log = new File(basedir, "build.log")
assert log.exists() : "build.log not found at ${log} - the invoker did not capture the sub-build output"
String logText = log.getText("UTF-8")
assert logText.contains("BUILD SUCCESS") :
        "The double-run build did NOT succeed - the plugin is not idempotent across two runs without an " +
        "intervening 'clean'. See build.log:\n" + logText

File classFile = new File(basedir, "target/classes/org/kekrop/it/Target.class")
assert classFile.exists() : "Compiled Target.class not found at ${classFile} - the plugin build did not run"

byte[] bytes = classFile.readBytes()
def model = ClassFile.of().parse(bytes)
def methods = model.methods().collect { [name: it.methodName().stringValue(), desc: it.methodType().stringValue(), access: it.flags().flagsMask()] }
def fields = model.fields().collect { [name: it.fieldName().stringValue(), desc: it.fieldType().stringValue(), access: it.flags().flagsMask()] }

// (1) The generated marker method must be present EXACTLY ONCE - not re-applied by the second pass.
def markers = methods.findAll { it.name == "kekropSampleMarker" && it.desc == "()I" }
assert markers.size() == 1 :
        "Target.class carries " + markers.size() + " occurrence(s) of 'public int kekropSampleMarker()' " +
        "(desc ()I), expected exactly 1 - the second 'generate' pass re-applied the rewrite instead of " +
        "leaving the already-woven output alone. Methods present: " +
        methods.collect { it.name + it.desc }

// (2) The original, opaque body must survive both passes untouched.
def original = methods.findAll { it.name == "original" && it.desc == "()I" }
assert original.size() == 1 :
        "Expected exactly one 'original()I' method to survive the two passes, found " + original.size() +
        ". Methods present: " + methods.collect { it.name + it.desc }

// (3) The final class must satisfy the JVM specification.
List<String> verifyErrors = verifyClass(bytes)
assert verifyErrors.isEmpty() :
        "The JVM verifier reported bytecode problems in the twice-generated Target.class:\n" + verifyErrors.join("\n")

println "[kekrop-it] ASSERTION PASSED: two 'generate' passes without an intervening clean leave exactly " +
        "one kekropSampleMarker()I, preserve original()I, and produce a JVM-valid class."
return true
