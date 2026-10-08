package com.jianzhang.journal;

import jakarta.servlet.http.*;
import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@ControllerAdvice
public class ErrorAdvice {
    @ExceptionHandler(ArchiveProblem.class)
    Object problem(ArchiveProblem problem, HttpServletRequest request, HttpServletResponse response) {
        return render(problem.status(), problem.getMessage(), Map.of(), request, response);
    }
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    Object large(HttpServletRequest request, HttpServletResponse response) {
        return render(413, "照片总量过大。单张最多 8 MiB，一次最多 6 张。请返回上一页保留文字，再选择较小的照片。", Map.of(), request, response);
    }
    @ExceptionHandler({MethodArgumentTypeMismatchException.class, MissingServletRequestParameterException.class,
        HttpMessageNotReadableException.class})
    Object bad(HttpServletRequest request, HttpServletResponse response) {
        return render(400, "链接或表单参数不完整，请返回上一页重新检查。", Map.of(), request, response);
    }
    @ExceptionHandler(MethodArgumentNotValidException.class)
    Object invalid(MethodArgumentNotValidException problem, HttpServletRequest request, HttpServletResponse response) {
        return render(400, "请检查表单中的内容。", ApiSupport.fields(problem.getBindingResult()), request, response);
    }
    @ExceptionHandler(ApiSupport.InvalidForm.class)
    Object invalidForm(ApiSupport.InvalidForm problem, HttpServletRequest request, HttpServletResponse response) {
        return render(400, problem.getMessage(), problem.fields(), request, response);
    }
    @ExceptionHandler(NoResourceFoundException.class)
    Object missing(HttpServletRequest request, HttpServletResponse response) {
        return render(404, "这一页不存在，或不属于当前账号。", Map.of(), request, response);
    }
    @ExceptionHandler(Exception.class)
    Object unexpected(Exception problem, HttpServletRequest request, HttpServletResponse response) {
        int status = problem instanceof ErrorResponse error ? error.getStatusCode().value() : 500;
        return render(status, status >= 500 ? "暂时无法完成请求，请稍后重试。" : "请求无法处理，请检查后重试。", Map.of(), request, response);
    }
    private Object render(int status, String message, Map<String,String> fields, HttpServletRequest request, HttpServletResponse response) {
        if (ApiSupport.wantsJson(request)) {
            Map<String,Object> body = new LinkedHashMap<>(); body.put("message", message);
            if (!fields.isEmpty()) body.put("fields", fields);
            return ResponseEntity.status(status).header("Cache-Control", "no-store").body(body);
        }
        response.setStatus(status);
        return new ModelAndView("error", Map.of("status", status, "error", message));
    }
}
