// Pins LOGGER-HANDLER-REJECTION-6.
/*
 * Post-build oracle for the helper-name clash sandbox.
 *
 * The sub-build is EXPECTED to FAIL (invoker.buildResult = failure). A bare buildResult=failure would pass on
 * ANY failure, so this script pins the failure to the intended cause: the captured build.log must name the
 * clashing helper work$original.
 */

File log = new File(basedir, "build.log")
assert log.exists() : "build.log not found at ${log} - the invoker did not capture the sub-build output"

String text = log.getText("UTF-8")
assert text.contains('work$original') :
        'The build failed, but NOT with a rejection naming work$original. ' +
        "The failure was for some other reason - see build.log."

println "[kekrop-it] ASSERTION PASSED: logger-helper-clash - the build failed fast on the taken helper name."
return true
