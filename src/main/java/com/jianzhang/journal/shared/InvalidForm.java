package com.jianzhang.journal.shared;

import java.util.Map;

/** Field errors shared by request binding and application validation. */
public final class InvalidForm extends RuntimeException {
    private final Map<String,String> fields;

    public InvalidForm(Map<String,String> fields) {
        super("请检查表单中的内容。");
        this.fields = Map.copyOf(fields);
    }

    public Map<String,String> fields() {
        return fields;
    }

    public static void require(boolean condition, String field, String message) {
        if (!condition) {
            throw new InvalidForm(Map.of(field, message));
        }
    }
}
