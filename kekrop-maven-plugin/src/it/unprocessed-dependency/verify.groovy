/*
 * Pins MAVEN-PLUGIN-UNPROCESSED-1
 * Pins MAVEN-PLUGIN-UNPROCESSED-3
 * Pins MAVEN-PLUGIN-UNPROCESSED-5
 * Pins MAVEN-PLUGIN-UNPROCESSED-7
 *
 * Post-build oracle for the unprocessed-dependency sandbox (invoker.properties lists the three builds).
 */

File log = new File(basedir, "build.log")
assert log.exists() : "build.log not found at ${log} - the invoker did not capture the sub-build output"

String text = log.getText("UTF-8")
String prefix = "Kekrop found annotated classes that were never processed"
int start = text.indexOf(prefix)
assert start >= 0 : "The first build did not fail with '${prefix}'."
int end = text.indexOf("[Help 1]", start)
String message = text.substring(start, end < 0 ? text.length() : end)

[
    "org.kekrop.it:unprocessed-donor:1.0-SNAPSHOT",
    "org.kekrop.it.unprocessed.donor.Audited",
    "org.kekrop.database.TableSuperclass",
    "org.kekrop.it:unprocessed-model:1.0-SNAPSHOT",
    "org.kekrop.it.unprocessed.model.Relic",
    "org.kekrop.database.Table",
    "generate",
    "kekrop-maven-plugin",
].each { String part ->
    assert message.contains(part) : "The one failure message does not name '${part}': ${message}"
}

// The later builds succeeded (invoker.buildResult), so the framework's own unmarked jars passed too.
["donor", "model", "app"].each { String module ->
    File marker = new File(basedir, "${module}/target/classes/META-INF/kekrop/processed.properties")
    assert marker.isFile() : "No processed marker in ${module}"
    assert marker.getBytes() == "processed=true\n".getBytes("UTF-8") :
            "Unexpected marker content in ${module}: ${marker.getText('UTF-8')}"
}

println "[kekrop-it] ASSERTION PASSED: unprocessed-dependency"
return true
