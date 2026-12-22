/*
 * Post-build oracle for the kekrop-logger-handler body-wrap acceptance sandbox.
 *
 * Proves the plugin's 'generate' goal, with kekrop-logger-handler on the plugin realm, actually wrapped
 * each @Loggable method by delegation. Two layers of assertions:
 *
 *  STRUCTURAL (read straight off disk with the Class-File API, no classloading):
 *    A. the injected static 'logger' field survives (still true after the body-wrap);
 *    B. for every wrapped method <name>, a <name>$original helper (the relocated original body) and a
 *       <name> wrapper both exist, and the helper is PRIVATE (@Loggable must not widen the public API);
 *    C. the rewritten class is JVM-valid via ClassFile.verify.
 *
 *  EXECUTIONAL (load the woven class in an isolated URLClassLoader and invoke it):
 *    D1. non-void instance (greet)   -> returns identically, logs entry+Args and exit+Returned;
 *    D2. void instance (touch)       -> the relocated body's side effect happens, entry+exit both log,
 *                                       and the exit record carries the duration (duration defaults to true);
 *    D3. static non-void (addStatic) -> Owner.<name>$original forwarding works, args logged;
 *    D4. throwing body (boom)        -> the exception propagates UNCHANGED and the exit log still fires;
 *    D5. level=SEVERE + duration=false (severe)
 *                                    -> every record carries the annotation's level, and NO record carries
 *                                       an execution time.
 *
 * NOTE ON ARGUMENT NAMES (not a bug — the framework's contract):
 *   @Loggable(args = true) logs POSITIONAL parameter names — 'arg0', 'arg1', ... — never the source
 *   names ('name', 'a', 'b'). kekrop-bytecode's read side DELIBERATELY does not read the MethodParameters
 *   attribute; it always synthesizes positional names when building the model from bytecode
 *   (MethodModelVisitor.getResult: new KekropMethodParameterBuilder("arg" + position, ...), same in
 *   ClassModelVisitor for constructors — see BYTECODE-METHODS-7). The handler faithfully logs the
 *   names the model carries, so 'arg0' is the honest, correct output. Compiling this sandbox with
 *   -parameters would NOT change it: the attribute is never read. Logging real source names would take
 *   a kekrop-bytecode read-side slice, not a handler change. See fact LOGGER-HANDLER-ARGUMENTS-5.
 *
 * FACT MAP (docs/kekrop-logger-handler):
 *   LOGGER-HANDLER-HELPER-1     (B)  every <name>$original helper is private, static-ness kept;
 *   LOGGER-HANDLER-ARGUMENTS-4  (D1, D3) args = true logs positional arg0, arg1, never source names;
 *   LOGGER-HANDLER-WRAPPER-4    (D1-D5) return value, side effect, propagated exception, static forwarding
 *                                        and level/duration honored, with the original body still running;
 *   LOGGER-HANDLER-WRAPPER-8    (D2, D5) the exit record carries 'execution time: <n>ms' by default and none
 *                                        with duration = false.
 *
 * A thrown AssertionError fails the invoker build.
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



import java.lang.reflect.InvocationTargetException
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger

File classesDir = new File(basedir, "target/classes")
File classFile = new File(classesDir, "org/kekrop/it/Target.class")
assert classFile.exists() : "Compiled Target.class not found at ${classFile} - the plugin build did not run"

byte[] bytes = classFile.readBytes()
def model = ClassFile.of().parse(bytes)
def methods = model.methods().collect { [name: it.methodName().stringValue(), desc: it.methodType().stringValue(), access: it.flags().flagsMask()] }
def fields = model.fields().collect { [name: it.fieldName().stringValue(), desc: it.fieldType().stringValue(), access: it.flags().flagsMask()] }

def wrappedMethods = ["greet", "touch", "addStatic", "boom", "severe", "join"]

// ---- (A) The injected logger field must still be present (unchanged by the body-wrap). ----
def loggerField = fields.find { it.name == "logger" }
assert loggerField != null :
        "Target.class lost its injected 'logger' field. Fields present: " +
        fields.collect { it.name + " " + it.desc }
assert loggerField.desc == "Lorg/kekrop/logger/KekropLogger;" :
        "The 'logger' field has the wrong type: " + loggerField.desc
assert (loggerField.access & ClassFile.ACC_STATIC) != 0 : "logger field must be static"
assert (loggerField.access & ClassFile.ACC_FINAL) != 0 : "logger field must be final"
assert (loggerField.access & ClassFile.ACC_PRIVATE) != 0 : "logger field must be private"

// ---- (B) Each wrapped method has both a <name>$original helper and a <name> wrapper, and every
//          helper is PRIVATE. ----
//
// The ACC_PRIVATE assert is the point of the slice: @Loggable must NOT widen Target's published API.
// The relocation copies the original's access level verbatim, so an unnarrowed helper would add one new
// externally callable, reflection-visible method per annotated method. The handler narrows it to private,
// and that narrowing actually reaches the class file — the model→copier
// channel carries OpaqueMethodTarget(name, access) and collectOpaqueSources derives the target access from
// the MODEL, instead of re-emitting the source class file's bitset. This is the only place the whole chain
// (handler narrows → channel carries → OpaqueBodyCopier emits) is proven on a really woven class.
def methodNames = methods.collect { it.name } as Set
wrappedMethods.each { m ->
    assert methodNames.contains(m) :
            "wrapper method '${m}' is missing. Methods present: ${methodNames}"
    assert methodNames.contains(m + '$original') :
            "relocated helper '${m}\$original' is missing. Methods present: ${methodNames}"
    def helper = methods.find { it.name == m + '$original' }
    assert (helper.access & ClassFile.ACC_PRIVATE) != 0 :
            "relocated helper '${m}\$original' must be PRIVATE — @Loggable may not widen the woven class's " +
            "published API — but its access was 0x${Integer.toHexString(helper.access)}"
}

// ---- (C) The rewritten class must satisfy the JVM specification. ----
List<String> verifyErrors = verifyClass(bytes, classesDir.toURI().toURL())
assert verifyErrors.isEmpty() :
        "The JVM verifier reported bytecode problems in the woven Target.class:\n" + verifyErrors.join("\n")

// ---- (D) Execution: load the woven class and invoke every shape. ----
File loggerJar = findLoggerJar(localRepositoryPath)
assert loggerJar != null && loggerJar.exists() :
        "kekrop-logger jar not found under isolated repo ${localRepositoryPath} - cannot load Target"

// Parent = platform classloader so KekropLogger resolves NEITHER slf4j nor log4j and takes its JUL fallback,
// which the capturing handler below observes. Target + KekropLogger + LogLevel all load from these two URLs.
def loader = new URLClassLoader(
        [classesDir.toURI().toURL(), loggerJar.toURI().toURL()] as URL[],
        ClassLoader.getPlatformClassLoader())

// Attach a capturing handler to the Target's named JUL logger. The named Logger is a LogManager singleton,
// so the KekropLogger created inside Target (Logger.getLogger("org.kekrop.it.Target")) logs to this very
// instance; adding the handler before class init guarantees every emitted record is captured.
def records = new ArrayList<LogRecord>()
Logger julLogger = Logger.getLogger("org.kekrop.it.Target")
julLogger.setUseParentHandlers(false)
julLogger.setLevel(Level.ALL)
Handler capture = new Handler() {
    void publish(LogRecord record) { records.add(record) }
    void flush() {}
    void close() {}
}
capture.setLevel(Level.ALL)
julLogger.addHandler(capture)

Class<?> targetClass = Class.forName("org.kekrop.it.Target", true, loader)
def instance = targetClass.getDeclaredConstructor().newInstance()
def messages = { records.collect { it.message } }

// (D1) non-void instance + args + result: returns identically; entry logs Args, exit logs Returned.
// The arg is logged as 'arg0', not 'name' — positional names are the contract (see the header note).
records.clear()
def greetRet = targetClass.getMethod("greet", String).invoke(instance, "World")
assert greetRet == "Hello, World" : "greet() must return identically, but returned: ${greetRet}"
assert messages().any { it.contains("Target.greet() invoked") && it.contains("Args:") && it.contains("arg0=World") } :
        "greet() must log an entry record with Args including arg0=World, but logs were: ${messages()}"
assert messages().any { it.contains("Target.greet()") && it.contains("Returned:") && it.contains("Hello, World") } :
        "greet() must log an exit record with the Returned value, but logs were: ${messages()}"

// (D2) void instance: the relocated body's side effect happens; entry+exit both fire.
records.clear()
targetClass.getMethod("touch", int.class).invoke(instance, 42)
def lastTouched = targetClass.getField("lastTouched").get(instance)
assert lastTouched == 42 : "touch()'s relocated body must still run (lastTouched), but was: ${lastTouched}"
assert messages().any { it.contains("Target.touch() invoked") } :
        "touch() must log an entry record, but logs were: ${messages()}"
assert records.size() >= 2 :
        "void touch() must log both an entry and a finally-exit record, but logs were: ${messages()}"
// duration = true (the @Loggable default): the exit record must carry the measured execution time. This is
// the only place the whole duration chain is proven on a really woven class — the handler emitting the
// nanoTime() subtraction and KekropLogger rendering it as milliseconds are each unit-tested, but only their
// SEAM shows up here.
assert messages().any { it ==~ /.*Target\.touch\(\) execution time: \d+ms.*/ } :
        "touch()'s exit record must carry the duration (@Loggable duration defaults to true), " +
        "but logs were: ${messages()}"

