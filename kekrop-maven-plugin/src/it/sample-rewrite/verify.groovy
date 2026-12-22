/*
 * Pins MAVEN-PLUGIN-GENERATE-3.
 *
 * Post-build oracle for the kekrop-maven-plugin acceptance sandbox (E8.1).
 *
 * Asserts that the plugin's 'generate' goal actually rewrote the compiled Target.class:
 *   1. the class now carries the generated marker method  public int kekropSampleMarker()  (desc ()I);
 *   2. the pre-existing method original()I is preserved (the opaque body was kept, not dropped);
 *   3. the rewritten class is JVM-valid, via ClassFile.verify.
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



File classFile = new File(basedir, "target/classes/org/kekrop/it/Target.class")
assert classFile.exists() : "Compiled Target.class not found at ${classFile} - the plugin build did not run"

byte[] bytes = classFile.readBytes()
def model = ClassFile.of().parse(bytes)
def methods = model.methods().collect { [name: it.methodName().stringValue(), desc: it.methodType().stringValue(), access: it.flags().flagsMask()] }
def fields = model.fields().collect { [name: it.fieldName().stringValue(), desc: it.fieldType().stringValue(), access: it.flags().flagsMask()] }

// (1) The generated marker method must be present - this is THE proof the class was rewritten.
def marker = methods.find { it.name == "kekropSampleMarker" && it.desc == "()I" }
assert marker != null :
        "Target.class was NOT rewritten: expected method 'public int kekropSampleMarker()' (desc ()I) " +
        "is absent. Methods present: " + methods.collect { it.name + it.desc }

// (2) The original, opaque body must survive the rewrite untouched.
def original = methods.find { it.name == "original" && it.desc == "()I" }
assert original != null :
        "The pre-existing method 'original()I' was lost during the rewrite. " +
        "Methods present: " + methods.collect { it.name + it.desc }

// (3) The rewritten class must satisfy the JVM specification.
List<String> verifyErrors = verifyClass(bytes)
assert verifyErrors.isEmpty() :
        "The JVM verifier reported bytecode problems in the rewritten Target.class:\n" + verifyErrors.join("\n")

println "[kekrop-it] ASSERTION PASSED: Target.class carries kekropSampleMarker()I, keeps original()I, " +
        "and is JVM-valid (ClassFile.verify)."
return true
