package com.jianzhang.journal;

import com.jianzhang.journal.archive.application.ArchiveService;
import com.jianzhang.journal.archive.application.Forms;

import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest
class ConcurrencyTest {
    @Autowired ArchiveService service;
    @Test void simultaneousIdenticalSubmissionCreatesOnlyOneStage()throws Exception{
        Forms.StageForm form=new Forms.StageForm();form.setTitle("Synthetic concurrent stage");
        String owner="concurrency-"+UUID.randomUUID();CountDownLatch start=new CountDownLatch(1);
        try(ExecutorService pool=Executors.newFixedThreadPool(8)){
            List<Future<String>> results=new ArrayList<>();for(int i=0;i<8;i++)results.add(pool.submit(()->{start.await();return service.saveStage(owner,null,form);}));start.countDown();Set<String> ids=new HashSet<>();for(var result:results)ids.add(result.get());assertThat(ids).hasSize(1);assertThat(service.stages(owner)).hasSize(1);
        }
    }
}
