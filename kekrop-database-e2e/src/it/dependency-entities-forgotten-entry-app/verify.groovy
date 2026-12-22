/*
 * Pins DATABASE-E2E-DEPENDENCY-2, DATABASE-E2E-DEPENDENCY-7, DATABASE-E2E-SANDBOX-11.
 * Task #764 (defect #763). The sub-build is EXPECTED to FAIL (invoker.buildResult = failure). A bare failure would
 * pass on ANY cause, so this script pins it: the failing module is the ASSEMBLING module 'app', and the failure
 * names the forgotten rename ('rename-column') of the dependency's table 'kekrop_dep_gadget'. The exact wording of
 * the oracle's message is the existing one (DATABASE-HANDLER-ORACLE-5); only its trigger is new.
 */

File log = new File(basedir, "build.log")
assert log.exists() : "build.log not found at ${log}"

String text = log.getText("UTF-8")
assert text =~ /(?m)^\[INFO\]\s+app\s+\.+\s+FAILURE/ :
        "The build must fail in the assembling module 'app' - see build.log:\n" + text
assert text.contains("rename-column") :
        "The failure must carry the forgotten-entry oracle's rename-column suggestion - see build.log:\n" + text
assert text.contains("kekrop_dep_gadget") :
        "The failure must name the dependency's table 'kekrop_dep_gadget' - see build.log:\n" + text

println "[kekrop-it] ASSERTION PASSED: dependency-entities-forgotten-entry-app - the assembling module failed on its dependency's forgotten entry."
return true
