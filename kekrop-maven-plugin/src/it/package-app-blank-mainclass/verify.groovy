/*
 * Pins MAVEN-PLUGIN-PACKAGING-3.
 *
 * Post-build oracle for the Task #557 package-app-blank-mainclass fail-fast sandbox.
 *
 * The sub-build is EXPECTED to FAIL (invoker.buildResult = failure): 'mainClass' is configured
 * whitespace-only. A bare buildResult=failure would pass on ANY failure, so this script pins the failure
 * to the intended cause AND records a finding (QA thread on the MR, not a red test - see there
 * for the full analysis):
 *
 * A whitespace-only value never actually reaches KekropPackageAppMojo.execute()'s own
 * '.isBlank()' check at all - verified directly, both for a truly-empty '<mainClass></mainClass>' AND
 * for a whitespace-only one. Maven's OWN required-parameter validation ("The parameters 'mainClass' for
 * goal ... are missing or invalid", a PluginParameterException) intercepts BOTH cases before execute()
 * ever runs, which means the Mojo's own defensive '.isBlank()' branch and its own custom message are
 * DEAD CODE for any value reachable through ordinary <configuration> - unreachable, not merely untested.
 * This does not violate the design's own acceptance criterion ("a clear MojoExecutionException, never a
 * jar without Main-Class" - Maven's own message is still a clear, build-failing MojoExecutionException,
 * and no output is ever written), so this script asserts the OBSERVED, actually-reachable failure
 * instead of the Mojo's own unreachable custom text - pinning to the intended-but-unreachable message
 * would make this sandbox permanently red for a reason that is not a regression.
 */

File log = new File(basedir, "build.log")
assert log.exists() : "build.log not found at ${log} - the invoker did not capture the sub-build output"

String text = log.getText("UTF-8")
assert text.contains("mainClass") && (text.contains("missing or invalid") || text.contains("requires 'mainClass'")) :
        "The build failed, but NOT with a mainClass-related rejection (neither Maven's own required-" +
        "parameter check nor KekropPackageAppMojo's own blank check). The failure was for some other " +
        "reason - see build.log."

File outputDirectory = new File(basedir, "target/app")
assert !outputDirectory.exists() :
        "package-app wrote '${outputDirectory}' even though mainClass was blank - it must fail before " +
        "writing anything, never produce a jar with no Main-Class."

println "[kekrop-it] ASSERTION PASSED: package-app-blank-mainclass - the build failed fast on the blank " +
        "mainClass (Maven's own required-parameter check, see the QA thread on the MR for why " +
        "KekropPackageAppMojo's own '.isBlank()' branch is never actually reached), and target/app was " +
        "never written."
return true
