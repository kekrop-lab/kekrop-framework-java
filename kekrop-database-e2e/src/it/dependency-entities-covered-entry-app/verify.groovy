/*
 * Pins DATABASE-E2E-DEPENDENCY-3, DATABASE-E2E-SANDBOX-11.
 * Task #764 (defect #763). The build itself succeeding is the invoker's own check. This script pins the INFO line
 * of DATABASE-HANDLER-ORACLE-1: printed for the database with no sealed release ('dep_pending') and NOT for
 * 'dep_model' (sealed v1.0), because the covered check must really have run against a sealed release.
 */

File log = new File(basedir, "build.log")
assert log.exists() : "build.log not found at ${log}"

String text = log.getText("UTF-8")
assert text.contains("schema-changes: database 'dep_pending' has no sealed release yet") :
        "The unreleased database 'dep_pending' must get the vacuous INFO line - see build.log:\n" + text
assert !text.contains("schema-changes: database 'dep_model' has no sealed release yet") :
        "The released database 'dep_model' must NOT get the vacuous INFO line - see build.log:\n" + text

println "[kekrop-it] ASSERTION PASSED: dependency-entities-covered-entry-app - the vacuous INFO line names only the unreleased database."
return true
