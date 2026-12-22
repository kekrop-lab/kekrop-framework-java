### MODEL-EXCEPTIONS-1 — The model reports an invalid structure and a duplicate with two dedicated exceptions
- **kind:** info

An invalid or incomplete structure (an unset name, an invalid identifier, an illegal modifier, an inconsistent sealing, a missing element to remove) is reported as `KekropStructureException`; adding an element that already exists (a modifier, method, annotation, nested class, field or component) is reported as `KekropDuplicateException`. Reading the single value of an annotation parameter that does not hold exactly one value is reported as `KekropWrongTypeException`. `KekropIncorrectModifierException`, `KekropStatementException` and `WrongAnnotationException` are part of the public API but are not raised by the model.
