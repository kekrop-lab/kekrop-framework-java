/*
 * Post-build oracle for the answer-handler-example sandbox (the root README's second example).
 *
 * The plugin found WithAnswerHandler from the descriptor of the annotation module and wrote
 * `public int answer() { return 42; }` into com.example.Question. This script loads that class from
 * app/target/classes and calls answer(): the interface's default method throws, so 42 proves the
 * handler's method overrides it.
 */

File classes = new File(basedir, "app/target/classes")
assert new File(classes, "com/example/Question.class").isFile() : "Question.class not found in ${classes}"

File annotationClasses = new File(basedir, "answer/target/classes")
URL[] urls = [classes.toURI().toURL(), annotationClasses.toURI().toURL()] as URL[]
URLClassLoader loader = new URLClassLoader(urls, getClass().getClassLoader())
try {
    Class<?> question = loader.loadClass("com.example.Question")
    Object instance = question.getDeclaredConstructor().newInstance()
    Object result = question.getMethod("answer").invoke(instance)
    assert result == 42 : "answer() returned ${result}, expected 42"
    // The method is declared by the rewritten class itself, not inherited from the interface default.
    assert question.getDeclaredMethods().any { it.name == "answer" } : "Question declares no answer() of its own"
    println "[kekrop-it] ASSERTION PASSED: Question.answer() returned ${result}, written by WithAnswerHandler."
} finally {
    loader.close()
}
return true
