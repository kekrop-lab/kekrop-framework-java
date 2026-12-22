/*
 * Pins MAVEN-PLUGIN-DISCOVERY-16.
 *
 * Post-build oracle for the E8.5 broken-descriptor fail-fast sandbox.
 *
 * The sub-build is EXPECTED to FAIL (invoker.buildResult = failure): the single dependency ships a
 * present-but-invalid META-INF/kekrop/handler.properties, so KekropMojo rejects it. A bare buildResult=failure
 * would pass on ANY failure, so this script pins the failure to the intended cause: it greps the captured
 * build.log for the exact message KekropMojo emits when it wraps the scanner's HandlerDescriptorException:
 *
 *     "Kekrop found an invalid handler descriptor on the project's dependencies"
 *
 * A thrown AssertionError fails the invoker run (i.e. the "expected failure" is not accepted unless it is the
 * descriptor rejection).
 */

File log = new File(basedir, "build.log")
assert log.exists() : "build.log not found at ${log} - the invoker did not capture the sub-build output"

String text = log.getText("UTF-8")
assert text.contains("Kekrop found an invalid handler descriptor on the project's dependencies") :
        "The build failed, but NOT with the expected 'invalid handler descriptor' MojoExecutionException. " +
        "The failure was for some other reason - see build.log."

println "[kekrop-it] ASSERTION PASSED: broken-descriptor - the build failed fast with the expected " +
        "'invalid handler descriptor' MojoExecutionException from KekropMojo."
return true
