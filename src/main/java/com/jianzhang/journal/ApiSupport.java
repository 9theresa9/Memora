package com.jianzhang.journal;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.*;
import org.springframework.http.MediaType;
import org.springframework.validation.Errors;
import tools.jackson.databind.json.JsonMapper;

/** Shared response behavior for the controller and the Spring Security filters. */
final class ApiSupport {
    private static final JsonMapper JSON = new JsonMapper();
    private ApiSupport() {}

    static boolean wantsJson(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (path.equals("/api") || path.startsWith("/api/")) return true;
        String accept = request.getHeader("Accept");
        if (accept == null) return false;
        try {
            return MediaType.parseMediaTypes(accept).stream()
                .anyMatch(type -> type.getQualityValue() > 0 && "application".equals(type.getType())
                    && ("json".equals(type.getSubtype()) || type.getSubtype().endsWith("+json")));
        } catch (IllegalArgumentException ignored) { return false; }
    }

    static void writeJson(HttpServletResponse response, int status, Object body) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        response.setHeader("Cache-Control", "no-store");
        response.getWriter().write(JSON.writeValueAsString(body));
    }

    static void error(HttpServletResponse response, int status, String message) throws IOException {
        writeJson(response, status, Map.of("message", message));
    }

    static void validate(Errors errors) {
        if (errors.hasErrors()) throw new InvalidForm(fields(errors));
    }

    static Map<String,String> fields(Errors errors) {
        Map<String,String> fields = new LinkedHashMap<>();
        errors.getFieldErrors().forEach(error -> fields.putIfAbsent(error.getField(),
            error.isBindingFailure() ? "请填写有效的值。" : Objects.requireNonNullElse(error.getDefaultMessage(), "请检查此项。")));
        return fields;
    }

    static void require(boolean condition, String field, String message) {
        if (!condition) throw new InvalidForm(Map.of(field, message));
    }

    static final class InvalidForm extends RuntimeException {
        private final Map<String,String> fields;
        InvalidForm(Map<String,String> fields) { super("请检查表单中的内容。"); this.fields = Map.copyOf(fields); }
        Map<String,String> fields() { return fields; }
    }

    // Legacy forms generate fresh keys and default versions for server-rendered forms.
    // API clients must send them explicitly so uncertain retries and stale edits stay safe.
    public static final class StageRequest extends Forms.StageForm {
        private boolean versionProvided, submissionKeyProvided;
        @Override public void setVersion(long value) { super.setVersion(value); versionProvided = true; }
        @Override public void setSubmissionKey(String value) { super.setSubmissionKey(value); submissionKeyProvided = true; }
        void validateIntent(String id) {
            if (id == null) require(submissionKeyProvided, "submissionKey", "请提供本次提交的唯一标识。");
            else require(versionProvided, "version", "请提供当前记录的版本。");
        }
    }

    public static final class EntryRequest extends Forms.EntryForm {
        private boolean versionProvided, submissionKeyProvided;
        @Override public void setVersion(long value) { super.setVersion(value); versionProvided = true; }
        @Override public void setSubmissionKey(String value) { super.setSubmissionKey(value); submissionKeyProvided = true; }
        void validateIntent(String id) {
            if (id == null) require(submissionKeyProvided, "submissionKey", "请提供本次提交的唯一标识。");
            else require(versionProvided, "version", "请提供当前记录的版本。");
        }
    }
}
