package com.synora.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class InputRulesTest {
    @Test public void usernamesMatchDatabaseContract() {
        assertTrue(InputRules.validUsername("trader_01"));
        assertTrue(InputRules.validUsername("abc"));
        assertFalse(InputRules.validUsername(null));
        assertFalse(InputRules.validUsername("ab"));
        assertFalse(InputRules.validUsername("Trader"));
        assertFalse(InputRules.validUsername("1trader"));
        assertFalse(InputRules.validUsername("bad name"));
        assertFalse(InputRules.validUsername("abcdefghijklmnopqrstuvwxyz"));
    }
    @Test public void messagesRespectLengthAndWhitespace() {
        assertFalse(InputRules.validMessage(null));
        assertFalse(InputRules.validMessage("  \n\t"));
        assertTrue(InputRules.validMessage("Hello SYNORA"));
        assertTrue(InputRules.validMessage(new String(new char[8000]).replace('\0','a')));
        assertFalse(InputRules.validMessage(new String(new char[8001]).replace('\0','a')));
        assertTrue(InputRules.validMessage("📈"));
    }
}
