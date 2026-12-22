// Pins WEB-E2E-FAILFAST-1.
/*
 * Post-build oracle for the duplicate-route fail-fast sandbox, same shape as
 * kekrop-maven-plugin/src/it/broken-descriptor/verify.groovy.
 *
 * The sub-build is EXPECTED to FAIL (invoker.buildResult = failure): OpenApiFragmentGenerator rejects the
 * duplicate GET /dup declaration. A bare buildResult=failure would pass on ANY failure, so this script
 * pins the failure to the intended cause: it greps the captured build.log for the exact message prefix
 * OpenApiFragmentGenerator emits ("duplicate route GET /dup").
 */

File log = new File(basedir, "build.log")
assert log.exists() : "build.log not found at ${log} - the invoker did not capture the sub-build output"

String text = log.getText("UTF-8")
assert text.contains("duplicate route GET /dup") :
        "The build failed, but NOT with the expected duplicate-route RouteTableException. " +
        "The failure was for some other reason - see build.log."

println "[kekrop-it] ASSERTION PASSED: duplicate-route - the build failed fast with the expected " +
        "duplicate (verb, path) rejection."
return true
