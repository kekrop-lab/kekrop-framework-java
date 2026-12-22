/*
 * Pins ENGINE-RELOCATION-4.
 *
 * The sub-build is EXPECTED to FAIL. A bare failure would pass on any error, so this pins the cause: the
 * relocation's refusal of a signature with a type variable, naming the method and class.
 */

File log = new File(basedir, "build.log")
assert log.exists() : "build.log not found at ${log}"
String text = log.getText("UTF-8")
assert text.contains("cannot relocate method 'current'") && text.contains('org.kekrop.it.Target$Node') &&
        text.contains("its signature carries a generic type variable") :
        "The build failed, but not with the refusal of ENGINE-RELOCATION-4 - see build.log."

println "[kekrop-it] ASSERTION PASSED: nested-type-variable-refused"
return true
