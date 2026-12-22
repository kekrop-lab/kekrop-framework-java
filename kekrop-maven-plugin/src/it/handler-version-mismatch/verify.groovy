/*
 * Pins MAVEN-PLUGIN-DISCOVERY-17 and MAVEN-PLUGIN-DISCOVERY-18.
 *
 * The sub-build is EXPECTED to FAIL: the dependency's descriptor names
 * org.kekrop.framework:kekrop-database-handler:0.0.1, which differs from the plugin's own version. The
 * failure must be the version check, and it must fire BEFORE handler resolution, so the resolver's
 * "could not resolve handler artifact" error must be absent from the log.
 */

File log = new File(basedir, "build.log")
assert log.exists() : "build.log not found at ${log} - the invoker did not capture the sub-build output"

String text = log.getText("UTF-8")
assert text.contains("Kekrop version mismatch") :
        "The build failed, but NOT with the expected 'Kekrop version mismatch' MojoExecutionException - see build.log."
assert text.contains("org.kekrop.framework:kekrop-database-handler:0.0.1") :
        "The mismatch message does not name the handler GAV."
assert !text.contains("could not resolve handler artifact") :
        "The resolver ran before the version check: an unresolvable-handler error is present."

println "[kekrop-it] ASSERTION PASSED: handler-version-mismatch - the build failed with 'Kekrop version mismatch' " +
        "before any handler resolution."
return true
