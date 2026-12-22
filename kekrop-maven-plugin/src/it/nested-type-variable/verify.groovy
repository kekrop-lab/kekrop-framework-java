/*
 * Post-build oracle: the plugin built a project whose inner, local and anonymous classes name a type variable of an
 * enclosing declaration and carry @Loggable. The woven classes keep that variable's signature and descriptor, pass
 * the verifier, run and log.
 *
 * Pins BYTECODE-GENERICS-3, BYTECODE-GENERICS-13.
 */

import java.lang.classfile.Attributes
import java.lang.classfile.ClassFile
import java.lang.classfile.ClassHierarchyResolver
import java.lang.constant.ClassDesc
import java.util.function.Function
import java.util.logging.Handler
import java.util.logging.LogRecord
import java.util.logging.Logger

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

File classesDir = new File(basedir, "target/classes")
def woven = ['Target$Node': "describe", 'Target$1Local': "show", 'Target$1': "show"]
woven.each { simpleName, method ->
    File classFile = new File(classesDir, "org/kekrop/it/${simpleName}.class")
    assert classFile.exists() : "${classFile} not found - the plugin build did not run"
    byte[] bytes = classFile.readBytes()
    def methods = ClassFile.of().parse(bytes).methods().collect { it.methodName().stringValue() }
    assert methods.contains(method + '$original') : "${simpleName}.${method} was not woven: ${methods}"
    List<String> errors = verifyClass(bytes, classesDir.toURI().toURL())
    assert errors.isEmpty() : "The JVM verifier rejected ${simpleName}:\n" + errors.join("\n")
}

def node = ClassFile.of().parse(new File(classesDir, 'org/kekrop/it/Target$Node.class').readBytes())
def value = node.fields().find { it.fieldName().stringValue() == "value" }
assert value.fieldType().stringValue() == "Ljava/lang/Number;"
assert value.findAttribute(Attributes.signature()).get().signature().stringValue() == "TT;"
def get = node.methods().find { it.methodName().stringValue() == "get" }
assert get.methodType().stringValue() == "()Ljava/lang/Number;"
assert get.findAttribute(Attributes.signature()).get().signature().stringValue() == "()TT;"

// A sibling inner class is named through the outer level (LTarget<TT;>.Link;): the woven classes keep that.
def signatureOf = { element -> element.findAttribute(Attributes.signature()).get().signature().stringValue() }
def link = ClassFile.of().parse(new File(classesDir, 'org/kekrop/it/Target$Link.class').readBytes())
assert signatureOf(link.fields().find { it.fieldName().stringValue() == "next" }) == 'Lorg/kekrop/it/Target<TT;>.Link;'
assert signatureOf(link.fields().find { it.fieldName().stringValue() == "node" }) == 'Lorg/kekrop/it/Target<TT;>.Node;'
def chain = ClassFile.of().parse(new File(classesDir, 'org/kekrop/it/Target$Chain.class').readBytes())
assert signatureOf(chain.methods().find { it.methodName().stringValue() == "head" }) == '()Lorg/kekrop/it/Target<TT;>.Link;'
def tail = ClassFile.of().parse(new File(classesDir, 'org/kekrop/it/Target$Tail.class').readBytes())
assert signatureOf(tail) == 'Lorg/kekrop/it/Target<TT;>.Link;'

File loggerJar = findLoggerJar(localRepositoryPath)
assert loggerJar != null : "kekrop-logger jar not found under ${localRepositoryPath}"
def loader = new URLClassLoader(
        [classesDir.toURI().toURL(), loggerJar.toURI().toURL()] as URL[],
        ClassLoader.getPlatformClassLoader())

def records = new ArrayList<LogRecord>()
Handler capture = new Handler() {
    void publish(LogRecord record) { records.add(record) }
    void flush() {}
    void close() {}
}
Logger.getLogger("").addHandler(capture)
try {
    Class<?> target = Class.forName("org.kekrop.it.Target", true, loader)
    Class<?> nodeClass = Class.forName('org.kekrop.it.Target$Node', true, loader)
    def outer = target.getDeclaredConstructor().newInstance()
    def instance = nodeClass.getConstructor(target, Number).newInstance(outer, 7)
    assert nodeClass.getMethod("describe").invoke(instance) == "node 7"
    assert target.getMethod("local", CharSequence).invoke(null, "a") == "local a"
    assert target.getMethod("anonymous", Object).invoke(null, "b") == "anonymous b"
    Class<?> linkClass = Class.forName('org.kekrop.it.Target$Link', true, loader)
    Class<?> chainClass = Class.forName('org.kekrop.it.Target$Chain', true, loader)
    Class<?> tailClass = Class.forName('org.kekrop.it.Target$Tail', true, loader)
    assert linkClass.getField("next").genericType.typeName == 'org.kekrop.it.Target<T>$Link'
    assert chainClass.getMethod("head").genericReturnType.typeName == 'org.kekrop.it.Target<T>$Link'
    assert tailClass.genericSuperclass.typeName == 'org.kekrop.it.Target<T>$Link'
    def tailInstance = tailClass.getConstructor(target).newInstance(outer)
    assert tailClass.getMethod("kind").invoke(tailInstance) == "link"
    assert tailClass.getMethod("end").invoke(tailInstance) == "tail"

    ["describe()", "show()", "kind()", "end()"].each { name ->
        assert records.any { it.message.contains(name + " invoked") } :
                "no entry record for ${name}: ${records.collect { it.message }}"
    }
} finally {
    Logger.getLogger("").removeHandler(capture)
}

println "[kekrop-it] nested-type-variable oracle PASSED"
return true

/**
 * Finds the freshly-installed kekrop-logger jar in the isolated IT repository (skipping sources/javadoc
 * classifiers), so the woven Target.class can be loaded together with KekropLogger + LogLevel.
 */
File findLoggerJar(File repoRoot) {
    File dir = new File(repoRoot, "org/kekrop/framework/kekrop-logger")
    if (!dir.exists()) {
        return null
    }
    File found = null
    dir.eachFileRecurse { File f ->
        if (f.isFile() && f.name.startsWith("kekrop-logger-") && f.name.endsWith(".jar")
                && !f.name.contains("sources") && !f.name.contains("javadoc")) {
            found = f
        }
    }
    return found
}
