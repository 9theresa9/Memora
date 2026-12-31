package com.jianzhang.journal;

import com.jianzhang.journal.config.ProductionSafety;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import static org.assertj.core.api.Assertions.*;

class ProductionSafetyTest {
    @Test void productionRejectsInsecureSessionCookies(){assertThatThrownBy(()->new ProductionSafety(new MockEnvironment().withProperty("server.servlet.session.cookie.secure","false")).validate()).isInstanceOf(IllegalStateException.class).hasMessageContaining("Secure");}
    @Test void devRejectsPublicBinding(){MockEnvironment env=new MockEnvironment().withProperty("server.servlet.session.cookie.secure","false").withProperty("server.address","0.0.0.0");env.setActiveProfiles("dev");assertThatThrownBy(()->new ProductionSafety(env).validate()).isInstanceOf(IllegalStateException.class).hasMessageContaining("loopback");}
    @Test void explicitLoopbackDevAndSecureProductionAreAllowed(){MockEnvironment dev=new MockEnvironment().withProperty("server.servlet.session.cookie.secure","false").withProperty("server.address","127.0.0.1");dev.setActiveProfiles("dev");assertThatCode(()->new ProductionSafety(dev).validate()).doesNotThrowAnyException();assertThatCode(()->new ProductionSafety(new MockEnvironment()).validate()).doesNotThrowAnyException();}
}
