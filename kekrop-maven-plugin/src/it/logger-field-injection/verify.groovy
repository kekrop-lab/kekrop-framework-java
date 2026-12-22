/*
 * Post-build oracle for the kekrop-logger-handler acceptance sandbox.
 *
 * Asserts that the plugin's 'generate' goal, with kekrop-logger-handler on the plugin realm, actually
 * injected the static logger field into the compiled Target.class:
 *   1. the class now carries a field  logger  of type org.kekrop.logger.KekropLogger (desc
 *      Lorg/kekrop/logger/KekropLogger;), and it is private + static + final (the plain-class access rule);
 *   2. the pre-existing method greet()Ljava/lang/String; is preserved (the opaque body was kept, not dropped);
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

// (1) The injected logger field must be present - this is THE proof the class was rewritten.
def loggerField = fields.find { it.name == "logger" }
assert loggerField != null :
        "Target.class was NOT rewritten: expected static field 'logger' is absent. " +
        "Fields present: " + fields.collect { it.name + " " + it.desc }

assert loggerField.desc == "Lorg/kekrop/logger/KekropLogger;" :
        "The injected 'logger' field has the wrong type. Expected Lorg/kekrop/logger/KekropLogger; " +
        "but was " + loggerField.desc

assert (loggerField.access & ClassFile.ACC_STATIC) != 0 :
        "The injected 'logger' field must be static. access=0x" + Integer.toHexString(loggerField.access)
assert (loggerField.access & ClassFile.ACC_FINAL) != 0 :
        "The injected 'logger' field must be final. access=0x" + Integer.toHexString(loggerField.access)
assert (loggerField.access & ClassFile.ACC_PRIVATE) != 0 :
        "The injected 'logger' field must be private on a plain class. access=0x" +
        Integer.toHexString(loggerField.access)

// (2) The original, opaque method body must survive the rewrite untouched.
def greet = methods.find { it.name == "greet" && it.desc == "()Ljava/lang/String;" }
assert greet != null :
        "The pre-existing method 'greet()Ljava/lang/String;' was lost during the rewrite. " +
        "Methods present: " + methods.collect { it.name + it.desc }

// (3) The rewritten class must satisfy the JVM specification.
List<String> verifyErrors = verifyClass(bytes)
assert verifyErrors.isEmpty() :
        "The JVM verifier reported bytecode problems in the rewritten Target.class:\n" + verifyErrors.join("\n")

println "[kekrop-it] ASSERTION PASSED: Target.class carries a private static final logger " +
        "of type org.kekrop.logger.KekropLogger, keeps greet()Ljava/lang/String;, and is JVM-valid."
return true
