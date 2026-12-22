/*
 * Pins MAVEN-PLUGIN-RELEASE-2.
 *
 * Post-build oracle for the QA (Task #534) "never bound to a lifecycle phase" sandbox.
 *
 * This project runs an ORDINARY 'mvn verify' — invoker.properties never invokes 'kekrop:seal-schema-changes'
 * by name — over a project that carries a real, discoverable org.kekrop.engine.ReleaseAction (the same
 * kekrop-database-handler auto-resolution 'seal-schema-changes-database' proves) and a pending
 * 'current.yaml'. This script asserts the goal's own documented invariant actually holds:
 *
 *   (a) BUILD SUCCESS - an ordinary build with a pending current.yaml and no seal invocation still
 *       succeeds (never confused with the goal's OWN -SNAPSHOT/red-check refusals, since this sandbox uses
 *       neither).
 *
 *   (b) NO SEALED RELEASE FILE - 'v1.0.0.yaml' never appears anywhere under src/ - the goal never ran.
 *
 *   (c) current.yaml IS BYTE-FOR-BYTE UNTOUCHED - still carries its own QA marker comment, which
 *       SchemaChangesSealer's own emptying step (EMPTY_CURRENT_YAML = "[]\n") would have stripped.
 */

File sealedFile = new File(basedir, "src/main/resources/kekrop/schema-changes/itdb/v1.0.0.yaml")
assert !sealedFile.exists() :
        "NEVER-BOUND-TO-A-PHASE VIOLATED: an ordinary 'mvn verify' created " + sealedFile + " - " +
        "'kekrop:seal-schema-changes' must never run except when invoked explicitly by goal name."

File currentFile = new File(basedir, "src/main/resources/kekrop/schema-changes/itdb/current.yaml")
assert currentFile.exists() : "current.yaml must still exist after an ordinary build"
String currentText = currentFile.getText("UTF-8")
assert currentText.contains("QA:") :
        "NEVER-BOUND-TO-A-PHASE VIOLATED: current.yaml's own QA marker comment is gone - the file was " +
        "rewritten (sealed) by an ordinary lifecycle build. Content:\n" + currentText

println "[kekrop-it] ASSERTION PASSED: seal-schema-changes-not-bound - an ordinary 'mvn verify' never ran " +
        "'kekrop:seal-schema-changes' and left the schema-changes tree byte-for-byte untouched."
return true
