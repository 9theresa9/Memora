package com.jianzhang.journal;

import com.jianzhang.journal.archive.application.ArchiveService;
import com.jianzhang.journal.archive.application.Forms;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.annotation.DirtiesContext;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties="journal.redis.enabled=true")
@EnabledIfEnvironmentVariable(named="JOURNAL_TEST_REDIS_OUTAGE_PORT",matches=".+")
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
class RealRedisOutageFallbackTest {
    @Autowired ArchiveService archive;
    @Autowired MeterRegistry metrics;
    @DynamicPropertySource static void redis(DynamicPropertyRegistry p){
        p.add("spring.data.redis.host",()->"127.0.0.1");
        p.add("spring.data.redis.port",()->System.getenv("JOURNAL_TEST_REDIS_OUTAGE_PORT"));
        p.add("spring.data.redis.connect-timeout",()->"400ms");
        p.add("spring.data.redis.timeout",()->"400ms");
    }
    @Test void stoppedRedisDoesNotPreventDatabaseResult(){
        String owner="redis-outage-"+UUID.randomUUID();
        var form=new Forms.EntryForm();form.setBody("synthetic");form.setOccurredOn(LocalDate.of(2026,1,2));
        archive.saveEntry(owner,null,form,List.of());
        assertEquals(1,archive.annualReview(owner,2026).total());
        assertTrue(metrics.counter("journal.review.cache","outcome","read_error").count()>=1);
    }
}
