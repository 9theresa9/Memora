package com.jianzhang.journal.config;

import jakarta.annotation.PostConstruct;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
public class ProductionSafety {
    private final Environment environment;
    public ProductionSafety(Environment environment){this.environment=environment;}
    @PostConstruct public void validate(){
        if(!environment.getProperty("journal.command","").isBlank())return;
        boolean dev=java.util.Arrays.asList(environment.getActiveProfiles()).contains("dev");
        String bind=environment.getProperty("server.address","127.0.0.1");
        boolean loopback=java.util.Set.of("127.0.0.1","::1","[::1]","localhost").contains(bind);
        if(dev&&!loopback)throw new IllegalStateException("The dev profile must bind to loopback only.");
        boolean secure=environment.getProperty("server.servlet.session.cookie.secure",Boolean.class,true);
        if(!secure&&!(dev&&loopback))throw new IllegalStateException("Secure session cookies are required outside explicit loopback dev mode.");
    }
}
