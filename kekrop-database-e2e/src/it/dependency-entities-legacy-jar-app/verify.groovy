/*
 * Pins DATABASE-E2E-DEPENDENCY-6, DATABASE-E2E-DEPENDENCY-7, DATABASE-E2E-SANDBOX-11.
 * Task #764 (defect #763). The sub-build is EXPECTED to FAIL. The failing module is the assembling module 'app', and
 * ONE [ERROR] line carries the contract of DATABASE-HANDLER-MODEL-6: it names the dependency artifact 'legacy-module',
 * says it ships no table model description, and gives the fix (Rebuild that artifact).
 */

File log = new File(basedir, "build.log")
assert log.exists() : "build.log not found at ${log}"

String text = log.getText("UTF-8")
assert text =~ /(?m)^\[INFO\]\s+app\s+\.+\s+FAILURE/ :
        "The build must fail in the assembling module 'app' - see build.log:\n" + text

List<String> errors = text.readLines().findAll { it.startsWith("[ERROR]") }
assert errors.any {
    it.contains("legacy-module") && it.contains("ships no table model description") && it.contains("Rebuild")
} : "One [ERROR] line must name 'legacy-module', say it ships no table model description and give the rebuild hint - see build.log:\n" + text

println "[kekrop-it] ASSERTION PASSED: dependency-entities-legacy-jar-app - the build failed naming the dependency without a model description and the fix."
return true
