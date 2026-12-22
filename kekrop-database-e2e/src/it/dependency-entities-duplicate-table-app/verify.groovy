/*
 * Pins DATABASE-E2E-DEPENDENCY-5, DATABASE-E2E-DEPENDENCY-7, DATABASE-E2E-SANDBOX-11.
 * Task #764 (defect #763). The sub-build is EXPECTED to FAIL. The failing module is the assembling module 'app', and
 * ONE [ERROR] line carries the contract of DATABASE-HANDLER-MODEL-5: the physical table 'kekrop_dep_gadget' and BOTH
 * origins (the dependency entity-a and the dependency entity-b). The surrounding wording is not pinned.
 */

File log = new File(basedir, "build.log")
assert log.exists() : "build.log not found at ${log}"

String text = log.getText("UTF-8")
assert text =~ /(?m)^\[INFO\]\s+app\s+\.+\s+FAILURE/ :
        "The build must fail in the assembling module 'app' - see build.log:\n" + text

List<String> errors = text.readLines().findAll { it.startsWith("[ERROR]") }
assert errors.any { it.contains("'kekrop_dep_gadget'") && it.contains("entity-a") && it.contains("entity-b") } :
        "One [ERROR] line must name the table 'kekrop_dep_gadget' and both origins entity-a and entity-b - see build.log:\n" + text

println "[kekrop-it] ASSERTION PASSED: dependency-entities-duplicate-table-app - the build failed naming the table and both modules."
return true
