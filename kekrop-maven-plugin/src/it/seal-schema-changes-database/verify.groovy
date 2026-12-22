/*
 * Pins MAVEN-PLUGIN-RELEASE-4.
 *
 * Post-build oracle for the Issue #479 SE.8 (Task #534) "discovers and runs a contributed action" sandbox.
 *
 * The sandbox declares ONLY the light kekrop-database; the plugin auto-resolves kekrop-database-handler off
 * its descriptor, whose ONE contributed org.kekrop.engine.ReleaseAction (SchemaChangesSealAction) actually
 * seals 'current.yaml' into 'v1.0.0.yaml' for the 'itdb' database - the real, shipped feature end-to-end,
 * never a fake test-only fixture. This script asserts:
 *
 *   (a) THE GOAL RAN THE DISCOVERED ACTION - the sealed release file exists, contains 'after: []' (this
 *       database had no prior release) and carries a 'checksum:' key and a 'snapshot:' key. Only the
 *       presence of the two keys is asserted, not their values, and the 'entries' content is not asserted.
 *
 *   (b) current.yaml WAS EMPTIED - the sealing action's own documented postcondition: the file still
 *       exists and its trimmed content is exactly '[]'.
 */

File sealedFile = new File(basedir, "src/main/resources/kekrop/schema-changes/itdb/v1.0.0.yaml")
assert sealedFile.exists() :
        "Expected 'seal-schema-changes' to discover and run the contributed SchemaChangesSealAction, " +
        "producing " + sealedFile + " - it does not exist. Was kekrop-database-handler auto-resolved?"

String sealedText = sealedFile.getText("UTF-8")
assert sealedText.contains("after: []") :
        "The sealed release must declare an empty 'after' (itdb had no prior release). Content:\n" + sealedText
assert sealedText.contains("checksum:") :
        "The sealed release must carry a computed 'checksum'. Content:\n" + sealedText
assert sealedText.contains("snapshot:") :
        "The sealed release must carry an embedded 'snapshot'. Content:\n" + sealedText

File currentFile = new File(basedir, "src/main/resources/kekrop/schema-changes/itdb/current.yaml")
assert currentFile.exists() : "current.yaml must still exist after sealing (emptied, never deleted)"
assert currentFile.getText("UTF-8").trim() == "[]" :
        "current.yaml must be emptied after sealing. Content: " + currentFile.getText("UTF-8")

println "[kekrop-it] ASSERTION PASSED: seal-schema-changes-database - the goal discovered and ran the real " +
        "contributed SchemaChangesSealAction, sealing v1.0.0.yaml and emptying current.yaml."
return true
