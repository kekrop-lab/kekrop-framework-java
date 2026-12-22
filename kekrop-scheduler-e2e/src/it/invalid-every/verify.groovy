// Pins SCHEDULER-E2E-FAILFAST-1.
/*
 * Post-build oracle for the invalid-every fail-fast sandbox, same shape as
 * kekrop-web-e2e/src/it/duplicate-route/verify.groovy.
 *
 * The sub-build is EXPECTED to FAIL (invoker.buildResult = failure). A bare buildResult=failure would pass on
 * ANY failure, so this script pins the failure to the handler's message (class, method and rule) and checks that
 * the sandbox's output holds no registrar and no services file.
 */

File log = new File(basedir, "build.log")
assert log.exists() : "build.log not found at ${log} - the invoker did not capture the sub-build output"

String text = log.getText("UTF-8")
assert text.contains("org.kekrop.it.scheduler.bad.BadJobs") :
        "The build log does not name the declaring class - see build.log."
assert text.contains("brokenSchedule") :
        "The build log does not name the method - see build.log."
assert text.contains("atMinute is allowed only together with atHour") :
        "The build failed, but NOT with the handler's atMinute rule - see build.log."

File classes = new File(basedir, "target/classes")
if (classes.exists()) {
    classes.eachFileRecurse { f ->
        assert !f.name.contains("Registrar") : "A registrar was generated despite the failure: ${f}"
        assert f.name != "org.kekrop.scheduler.KekropJobRegistrar" : "A services file was written despite the failure: ${f}"
    }
}

println "[kekrop-it] ASSERTION PASSED: invalid-every - the build failed fast with the handler's atMinute message " +
        "and left no registrar or services file."
return true
