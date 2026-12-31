package com.jianzhang.journal.archive.review;

import com.jianzhang.journal.archive.application.ArchiveService;
import com.jianzhang.journal.archive.application.Forms;
import com.jianzhang.journal.archive.port.ArchiveOverviewQueries;
import com.jianzhang.journal.archive.port.ArchiveReadRepository;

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
@EnabledIfEnvironmentVariable(named="JOURNAL_TEST_REDIS_PORT",matches=".+")
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
class RealRedisReviewCacheTest {
    @Autowired ArchiveService archive;
    @Autowired ArchiveReadRepository reads;
    @Autowired ArchiveOverviewQueries overview;
    @Autowired MeterRegistry metrics;
    @DynamicPropertySource static void redis(DynamicPropertyRegistry p){
        p.add("spring.data.redis.host",()->"127.0.0.1");
        p.add("spring.data.redis.port",()->System.getenv("JOURNAL_TEST_REDIS_PORT"));
        p.add("spring.data.redis.password",()->System.getenv("JOURNAL_TEST_REDIS_PASSWORD"));
        p.add("spring.data.redis.connect-timeout",()->"400ms");
        p.add("spring.data.redis.timeout",()->"400ms");
    }
    private Forms.EntryForm form(int year,long version){
        var f=new Forms.EntryForm();f.setBody("synthetic review fixture");f.setTitle("synthetic");f.setOccurredOn(LocalDate.of(year,1,2));
        f.setHighlight(true);f.setVersion(version);return f;
    }
    private AnnualReview compare(String owner,int year){
        var expected=AnnualReview.load(owner,year,reads,overview);
        var actual=archive.annualReview(owner,year);
        assertEquals(expected,actual);
        return actual;
    }
    @Test void warmYearsThenMoveTrashAndRestoreWithoutStaleSelectors(){
        String a="redis-a-"+UUID.randomUUID(),b="redis-b-"+UUID.randomUUID();
        String id=archive.saveEntry(a,null,form(2025,0),List.of());
        archive.saveEntry(b,null,form(2025,0),List.of());
        for(int year:List.of(2024,2025,2026))compare(a,year);
        compare(b,2025);
        double before=metrics.counter("journal.review.cache","outcome","hit").count();
        for(int year:List.of(2024,2025,2026))compare(a,year);
        compare(b,2025);
        assertEquals(4,metrics.counter("journal.review.cache","outcome","hit").count()-before);
        archive.saveEntry(a,id,form(2026,0),List.of());
        assertEquals(0,compare(a,2025).total());
        assertEquals(1,compare(a,2026).total());
        assertFalse(compare(a,2024).years().contains(2025));
        assertWarmReview(b,2025);
        archive.changeTrash(a,id,1,true);
        assertEquals(0,compare(a,2026).total());
        assertWarmReview(b,2025);
        archive.changeTrash(a,id,2,false);
        assertEquals(1,compare(a,2026).total());
        assertWarmReview(b,2025);
    }
    private void assertWarmReview(String owner,int year){
        var hits=metrics.counter("journal.review.cache","outcome","hit");
        double before=hits.count();
        assertEquals(1,compare(owner,year).total());
        assertEquals(1,hits.count()-before,"an unrelated owner's warm review should stay cached");
    }
}
