// Pins WEB-E2E-FAILFAST-3.
/*
 * Post-build oracle for the non-static-handler fail-fast sandbox.
 *
 * The sub-build is EXPECTED to FAIL (invoker.buildResult = failure): RouteTableBuilder rejects the
 * non-static @Get method. This script pins the failure to the intended cause.
 */

File log = new File(basedir, "build.log")
assert log.exists() : "build.log not found at ${log} - the invoker did not capture the sub-build output"

String text = log.getText("UTF-8")
assert text.contains("a route handler method must be static") :
        "The build failed, but NOT with the expected non-static-handler RouteTableException. " +
        "The failure was for some other reason - see build.log."

println "[kekrop-it] ASSERTION PASSED: non-static-handler - the build failed fast with the expected " +
        "non-static-handler-method rejection."
return true
