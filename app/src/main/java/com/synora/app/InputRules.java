package com.synora.app;

/** Shared, JVM-testable client validation. SQL constraints remain authoritative. */
final class InputRules {
    static boolean validUsername(String value) {
        return value != null && value.matches("[a-z][a-z0-9_]{2,23}");
    }
    static boolean validMessage(String value) {
        return value != null && !value.trim().isEmpty() && value.codePointCount(0, value.length()) <= 8000;
    }
    private InputRules() { }
}