// (D3) static non-void + args: static forwarding works; args logged.
// addStatic(int a, int b) logs positionally: 'arg0'/'arg1', not 'a'/'b' (see the header note). The
// POSITIONS still prove forwarding order — arg0 must carry 2 and arg1 must carry 3, not the reverse.
records.clear()
def sum = targetClass.getMethod("addStatic", int.class, int.class).invoke(null, 2, 3)
assert sum == 5 : "static addStatic(2,3) must return 5, but returned: ${sum}"
assert messages().any { it.contains("Target.addStatic() invoked") && it.contains("arg0=2") && it.contains("arg1=3") } :
        "addStatic() must log an entry record with forwarded args arg0=2, arg1=3, but logs were: ${messages()}"

// (D4) throwing body: the exception propagates unchanged; the exit log still fires (finally).
records.clear()
def thrown = null
try {
    targetClass.getMethod("boom").invoke(instance)
} catch (InvocationTargetException e) {
    thrown = e.cause
}
assert thrown != null : "boom() must propagate its exception, but nothing was thrown"
assert thrown.class.name == "java.lang.IllegalStateException" :
        "boom()'s exception type must be unchanged, but was: ${thrown?.class?.name}"
assert thrown.message == "boom" : "boom()'s exception message must be unchanged, but was: ${thrown?.message}"
assert messages().any { it.contains("Target.boom() invoked") } :
        "boom() must log an entry record, but logs were: ${messages()}"
