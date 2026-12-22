/*
 * Pins MAVEN-PLUGIN-CONFIG-12.
 *
 * Post-build oracle for the Task #522 broken-config-descriptor fail-fast sandbox.
 *
 * The sub-build is EXPECTED to FAIL (invoker.buildResult = failure): the project's own
 * META-INF/kekrop/config-descriptor.properties ships a present-but-invalid descriptor (the 'alpha.greeting'
 * key is missing its required 'description' field), so KekropConfigExampleMojo rejects it. A bare
 * buildResult=failure would pass on ANY failure, so this script pins the failure to the intended cause: it
 * greps the captured build.log for the exact message KekropConfigExampleMojo emits when it wraps the
 * reader's KekropLifecycleException:
 *
 *     "Kekrop found an invalid config-key descriptor on the application's runtime classpath"
 *
 * A thrown AssertionError fails the invoker run (i.e. the "expected failure" is not accepted unless it is
 * the descriptor rejection).
 */

File log = new File(basedir, "build.log")
assert log.exists() : "build.log not found at ${log} - the invoker did not capture the sub-build output"

String text = log.getText("UTF-8")
assert text.contains("Kekrop found an invalid config-key descriptor on the application's runtime classpath") :
        "The build failed, but NOT with the expected 'invalid config-key descriptor' MojoExecutionException. " +
        "The failure was for some other reason - see build.log."

// Names the offending key, proving the underlying reader message (not just the Mojo's own wrapper text)
// reached the build log too.
assert text.contains("alpha.greeting") :
        "The build failed, but the log does not name the offending key 'alpha.greeting' - see build.log."

println "[kekrop-it] ASSERTION PASSED: broken-config-descriptor - the build failed fast with the expected " +
        "'invalid config-key descriptor' MojoExecutionException from KekropConfigExampleMojo."
return true
