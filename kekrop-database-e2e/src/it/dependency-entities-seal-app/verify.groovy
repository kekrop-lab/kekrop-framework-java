/*
 * Pins DATABASE-E2E-DEPENDENCY-4, DATABASE-E2E-SANDBOX-11.
 * Task #764 (defect #763). The seal goal succeeds on the defective code too (it writes an EMPTY snapshot), so the
 * build result alone proves nothing: this script reads the sealed file and requires the dependency entity's
 * prefixed table in its snapshot.
 */

File sealed = new File(basedir, "app/src/main/resources/kekrop/schema-changes/dep_model/v1.0.yaml")
assert sealed.exists() : "The seal goal did not write ${sealed}"

String text = sealed.getText("UTF-8")
assert text.contains("kekrop_dep_gadget:") :
        "The sealed snapshot must contain the dependency entity's table 'kekrop_dep_gadget':\n" + text

println "[kekrop-it] ASSERTION PASSED: dependency-entities-seal-app - the sealed snapshot contains the dependency entity's table."
return true
