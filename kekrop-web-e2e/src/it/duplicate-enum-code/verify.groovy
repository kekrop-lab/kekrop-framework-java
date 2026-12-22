// Pins WEB-E2E-FAILFAST-7.
/*
 * Post-build oracle for the duplicate-enum-code fail-fast sandbox.
 *
 * The sub-build is EXPECTED to FAIL (invoker.buildResult = failure): the web handler rejects the enum whose
 * constants SLEIGHT and CARD_TRICK share the code "trick". This script pins the failure to that cause.
 */

File log = new File(basedir, "build.log")
assert log.exists() : "build.log not found at ${log} - the invoker did not capture the sub-build output"

String text = log.getText("UTF-8")
String expected = "enum org.kekrop.it.web.bad.Trick: constants SLEIGHT and CARD_TRICK have the same code 'trick'"
assert text.contains(expected) :
        "The build failed, but NOT with the expected duplicate-code RouteTableException (" + expected + "). " +
        "The failure was for some other reason - see build.log."

println "[kekrop-it] ASSERTION PASSED: duplicate-enum-code - the build failed fast with the expected " +
        "duplicate-code rejection."
return true
