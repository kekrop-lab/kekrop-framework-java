/*
 * Pins DATABASE-E2E-EVOLUTION-11.
 *
 * Post-build oracle for the schema-evolution-forgotten-entry-app fail-fast sandbox (Issue #479 SE.7 #533,
 * SE.9 #535).
 *
 * The sub-build is EXPECTED to FAIL (invoker.buildResult = failure): SeEvoForgottenAccount has renamed the
 * sealed v1.yaml's own 'status' column to 'state' with no covering change-log entry. A bare
 * buildResult=failure would pass on ANY failure, so this script pins the failure to the intended cause: it
 * greps the captured build.log for the ForgottenEntryOracle's own suggested change-log entry text.
 */

File log = new File(basedir, "build.log")
assert log.exists() : "build.log not found at ${log} - the invoker did not capture the sub-build output"

String text = log.getText("UTF-8")
assert text.contains("rename-column") :
        "The build failed, but the log does not name a 'rename-column' suggestion - see build.log for the " +
        "actual failure reason:\n" + text
assert text.contains("se_evo_forgotten_account") :
        "The failure must name the affected table 'se_evo_forgotten_account' - see build.log:\n" + text

println "[kekrop-it] ASSERTION PASSED: schema-evolution-forgotten-entry-app - the build failed fast with " +
        "the forgotten-entry oracle's own suggested rename-column entry text."
return true