assert records.size() >= 2 :
        "boom()'s finally-exit log must still fire on the exception path, but logs were: ${messages()}"

// (D5) level=SEVERE + duration=false honored: every record carries the annotation's level, and NO record
//      carries an execution time — the negative half of the duration contract (D2 asserts the positive half).
records.clear()
def sev = targetClass.getMethod("severe").invoke(instance)
assert sev == "sev" : "severe() must return identically, but returned: ${sev}"
assert !records.isEmpty() : "severe() must emit at least one log record"
assert records.every { it.level == Level.SEVERE } :
        "severe()'s log level must honor @Loggable(level=SEVERE), but levels were: ${records.collect { it.level }}"
assert messages().every { !it.contains("execution time:") } :
        "severe() is annotated duration=false, so NO record may carry an execution time, " +
        "but logs were: ${messages()}"

// (E) BYTECODE-GAPS-2: the wrapper of a varargs method stays varargs, and the test class compiled against
//     the woven Target, passing several arguments, runs.
def join = methods.find { it.name == "join" }
assert (join.access & ClassFile.ACC_VARARGS) != 0 :
        "the wrapper 'join' lost ACC_VARARGS; its access is 0x${Integer.toHexString(join.access)}"
def testLoader = new URLClassLoader(
        [new File(basedir, "target/test-classes").toURI().toURL()] as URL[], loader)
def joined = Class.forName("org.kekrop.it.VarargsCaller", true, testLoader).getMethod("call").invoke(null)
assert joined == "a+b+c" : "VarargsCaller.call() must return a+b+c, but returned: ${joined}"

println "[kekrop-it] body-wrap oracle PASSED: logger field kept; every method has a PRIVATE " +
        "<name>\$original + a wrapper; ClassFile.verify-valid; void/non-void/static/instance/exception all " +
        "log and return/propagate identically; args/duration/result/level honored (duration asserted both " +
        "on and off)."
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
