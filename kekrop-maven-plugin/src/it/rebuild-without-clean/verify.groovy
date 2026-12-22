/*
 * Pins ENGINE-MANIFEST-2.
 *
 * Post-build oracle for the Task #1064 rebuild-without-clean acceptance sandbox. invoker.properties runs six
 * separate Maven builds in one working directory, never 'clean': first run, second run with nothing changed,
 * the source change (the length of an @Table attribute goes from 200 to 250, which changes the bytes of the
 * generated companion classes), then the run that used to fail with "class collision" and two more.
 *
 * Every run must succeed - a failure already fails the invoker before this script runs. This script then
 * checks the state the last run left, for BOTH goals: 'generate' (target/classes, entity Book) and
 * 'generate-test' (target/test-classes, entity BookNote):
 *   1. the generated registrar class carries the NEW length (250) and no trace of the old one (200);
 *   2. the registered resource META-INF/kekrop/database-tables.yaml names the new length only;
 *   3. each generated class exists, i.e. nothing the engine owns was lost.
 *
 * The registrar is read straight off disk with the JDK Class-File API, matching how the framework itself
 * treats bytecode: its int constants are collected from the code of every method.
 */

import java.lang.classfile.ClassFile
import java.lang.classfile.instruction.ConstantInstruction

static Set<Integer> intConstants(File classFile) {
    Set<Integer> values = [] as Set
    ClassFile.of().parse(classFile.readBytes()).methods().each { method ->
        method.code().ifPresent { code ->
            code.elementList().each { element ->
                if (element instanceof ConstantInstruction) {
                    Object value = element.constantValue()
                    if (value instanceof Integer) {
                        values << (Integer) value
                    }
                }
            }
        }
    }
    return values
}

void checkGoal(String folder, String entity, String table) {
    File classes = new File(basedir, "target/" + folder)
    ["", "Access", "Registrar"].each { part ->
        String name = part.isEmpty() ? entity : entity + "Kekrop" + part
        File file = new File(classes, "org/kekrop/it/rebuild/" + name + ".class")
        assert file.exists() : "${file} is missing after the last run"
    }

    File registrar = new File(classes, "org/kekrop/it/rebuild/" + entity + "KekropRegistrar.class")
    Set<Integer> constants = intConstants(registrar)
    assert constants.contains(250) :
            "${registrar} does not carry the new attribute length 250 (int constants: ${constants}) - " +
            "the generated class was not overwritten by the rebuild"
    assert !constants.contains(200) :
            "${registrar} still carries the old attribute length 200 (int constants: ${constants})"

    File tables = new File(classes, "META-INF/kekrop/database-tables.yaml")
    assert tables.exists() : "${tables} is missing after the last run"
    String yaml = tables.getText("UTF-8")
    assert yaml.contains(table + ":") : "${tables} does not describe table '${table}':\n" + yaml
    assert yaml.contains("length: 250") && !yaml.contains("length: 200") :
            "${tables} does not carry exactly the new length 250:\n" + yaml
}

checkGoal("classes", "Book", "book")
checkGoal("test-classes", "BookNote", "book_note")

println "[kekrop-it] ASSERTION PASSED: six builds without clean, the generated classes and the registered " +
        "resource of both goals carry the changed attribute length."
return true
