package org.enoch.snark.expression.function.list;

import java.util.List;
import java.util.Objects;

public final class ListFunctions {

    private ListFunctions() {
    }

    public static <T> T first(List<T> values) {
        Objects.requireNonNull(values, "values must not be null");
        if (values.isEmpty()) {
            throw new IllegalArgumentException("Cannot get the first element of an empty list");
        }
        return values.get(0);
    }

    public static <T> T onlyOne(List<T> values) {
        Objects.requireNonNull(values, "values must not be null");
        return values.size() == 1 ? values.getFirst() : null;
    }

    public static boolean exist(Object value) {
        if(value == null) {
            return false;
        }
        if(value instanceof List<?> list) {
            return !list.isEmpty();
        }
        return true;
    }
}
