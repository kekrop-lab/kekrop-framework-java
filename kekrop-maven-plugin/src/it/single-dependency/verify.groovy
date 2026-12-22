/*
 * Pins MAVEN-PLUGIN-DISCOVERY-15.
 *
 * Post-build oracle for the E8.5 single-dependency acceptance sandbox.
 *
 * The sandbox declares ONLY the light kekrop-sample and applies the plugin ONCE with NO plugin
 * <dependencies>. The plugin must auto-resolve kekrop-sample-handler off the descriptor and rewrite
 * Target.class. This script asserts the three oracle properties of E8.5:
 *
 *   (a) AUTO-RESOLUTION FIRED - Target.class carries the generated marker method
 *       public int kekropSampleMarker() (desc ()I), AND the pre-existing opaque body original()I survived.
 *       The marker can ONLY appear if the plugin discovered the handler purely from the descriptor on the
 *       single declared dependency (there is no plugin <dependency> to find it any other way). Because the
 *       descriptor's version segment is build-stamped (${project.version}, E8.2), resolution happened off
 *       the stamped version - the build-stamped-version property is proven transitively here.
 *
 *   (b) LINK-IS-DATA - kekrop-sample-handler is ABSENT from the app runtime classpath:
 *         - it appears NOWHERE under target/ (no leaked jar, no leaked .class);
 *         - the sandbox POM declares only kekrop-sample as a dependency (the handler is never an app dep).
 *       The build-time-only codegen artifact reaches the plugin as DATA (a properties file), never as a
 *       Maven <dependency> edge, so it cannot leak into the finished application.
 *
 *   (c) JVM-VALID - the rewritten class satisfies the JVM specification, via ClassFile.verify.
 *
 * The .class is read straight off disk with the JDK Class-File API (no classloading of the user class), matching how the
 * framework itself treats bytecode. A thrown AssertionError fails the invoker build.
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



// ---------------------------------------------------------------------------------------------------------
// (a) Auto-resolution fired: the marker method is present and the opaque original() body survived.
// ---------------------------------------------------------------------------------------------------------

File classFile = new File(basedir, "target/classes/org/kekrop/it/Target.class")
assert classFile.exists() : "Compiled Target.class not found at ${classFile} - the plugin build did not run"

byte[] bytes = classFile.readBytes()
def model = ClassFile.of().parse(bytes)
def methods = model.methods().collect { [name: it.methodName().stringValue(), desc: it.methodType().stringValue(), access: it.flags().flagsMask()] }
def fields = model.fields().collect { [name: it.fieldName().stringValue(), desc: it.fieldType().stringValue(), access: it.flags().flagsMask()] }

def marker = methods.find { it.name == "kekropSampleMarker" && it.desc == "()I" }
assert marker != null :
        "Target.class was NOT rewritten: expected method 'public int kekropSampleMarker()' (desc ()I) is " +
        "absent - the plugin did not auto-resolve the handler off the descriptor. " +
        "Methods present: " + methods.collect { it.name + it.desc }

def original = methods.find { it.name == "original" && it.desc == "()I" }
assert original != null :
        "The pre-existing method 'original()I' was lost during the rewrite. " +
        "Methods present: " + methods.collect { it.name + it.desc }

// ---------------------------------------------------------------------------------------------------------
// (b) Link-is-data: the build-time handler must not leak onto the app runtime classpath.
// ---------------------------------------------------------------------------------------------------------

// (b1) Nothing named kekrop-sample-handler may exist anywhere under target/ (no jar, no extracted .class).
File targetDir = new File(basedir, "target")
def leaked = []
if (targetDir.exists()) {
    targetDir.eachFileRecurse { f ->
        if (f.name.contains("kekrop-sample-handler")) {
            leaked << f.toString()
        }
    }
}
assert leaked.isEmpty() :
        "LINK-IS-DATA VIOLATED: the build-time handler kekrop-sample-handler leaked under target/:\n" +
        leaked.join("\n")

// (b2) The sandbox POM declares only kekrop-sample as a dependency - the handler is never an app dependency.
//      Parsed with a plain regex over <dependency><artifactId> to avoid needing groovy-xml (the invoker's
//      Groovy classpath carries groovy-core only). It is enough here: the POM is fixed and small.
File pom = new File(basedir, "pom.xml")
String pomText = pom.getText("UTF-8")
def artifactIds = (pomText =~ /<dependency>\s*<groupId>[^<]*<\/groupId>\s*<artifactId>([^<]*)<\/artifactId>/)
        .collect { it[1].trim() }
assert artifactIds == ["kekrop-sample"] :
        "Expected exactly one declared dependency (kekrop-sample), the handler must NOT be an app dependency. " +
        "Declared: " + artifactIds
assert !artifactIds.contains("kekrop-sample-handler") :
        "LINK-IS-DATA VIOLATED: kekrop-sample-handler is declared as an app dependency."

// ---------------------------------------------------------------------------------------------------------
// (c) JVM-valid: the rewritten class must satisfy the JVM specification.
// ---------------------------------------------------------------------------------------------------------

List<String> verifyErrors = verifyClass(bytes)
assert verifyErrors.isEmpty() :
        "The JVM verifier reported bytecode problems in the rewritten Target.class:\n" + verifyErrors.join("\n")

println "[kekrop-it] ASSERTION PASSED: single-dependency - Target.class carries kekropSampleMarker()I " +
        "(handler auto-resolved off the descriptor), keeps original()I, kekrop-sample-handler did NOT leak " +
        "onto the app classpath, and the class is JVM-valid (ClassFile.verify)."
return true
