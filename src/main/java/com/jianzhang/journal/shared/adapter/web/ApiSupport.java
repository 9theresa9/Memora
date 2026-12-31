package com.jianzhang.journal.shared.adapter.web;

import com.jianzhang.journal.shared.InvalidForm;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.*;
import org.springframework.http.MediaType;
import org.springframework.validation.Errors;
import tools.jackson.databind.json.JsonMapper;

/** Shared response behavior for the controller and the Spring Security filters. */
public final class ApiSupport {
    private static final JsonMapper JSON = new JsonMapper();
    private ApiSupport() {}

    public static boolean wantsJson(HttpServletRequest request) {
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

    public static void writeJson(HttpServletResponse response, int status, Object body) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        response.setHeader("Cache-Control", "no-store");
        response.getWriter().write(JSON.writeValueAsString(body));
    }

    public static void error(HttpServletResponse response, int status, String message) throws IOException {
        writeJson(response, status, Map.of("message", message));
    }

    public static void validate(Errors errors) {
        if (errors.hasErrors()) throw new InvalidForm(fields(errors));
    }

    static Map<String,String> fields(Errors errors) {
        Map<String,String> fields = new LinkedHashMap<>();
        errors.getFieldErrors().forEach(error -> fields.putIfAbsent(error.getField(),
            error.isBindingFailure() ? "请填写有效的值。" : Objects.requireNonNullElse(error.getDefaultMessage(), "请检查此项。")));
        return fields;
    }
}
