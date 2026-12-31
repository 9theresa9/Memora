package com.jianzhang.journal.shared.adapter.web;

import com.jianzhang.journal.shared.ArchiveProblem;
import com.jianzhang.journal.shared.InvalidForm;

import java.util.*;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
public class ErrorAdvice {
    @ExceptionHandler(ArchiveProblem.class)
    ResponseEntity<?> problem(ArchiveProblem problem) {
        return render(problem.status(), problem.getMessage(), Map.of());
    }
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<?> large() {
        return render(413, "照片总量过大。单张最多 8 MiB，一次最多 6 张。请返回上一页保留文字，再选择较小的照片。", Map.of());
    }
    @ExceptionHandler({MethodArgumentTypeMismatchException.class, MissingServletRequestParameterException.class,
        HttpMessageNotReadableException.class})
    ResponseEntity<?> bad() {
        return render(400, "链接或表单参数不完整，请返回上一页重新检查。", Map.of());
    }
    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<?> invalid(MethodArgumentNotValidException problem) {
        return render(400, "请检查表单中的内容。", ApiSupport.fields(problem.getBindingResult()));
    }
    @ExceptionHandler(InvalidForm.class)
    ResponseEntity<?> invalidForm(InvalidForm problem) {
        return render(400, problem.getMessage(), problem.fields());
    }
    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<?> missing() {
        return render(404, "这一页不存在，或不属于当前账号。", Map.of());
    }
    @ExceptionHandler(Exception.class)
    ResponseEntity<?> unexpected(Exception problem) {
        int status = problem instanceof ErrorResponse error ? error.getStatusCode().value() : 500;
        return render(status, status >= 500 ? "暂时无法完成请求，请稍后重试。" : "请求无法处理，请检查后重试。", Map.of());
    }
    private ResponseEntity<?> render(int status, String message, Map<String,String> fields) {
        var body=fields.isEmpty()?Map.of("message",message):Map.of("message",message,"fields",fields);
        // Media clients accept image/* for success. Keep the original error status on failures.
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON)
            .header("Cache-Control","no-store").body(body);
    }
}
