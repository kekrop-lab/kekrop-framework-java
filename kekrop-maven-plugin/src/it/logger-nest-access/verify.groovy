/*
 * Runs the application the plugin wrote, in its own JVM, and checks that the private access between the
 * outer class and its member, local and anonymous classes works in both directions.
 *
 * FACT MAP: BYTECODE-NESTING-5 (private access within the nest), BYTECODE-NESTING-6 (enclosing method),
 *           ENGINE-RELOCATION-2 (the enclosing method is the wrapper).
 */
import java.lang.classfile.ClassFile

File classesDir = new File(basedir, "target/classes")
File targetFile = new File(classesDir, "org/kekrop/it/Target.class")
assert targetFile.exists()
assert ClassFile.of().parse(targetFile.readBytes()).methods().any { it.methodName().stringValue() == 'run$original' } :
        "the plugin did not wrap Target.run()"

File loggerJar = null
new File(localRepositoryPath, "org/kekrop/framework/kekrop-logger").eachFileRecurse { File f ->
    if (f.isFile() && f.name.startsWith("kekrop-logger-") && f.name.endsWith(".jar")
            && !f.name.contains("sources") && !f.name.contains("javadoc")) {
        loggerJar = f
    }
}
assert loggerJar != null : "kekrop-logger jar not found under ${localRepositoryPath}"

String javaBinary = new File(System.getProperty("java.home"), "bin/java").absolutePath
String classPath = classesDir.absolutePath + File.pathSeparator + loggerJar.absolutePath
Process process = [javaBinary, "-cp", classPath, "org.kekrop.it.Target"].execute()
StringBuilder out = new StringBuilder()
StringBuilder err = new StringBuilder()
process.waitForProcessOutput(out, err)

assert process.exitValue() == 0 : "the application failed:\n${err}"
assert out.toString().contains("RESULT=3mw214w15w1|run|run") : "unexpected output:\n${out}\n${err}"
return true
