/*
 * Pins MAVEN-PLUGIN-PACKAGING-4.
 *
 * Post-build oracle for the Task #557 package-app-non-jar-packaging fail-fast sandbox.
 *
 * The sub-build is EXPECTED to FAIL (invoker.buildResult = failure): this project's packaging is 'pom',
 * which KekropPackageAppMojo must reject before touching any artifact. A bare buildResult=failure would
 * pass on ANY failure, so this script pins the failure to the intended cause: it greps the captured
 * build.log for the exact message KekropPackageAppMojo emits when the packaging is not 'jar'.
 */

File log = new File(basedir, "build.log")
assert log.exists() : "build.log not found at ${log} - the invoker did not capture the sub-build output"

String text = log.getText("UTF-8")
assert text.contains("only supports 'jar' packaging") :
        "The build failed, but NOT with the expected non-jar-packaging MojoExecutionException. The " +
        "failure was for some other reason - see build.log."
assert text.contains("'pom'") :
        "The rejection message did not name the project's actual packaging ('pom') - see build.log."

println "[kekrop-it] ASSERTION PASSED: package-app-non-jar-packaging - the build failed fast with the " +
        "expected non-jar-packaging MojoExecutionException, naming the actual packaging."
return true
