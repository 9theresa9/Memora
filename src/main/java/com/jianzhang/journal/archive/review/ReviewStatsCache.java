package com.jianzhang.journal.archive.review;

import com.jianzhang.journal.shared.Sha256;

import java.time.Duration;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;

/** Optional derived counts only. The database remains authoritative; one running app instance. */
public final class ReviewStatsCache {
    interface Backend {
        String get(String key);
        void put(String key,String value,Duration ttl);
    }
    private static final Duration TTL=Duration.ofMinutes(2);
    private final Backend backend;
    private final Consumer<String> metric;
    private final JsonMapper json=JsonMapper.builder().build();
    private final String namespace=UUID.randomUUID().toString();
    // Only owners with cached reads need a revision. Never reuse a Redis key after eviction.
    static final int MAX_OWNERS=1024;
    private final LinkedHashMap<String,Long> revisions=new LinkedHashMap<>(16,0.75f,true);
    private long sequence;

    private synchronized long revision(String ownerHash){
        long revision=revisions.computeIfAbsent(ownerHash,ignored->++sequence);
        if(revisions.size()>MAX_OWNERS)revisions.pollFirstEntry();
        return revision;
    }
    private synchronized boolean current(String ownerHash,long revision){
        return revisions.getOrDefault(ownerHash,0L)==revision;
    }
    private synchronized void invalidate(String ownerHash){revisions.remove(ownerHash);}

    ReviewStatsCache(Backend backend){this(backend,ignored->{});}
    ReviewStatsCache(Backend backend,Consumer<String> metric){this.backend=backend;this.metric=metric;}
    public static ReviewStatsCache disabled(){return new ReviewStatsCache(null);}

    AnnualReview.Stats get(String owner,int year,Supplier<AnnualReview.Stats> load){
        if(backend==null||TransactionSynchronizationManager.isActualTransactionActive())return load.get();
        String ownerHash=Sha256.hex(owner.getBytes(StandardCharsets.UTF_8));
        long revision=revision(ownerHash);
        String key="journal:review:v1:"+namespace+":"+ownerHash+":"+year+":"+revision;
        try {
            String stored=backend.get(key);
            if(stored!=null){
                var decoded=json.readValue(stored,AnnualReview.Stats.class);
                if(decoded!=null&&decoded.years()!=null&&decoded.categoryCounts()!=null&&current(ownerHash,revision)){
                    metric.accept("hit");return decoded;
                }
            }
        } catch(RuntimeException unavailable){
            metric.accept("read_error");return load.get();
        }
        metric.accept("miss");
        var result=load.get();
        // A concurrent successful mutation makes this generation unreachable; never cache a stale result under a new key.
        if(current(ownerHash,revision))try{backend.put(key,json.writeValueAsString(result),TTL);}
        catch(RuntimeException unavailable){metric.accept("write_error");}
        return result;
    }

    public void invalidateAfterCommit(String owner){
        if(backend==null)return;
        String ownerHash=Sha256.hex(owner.getBytes(StandardCharsets.UTF_8));
        if(TransactionSynchronizationManager.isSynchronizationActive()){
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){
                @Override public void afterCommit(){invalidate(ownerHash);}
            });
        }else invalidate(ownerHash);
    }
}
