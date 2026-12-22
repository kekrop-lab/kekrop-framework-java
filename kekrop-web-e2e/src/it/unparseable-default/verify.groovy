// Pins WEB-E2E-FAILFAST-2.
/*
 * Post-build oracle for the unparseable-default fail-fast sandbox.
 *
 * The sub-build is EXPECTED to FAIL (invoker.buildResult = failure): RouteTableBuilder rejects the
 * unparseable @Query(def = "abc") default value. This script pins the failure to the intended cause.
 */

File log = new File(basedir, "build.log")
assert log.exists() : "build.log not found at ${log} - the invoker did not capture the sub-build output"

String text = log.getText("UTF-8")
assert text.contains("does not parse into type") :
        "The build failed, but NOT with the expected unparseable-default RouteTableException. " +
        "The failure was for some other reason - see build.log."

println "[kekrop-it] ASSERTION PASSED: unparseable-default - the build failed fast with the expected " +
        "default-value-parse rejection."
return true
