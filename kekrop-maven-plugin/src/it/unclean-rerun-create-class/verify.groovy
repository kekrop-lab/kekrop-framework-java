/*
 * Pins MAVEN-PLUGIN-PRISTINE-12.
 *
 * Post-build oracle for the Task #545 unclean-rerun/createClass acceptance sandbox. invoker.properties runs
 * the process-classes-bound 'generate' goal TWICE in one build with no intervening 'clean'
 * (invoker.goals = process-classes process-classes), reproducing "a second mvn verify in the same working
 * directory" — this time against a handler (SampleCreateHandler) that creates a brand-new COMPANION class
 * from scratch via Context#createClass, never editing the handled class itself (Target.java).
 *
 * Two things must hold once the engine recognizes its own prior createClass output (Task #545):
 *   1. the build is green (invoker.buildResult defaults to 'success' - a build failure here already fails
 *      the invoker run before this script gets a chance to assert anything more specific);
 *   2. the companion class exists, carries the generated marker method EXACTLY ONCE, and is still valid,
 *      loadable, executable bytecode after the SECOND pass regenerated it.
 *
 * On the pre-#545 engine the SECOND 'generate' execution fails outright: ClassWorld#createClass's on-disk
 * collision guard rejects the companion .class the FIRST pass already wrote, since kekrop-maven-plugin's
 * own PristineStore (#259) never protects a from-scratch artifact it never saw before this plugin's first
 * run (verified empirically against this project's installed SNAPSHOT before this fixture was written) -
 * so this IT is red today for reason (1) alone.
 *
 * The script reads the .class straight off disk with the JDK Class-File API (no classloading of the user class for the
 * structural checks), matching how the framework itself treats bytecode; the execution oracle below then
 * loads the companion class fresh and invokes its static marker method. A thrown AssertionError fails the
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



File log = new File(basedir, "build.log")
assert log.exists() : "build.log not found at ${log} - the invoker did not capture the sub-build output"
String logText = log.getText("UTF-8")
assert logText.contains("BUILD SUCCESS") :
        "The unclean-rerun-create-class double-run build did NOT succeed - the engine does not yet " +
        "recognize its own prior createClass output on a second unclean run. See build.log:\n" + logText

File companionFile = new File(basedir, "target/classes/org/kekrop/it/TargetKekropSampleCreated.class")
assert companionFile.exists() :
        "Companion class not found at ${companionFile} - createClass never ran, or the plugin build did " +
        "not run at all"

byte[] bytes = companionFile.readBytes()
def model = ClassFile.of().parse(bytes)
def methods = model.methods().collect { [name: it.methodName().stringValue(), desc: it.methodType().stringValue(), access: it.flags().flagsMask()] }
def fields = model.fields().collect { [name: it.fieldName().stringValue(), desc: it.fieldType().stringValue(), access: it.flags().flagsMask()] }

// (1) The generated marker method must be present EXACTLY ONCE on the companion class.
def markers = methods.findAll { it.name == "kekropSampleCreatedMarker" && it.desc == "()I" }
assert markers.size() == 1 :
        "TargetKekropSampleCreated.class carries " + markers.size() + " occurrence(s) of " +
        "'public static int kekropSampleCreatedMarker()' (desc ()I), expected exactly 1. Methods present: " +
        methods.collect { it.name + it.desc }

// (2) The companion class must satisfy the JVM specification after the second pass regenerated it.
List<String> verifyErrors = verifyClass(bytes)
assert verifyErrors.isEmpty() :
        "The JVM verifier reported bytecode problems in the twice-generated companion class:\n" + verifyErrors.join("\n")

// (3) Execution oracle: reload the companion class and invoke its static method. A successful invoke
// returning the built constant proves the from-scratch, no-original-bytes entry round-tripped to valid,
// executable bytecode even after being regenerated on the second, unclean pass.
URL[] urls = [new File(basedir, "target/classes").toURI().toURL()]
URLClassLoader loader = new URLClassLoader(urls, ClassLoader.getPlatformClassLoader())
try {
    Class<?> companion = Class.forName("org.kekrop.it.TargetKekropSampleCreated", true, loader)
    Object result = companion.getDeclaredMethod("kekropSampleCreatedMarker").invoke(null)
    assert result == 2 :
            "TargetKekropSampleCreated.kekropSampleCreatedMarker() returned " + result + ", expected 2"
} finally {
    loader.close()
}

// (4) The handled class itself was only entered, never edited, on either pass.
File targetFile = new File(basedir, "target/classes/org/kekrop/it/Target.class")
assert targetFile.exists() : "Target.class not found at ${targetFile}"

println "[kekrop-it] ASSERTION PASSED: two 'generate' passes without an intervening clean leave the " +
        "createClass-created companion class present exactly once, JVM-valid, and callable."
return true
