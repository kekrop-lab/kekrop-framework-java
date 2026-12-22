package org.kekrop.model.utils;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class KekropIdentifierUtilsTest {

    @Test
    void testIsValidIdentifier() {
        assertTrue(KekropIdentifierUtils.isValidIdentifier("validIdentifier"));
        assertTrue(KekropIdentifierUtils.isValidIdentifier("_valid"));
        assertTrue(KekropIdentifierUtils.isValidIdentifier("$valid"));

        assertFalse(KekropIdentifierUtils.isValidIdentifier(""));
        assertFalse(KekropIdentifierUtils.isValidIdentifier(" "));
        assertFalse(KekropIdentifierUtils.isValidIdentifier("1startWithNumber"));
        assertFalse(KekropIdentifierUtils.isValidIdentifier("class")); // Keyword
        assertFalse(KekropIdentifierUtils.isValidIdentifier(null));
    }

    @Test
    void testIsValidQualifiedIdentifier() {
        assertTrue(KekropIdentifierUtils.isValidQualifiedIdentifier("com.example.MyClass"));
        assertTrue(KekropIdentifierUtils.isValidQualifiedIdentifier("MyClass"));

        assertFalse(KekropIdentifierUtils.isValidQualifiedIdentifier("com..example"));
        assertFalse(KekropIdentifierUtils.isValidQualifiedIdentifier(".com.example"));
        assertFalse(KekropIdentifierUtils.isValidQualifiedIdentifier("com.example."));
        assertFalse(KekropIdentifierUtils.isValidQualifiedIdentifier("com. .example"));
        assertFalse(KekropIdentifierUtils.isValidQualifiedIdentifier(" "));
        assertFalse(KekropIdentifierUtils.isValidQualifiedIdentifier(""));
        assertFalse(KekropIdentifierUtils.isValidQualifiedIdentifier(null));
    }
}
