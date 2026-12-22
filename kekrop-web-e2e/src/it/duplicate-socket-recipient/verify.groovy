// Pins WEB-E2E-FAILFAST-5.
/*
 * Post-build oracle for the duplicate-socket-recipient fail-fast sandbox.
 *
 * The sub-build is EXPECTED to FAIL (invoker.buildResult = failure): SocketDispatcherGenerator's own
 * checkUniqueRecipient rejects two @OnOpen @ToSender methods on the same @Socket class. This script
 * pins the failure to the intended cause.
 */

File log = new File(basedir, "build.log")
assert log.exists() : "build.log not found at ${log} - the invoker did not capture the sub-build output"

String text = log.getText("UTF-8")
assert text.contains("two methods declare the same (OnOpen, SENDER) pair") :
        "The build failed, but NOT with the expected duplicate-(event,recipient) RouteTableException. " +
        "The failure was for some other reason - see build.log."

println "[kekrop-it] ASSERTION PASSED: duplicate-socket-recipient - the build failed fast with the " +
        "expected duplicate-(event,recipient)-pair rejection."
return true
