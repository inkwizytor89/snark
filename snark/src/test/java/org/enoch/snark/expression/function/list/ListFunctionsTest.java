package org.enoch.snark.expression.function.list;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ListFunctionsTest {

    @Test
    void returnsFirstElement() {
        assertEquals("first", ListFunctions.first(List.of("first", "second")));
    }

    @Test
    void rejectsEmptyList() {
        assertThrows(IllegalArgumentException.class, () -> ListFunctions.first(List.of()));
    }

    @Test
    void rejectsNullList() {
        assertThrows(NullPointerException.class, () -> ListFunctions.first(null));
    }

    @Test
    void returnsOnlyElementWhenListHasExactlyOne() {
        assertEquals("only", ListFunctions.onlyOne(List.of("only")));
    }

    @Test
    void returnsNullWhenListDoesNotHaveExactlyOneElement() {
        assertNull(ListFunctions.onlyOne(List.of()));
        assertNull(ListFunctions.onlyOne(List.of("first", "second")));
    }

    @Test
    void rejectsNullListForOnlyOne() {
        assertThrows(NullPointerException.class, () -> ListFunctions.onlyOne(null));
    }

    @Test
    void returnsTrueOnlyForNonNullValue() {
        assertTrue(ListFunctions.exist("value"));
        assertFalse(ListFunctions.exist(null));
    }
}
