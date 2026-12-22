/*
 * Pins MAVEN-PLUGIN-RELEASE-3.
 *
 * Post-build oracle for the Issue #479 SE.8 (Task #534) "zero contributed release actions" sandbox.
 *
 * The sandbox declares NO dependency at all, so 'kekrop:seal-schema-changes' discovers no
 * org.kekrop.engine.ReleaseAction anywhere on the (empty) handler layer. This script asserts:
 *
 *   (a) BUILD SUCCESS - the goal itself never fails just because nothing was discovered (already checked by
 *       the invoker harness via invoker.buildResult = success, the default; re-asserted here from build.log
 *       for a clearer failure message if it ever regresses).
 *
 *   (b) WRITES NOTHING - no '*.yaml' file exists anywhere under the sandbox (there was nothing to seal, and
 *       nothing was invented either), and no build-artifact directory was ever created under target/kekrop.
 */

File basedir1 = new File(basedir, "build.log")
String log = basedir1.exists() ? basedir1.getText("UTF-8") : ""
assert log.contains("BUILD SUCCESS") : "Expected the build to succeed with zero contributed release actions"

List<File> yamlFiles = []
basedir.eachFileRecurse { f ->
    if (f.name.endsWith(".yaml") || f.name.endsWith(".yml")) {
        yamlFiles << f
    }
}
assert yamlFiles.isEmpty() :
        "WRITES-NOTHING VIOLATED: 'kekrop:seal-schema-changes' with zero contributed release actions must " +
        "write nothing, but found: " + yamlFiles.collect { it.toString() }

File buildArtifactsDir = new File(basedir, "target/kekrop")
assert !buildArtifactsDir.exists() :
        "WRITES-NOTHING VIOLATED: target/kekrop should not exist - no handler ran at all in this sandbox"

println "[kekrop-it] ASSERTION PASSED: seal-schema-changes-no-actions - the goal succeeded with zero " +
        "contributed release actions and wrote nothing."
return true
