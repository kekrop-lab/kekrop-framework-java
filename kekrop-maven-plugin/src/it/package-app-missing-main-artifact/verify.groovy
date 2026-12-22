/*
 * Pins MAVEN-PLUGIN-PACKAGING-5.
 *
 * Post-build oracle for the Task #557 package-app-missing-main-artifact fail-fast sandbox.
 *
 * The sub-build is EXPECTED to FAIL (invoker.buildResult = failure): 'kekrop:package-app' is invoked
 * directly, before the 'package' phase ever runs maven-jar-plugin, so there is no main artifact file to
 * copy. A bare buildResult=failure would pass on ANY failure, so this script pins the failure to the
 * intended cause: it greps the captured build.log for the exact message KekropPackageAppMojo emits when
 * it finds no main artifact file.
 */

File log = new File(basedir, "build.log")
assert log.exists() : "build.log not found at ${log} - the invoker did not capture the sub-build output"

String text = log.getText("UTF-8")
assert text.contains("found no main artifact file to copy") :
        "The build failed, but NOT with the expected missing-main-artifact MojoExecutionException. The " +
        "failure was for some other reason - see build.log."

println "[kekrop-it] ASSERTION PASSED: package-app-missing-main-artifact - the build failed fast with the " +
        "expected missing-main-artifact MojoExecutionException when run before 'package'."
return true
