/*
 * Pins MAVEN-PLUGIN-GENERATE-8.
 *
 * Post-build oracle for the generate-missing-output-dir no-op sandbox.
 *
 * The sub-build is EXPECTED to SUCCEED (invoker.buildResult = success): 'kekrop:generate' is invoked
 * directly, before maven-compiler-plugin ever creates target/classes, so the compiled output directory is
 * absent. The goal must log one info line naming the directory and saying there is nothing to weave, and
 * must not run the pipeline: no engine run, no pristine or index output is written.
 */

File outputDirectory = new File(basedir, "target/classes")
assert !outputDirectory.exists() : "target/classes exists at ${outputDirectory} - either the sandbox no " +
        "longer models a project with no compiled output directory or generate created it"

File log = new File(basedir, "build.log")
assert log.exists() : "build.log not found at ${log} - the invoker did not capture the sub-build output"

String text = log.getText("UTF-8")
assert !text.contains("Kekrop code generation failed") :
        "generate failed with 'Kekrop code generation failed' on a project with no compiled output " +
        "directory; MAVEN-PLUGIN-GENERATE-8 requires a no-op that succeeds. See build.log."
assert !text.contains("failed to walk classes directory") :
        "generate tried to walk the missing classes directory; the pipeline must not run. See build.log."

assert text.split("\\R").any { String line ->
    line.contains("[INFO]") && line.contains("nothing to weave") && line.contains("target")
} : "build.log carries no [INFO] line naming the missing output directory and saying there is nothing " +
        "to weave (MAVEN-PLUGIN-GENERATE-8)."

File target = new File(basedir, "target")
if (target.exists()) {
    List<String> written = []
    target.eachFileRecurse { File f ->
        String n = f.name.toLowerCase()
        if (n.contains("pristine") || n.contains("index")) {
            written << f.path
        }
    }
    assert written.isEmpty() : "generate wrote pristine/index output despite having nothing to weave: ${written}"
}

println "[kekrop-it] ASSERTION PASSED: generate-missing-output-dir - the build succeeded with a " +
        "nothing-to-weave info line and wrote no pristine/index output."
return true
