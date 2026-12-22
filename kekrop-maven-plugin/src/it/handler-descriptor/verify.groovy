/*
 * Post-build oracle for the E8.2 handler-descriptor acceptance sandbox.
 *
 * Asserts the descriptor contract: after a plain resource-filtering build, the emitted
 *   target/classes/META-INF/kekrop/handler.properties
 * carries the single key  handler = groupId:artifactId:version  with the version build-stamped from the
 * project's own ${project.version} (here 1.0-SNAPSHOT), never hand-typed.
 *
 *   1. the descriptor file exists on disk;
 *   2. its 'handler' value equals the expected GAV with the stamped version;
 *   3. NO literal ${ placeholder survived - a silent stamping failure (filtering off, wrong scope) would
 *      leave ${project.version} verbatim, so this guards against a green build that never stamped anything.
 *
 * A thrown AssertionError fails the invoker build.
 */

File descriptor = new File(basedir, "target/classes/META-INF/kekrop/handler.properties")
assert descriptor.exists() :
        "Descriptor not found at ${descriptor} - resource filtering did not emit META-INF/kekrop/handler.properties"

Properties props = new Properties()
descriptor.withReader("UTF-8") { reader -> props.load(reader) }

String handler = props.getProperty("handler")
assert handler != null :
        "Descriptor is missing the 'handler' key. Keys present: " + props.keySet()

String expected = "org.kekrop.it:handler-descriptor-handler:1.0-SNAPSHOT"
assert handler == expected :
        "Descriptor 'handler' value mismatch.\n  expected: ${expected}\n  actual:   ${handler}"

// Silent-stamping guard: an unfiltered copy would leave the literal ${...} placeholder in place.
String rawText = descriptor.getText("UTF-8")
assert !rawText.contains('${') :
        "Unresolved '\${' placeholder survived in the descriptor - resource filtering did NOT stamp the " +
        "version. Content:\n" + rawText

println "[kekrop-it] ASSERTION PASSED: handler.properties carries '${handler}' with a build-stamped " +
        "version and no unresolved placeholder."
return true
