package com.jianzhang.journal.archive.review;

import com.jianzhang.journal.archive.domain.ArchiveModels.Count;

import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.*;
import com.jianzhang.journal.archive.port.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReviewStatsCacheTest {
    static final class MemoryBackend implements ReviewStatsCache.Backend {
        final Map<String,String> values=new HashMap<>();
        boolean unavailable;
        public String get(String key){if(unavailable)throw new IllegalStateException("offline");return values.get(key);}
        public void put(String key,String value,Duration ttl){if(unavailable)throw new IllegalStateException("offline");assertEquals(Duration.ofMinutes(2),ttl);values.put(key,value);}
    }
    private static AnnualReview.Stats stats(long count){return new AnnualReview.Stats(List.of(2025,2026),count,0,0,List.of(new Count("日常生活",count)));}
    @Test void hitOwnerAndYearIsolationAndFallback(){
        var backend=new MemoryBackend();var cache=new ReviewStatsCache(backend);
        var loads=new AtomicInteger();
        var load=(java.util.function.Supplier<AnnualReview.Stats>)()->stats(loads.incrementAndGet());
        assertEquals(1,cache.get("A",2025,load).total());
        assertEquals(1,cache.get("A",2025,load).total());
        assertEquals(2,cache.get("B",2025,load).total());
        assertEquals(3,cache.get("A",2026,load).total());
        backend.unavailable=true;
        assertEquals(4,cache.get("A",2025,load).total());
        assertEquals(5,ReviewStatsCache.disabled().get("A",2025,load).total());
    }
    @Test void rollbackPreservesWarmCacheAndCommitInvalidatesAllYears(){
        var cache=new ReviewStatsCache(new MemoryBackend());
        assertEquals(1,cache.get("A",2025,()->stats(1)).total());
        assertEquals(2,cache.get("A",2026,()->stats(2)).total());
        TransactionSynchronizationManager.initSynchronization();
        try {
            cache.invalidateAfterCommit("A");
            for(var sync:TransactionSynchronizationManager.getSynchronizations())sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
        }finally{TransactionSynchronizationManager.clearSynchronization();}
        assertEquals(1,cache.get("A",2025,()->stats(99)).total());
        TransactionSynchronizationManager.initSynchronization();
        try {
            cache.invalidateAfterCommit("A");
            for(var sync:TransactionSynchronizationManager.getSynchronizations()){sync.afterCommit();sync.afterCompletion(TransactionSynchronization.STATUS_COMMITTED);}
        }finally{TransactionSynchronizationManager.clearSynchronization();}
        assertEquals(0,cache.get("A",2025,()->stats(0)).total());
        assertEquals(3,cache.get("A",2026,()->stats(3)).total());
    }
    @Test void concurrentInvalidationDoesNotPublishStaleDataOrEvictAnotherOwner(){
        var backend=new MemoryBackend();
        var cache=new ReviewStatsCache(backend);
        cache.get("B",2025,()->stats(2));
        cache.get("A",2025,()->{
            cache.invalidateAfterCommit("A");
            return stats(1);
        });
        assertEquals(1,backend.values.size());
        assertEquals(2,cache.get("B",2025,()->fail("unrelated owner reloaded")).total());
        assertEquals(3,cache.get("A",2025,()->stats(3)).total());
    }
    @Test void evictingAnOwnerNeverRevivesAnOlderRedisValue(){
        var cache=new ReviewStatsCache(new MemoryBackend());
        cache.get("A",2025,()->stats(1));
        for(int i=0;i<ReviewStatsCache.MAX_OWNERS;i++)cache.get("B"+i,2025,()->stats(2));
        assertEquals(3,cache.get("A",2025,()->stats(3)).total());
    }
    @Test void omittedYearUsesResolvedYearAndEntryObjectsAreNotCached(){
        var cache=new ReviewStatsCache(new MemoryBackend());
        var overview=mock(ArchiveOverviewQueries.class);var reads=mock(ArchiveReadRepository.class);
        when(overview.years("A")).thenReturn(List.of(2026,2027));
        when(overview.yearStats("A",2026)).thenReturn(new ArchiveOverviewQueries.YearStats(1,0,0,List.of()));
        when(overview.yearStats("A",2027)).thenReturn(new ArchiveOverviewQueries.YearStats(2,0,0,List.of()));
        var dec=Clock.fixed(Instant.parse("2026-12-31T23:59:00Z"),ZoneOffset.UTC);
        var jan=Clock.fixed(Instant.parse("2027-01-01T00:00:00Z"),ZoneOffset.UTC);
        assertEquals(1,AnnualReview.load("A",null,reads,overview,cache,dec).total());
        assertEquals(1,AnnualReview.load("A",null,reads,overview,cache,dec).total());
        assertEquals(2,AnnualReview.load("A",null,reads,overview,cache,jan).total());
        verify(overview,times(1)).yearStats("A",2026);
        verify(reads,times(2)).findEntries(eq("A"),eq(new ArchiveReadRepository.EntrySearch(null,2026,null,null,true,false,0)));
    }
}
