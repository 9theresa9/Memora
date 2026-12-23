package com.jianzhang.journal;

import java.time.Duration;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;

/** Optional derived counts only. The database remains authoritative; one running app instance. */
final class ReviewStatsCache {
    interface Backend {
        String get(String key);
        void put(String key,String value,Duration ttl);
    }
    private static final Duration TTL=Duration.ofMinutes(2);
    private final Backend backend;
    private final Consumer<String> metric;
    private final JsonMapper json=JsonMapper.builder().build();
    private final String namespace=UUID.randomUUID().toString();
    private final AtomicLong generation=new AtomicLong();
    ReviewStatsCache(Backend backend){this(backend,ignored->{});}
    ReviewStatsCache(Backend backend,Consumer<String> metric){this.backend=backend;this.metric=metric;}
    static ReviewStatsCache disabled(){return new ReviewStatsCache(null);}

    AnnualReview.Stats get(String owner,int year,Supplier<AnnualReview.Stats> load){
        if(backend==null||TransactionSynchronizationManager.isActualTransactionActive())return load.get();
        long revision=generation.get();
        String key="journal:review:v1:"+namespace+":"+DiskPhotoStorage.hash(owner.getBytes(StandardCharsets.UTF_8))+":"+year+":"+revision;
        try {
            String stored=backend.get(key);
            if(stored!=null&&generation.get()==revision){
                var decoded=json.readValue(stored,AnnualReview.Stats.class);
                if(decoded!=null&&decoded.years()!=null&&decoded.categoryCounts()!=null){
                    metric.accept("hit");return decoded;
                }
            }
        } catch(RuntimeException unavailable){
            metric.accept("read_error");return load.get();
        }
        metric.accept("miss");
        var result=load.get();
        // A concurrent successful mutation makes this generation unreachable; never cache a stale result under a new key.
        if(generation.get()==revision)try{backend.put(key,json.writeValueAsString(result),TTL);}
        catch(RuntimeException unavailable){metric.accept("write_error");}
        return result;
    }

    void invalidateAfterCommit(){
        if(backend==null)return;
        if(TransactionSynchronizationManager.isSynchronizationActive()){
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){
                @Override public void afterCommit(){generation.incrementAndGet();}
            });
        }else generation.incrementAndGet();
    }
}
