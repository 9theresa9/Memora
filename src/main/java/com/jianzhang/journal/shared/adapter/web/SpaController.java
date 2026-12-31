package com.jianzhang.journal.shared.adapter.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import jakarta.servlet.http.HttpServletRequest;

/** Only known app pages get the shell; missing assets and API paths remain errors. */
@Controller
public class SpaController {
    @GetMapping("/login")
    String login(HttpServletRequest request){
        if(request.getParameterMap().containsKey("error"))return "redirect:/app/?login=error";
        if(request.getParameterMap().containsKey("logout"))return "redirect:/app/?login=logout";
        return "redirect:/app/";
    }
    @GetMapping({"/","/app"}) String canonicalRoot(){return "redirect:/app/";}
    @GetMapping({"/app/", "/app/timeline", "/app/entries", "/app/write", "/app/trash", "/app/review", "/app/settings",
        "/app/fragments", "/app/topics", "/app/topics/{id:[a-zA-Z0-9-]+}", "/app/compare",
        "/app/chapters/new", "/app/chapters/{id:[a-zA-Z0-9-]+}", "/app/chapters/{id:[a-zA-Z0-9-]+}/edit",
        "/app/entries/{id:[a-zA-Z0-9-]+}"})
    String shell(){return "forward:/app/index.html";}
}
