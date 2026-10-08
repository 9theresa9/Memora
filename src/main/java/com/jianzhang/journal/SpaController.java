package com.jianzhang.journal;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** Only known app pages get the shell; missing assets and API paths remain errors. */
@Controller
public class SpaController {
    @GetMapping("/app") String canonicalRoot(){return "redirect:/app/";}
    @GetMapping({"/app/", "/app/timeline", "/app/entries", "/app/write", "/app/trash", "/app/review", "/app/settings",
        "/app/fragments", "/app/topics", "/app/topics/{id:[a-zA-Z0-9-]+}", "/app/compare",
        "/app/chapters/new", "/app/chapters/{id:[a-zA-Z0-9-]+}", "/app/chapters/{id:[a-zA-Z0-9-]+}/edit",
        "/app/entries/{id:[a-zA-Z0-9-]+}"})
    String shell(){return "forward:/app/index.html";}
}
