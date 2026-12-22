// Pins WEB-E2E-FAILFAST-8.
/*
 * Post-build oracle for the non-record-variant fail-fast sandbox.
 *
 * The sub-build is EXPECTED to FAIL (invoker.buildResult = failure): the web handler rejects the @Variants union
 * Shape because its permitted subtype Circle is a class, not a record. This script pins the failure to that cause.
 */

File log = new File(basedir, "build.log")
assert log.exists() : "build.log not found at ${log} - the invoker did not capture the sub-build output"

String text = log.getText("UTF-8")
String expected = "@Variants type org.kekrop.it.web.badvariant.Shape: the permitted subtype " +
        "org.kekrop.it.web.badvariant.Circle is not a record; a variant is a record, never a class or a " +
        "sub-interface (WEB-HANDLER-VARIANTS-3)"
assert text.contains(expected) :
        "The build failed, but NOT with the expected non-record-variant RouteTableException (" + expected + "). " +
        "The failure was for some other reason - see build.log."

println "[kekrop-it] ASSERTION PASSED: non-record-variant - the build failed fast with the expected " +
        "non-record rejection."
return true
