// Pins WEB-E2E-FAILFAST-4.
/*
 * Post-build oracle for the mutable-static-field fail-fast sandbox.
 *
 * The sub-build is EXPECTED to FAIL (invoker.buildResult = failure): RouteTableBuilder rejects the
 * mutable static field on the controller. This script pins the failure to the intended cause.
 */

File log = new File(basedir, "build.log")
assert log.exists() : "build.log not found at ${log} - the invoker did not capture the sub-build output"

String text = log.getText("UTF-8")
assert text.contains("declares a mutable (non-final) static field") :
        "The build failed, but NOT with the expected mutable-static-field RouteTableException. " +
        "The failure was for some other reason - see build.log."

println "[kekrop-it] ASSERTION PASSED: mutable-static-field - the build failed fast with the expected " +
        "mutable-static-field rejection."
return true
