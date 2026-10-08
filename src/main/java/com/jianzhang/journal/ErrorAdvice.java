package com.jianzhang.journal;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.MissingServletRequestParameterException;

@ControllerAdvice
public class ErrorAdvice {
    @ExceptionHandler(ArchiveProblem.class) String problem(ArchiveProblem e,Model model,HttpServletResponse response){return render(e.status(),e.getMessage(),model,response);}
    @ExceptionHandler(MaxUploadSizeExceededException.class) String large(Model model,HttpServletResponse response){return render(413,"照片总量过大。单张最多 8 MiB，一次最多 6 张。请返回上一页保留文字，再选择较小的照片。",model,response);}
    @ExceptionHandler({MethodArgumentTypeMismatchException.class,MissingServletRequestParameterException.class}) String bad(Model model,HttpServletResponse response){return render(400,"链接或表单参数不完整，请返回上一页重新检查。",model,response);}
    private String render(int status,String error,Model model,HttpServletResponse response){response.setStatus(status);model.addAttribute("status",status);model.addAttribute("error",error);return "error";}
}
