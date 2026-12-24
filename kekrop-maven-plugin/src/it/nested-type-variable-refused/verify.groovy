/*
 * Pins ENGINE-RELOCATION-4.
 *
 * The sub-build is EXPECTED to FAIL. A bare failure would pass on any error, so this pins the cause: the
 * relocation's refusal of a method typed by a type variable, read from the line(s) reporting it.
 */

File log = new File(basedir, "build.log")
assert log.exists() : "build.log not found at ${log}"
String message = log.readLines("UTF-8")
        .findAll { it.contains('[ERROR]') && it.contains('org.kekrop.it.Target$Node') }
        .join("\n")
def demanded = [
        'the method'               : /\bcurrent\b/,
        'the refused return type'  : /(?i)return[^.;]{0,60}\bT\b|\bT\b[^.;]{0,60}return/,
        'the refused shape'        : /(?i)type variable/,
        'the array of one'         : /(?i)\barray\b/,
        'type arguments being fine': /(?i)\b(type|generic) arguments?\b/,
        'using another type'       : /(?i)not (a |itself a )?type variable|other than a type variable|concrete type|non-generic type|specific type/,
        'leaving it unwrapped'     : /(?i)\b(remov|drop|delet)\w*/]
demanded.each { element, pattern ->
    assert message =~ pattern : "The refusal of ENGINE-RELOCATION-4 does not state ${element}: ${message}"
}
assert !(message =~ /(?i)remap|descriptor|\bv1\b/) : "The refusal uses an engine-internal term: ${message}"

println "[kekrop-it] ASSERTION PASSED: nested-type-variable-refused"
return true
