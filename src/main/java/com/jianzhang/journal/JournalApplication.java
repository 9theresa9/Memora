package com.jianzhang.journal;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class JournalApplication {
    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(JournalApplication.class);
        boolean maintenance = java.util.Arrays.stream(args).anyMatch(a -> a.startsWith("--journal.command="));
        if (maintenance) app.setWebApplicationType(org.springframework.boot.WebApplicationType.NONE);
        var context = app.run(args);
        if (maintenance) context.close();
    }
}
