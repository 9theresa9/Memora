package com.jianzhang.journal.archive.review;

import com.jianzhang.journal.archive.domain.ArchiveModels.Count;
import com.jianzhang.journal.archive.domain.ArchiveModels.Entry;
import com.jianzhang.journal.archive.port.ArchiveOverviewQueries;
import com.jianzhang.journal.archive.port.ArchiveReadRepository.EntrySearch;
import com.jianzhang.journal.archive.port.ArchiveReadRepository;
import com.jianzhang.journal.shared.ArchiveProblem;

import java.time.LocalDate;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Owner-scoped annual review with separately cached statistics. */
public record AnnualReview(int year, List<Integer> years, long total, long highlights, long stageCount,
                    List<Count> categoryCounts, List<Entry> entries) {
    record Stats(List<Integer> years,long total,long highlights,long stageCount,List<Count> categoryCounts) {}

    static AnnualReview load(String owner, Integer year, ArchiveReadRepository reads,
                             ArchiveOverviewQueries overview) {
        return load(owner,year,reads,overview,ReviewStatsCache.disabled(),Clock.systemDefaultZone());
    }
    public static AnnualReview load(String owner,Integer year,ArchiveReadRepository reads,
                             ArchiveOverviewQueries overview,ReviewStatsCache cache,Clock clock) {
        int selected = year == null ? LocalDate.now(clock).getYear() : year;
        if (selected < 1 || selected > 9999) throw new ArchiveProblem(400, "请选择有效年份。");
        var stats=cache.get(owner,selected,()->stats(owner,selected,overview));
        return new AnnualReview(selected,stats.years(),stats.total(),stats.highlights(),stats.stageCount(),stats.categoryCounts(),
            reads.findEntries(owner,new EntrySearch(null,selected,null,null,true,false,0)).stream().limit(20).toList());
    }
    private static Stats stats(String owner,int selected,ArchiveOverviewQueries overview){
        var years = new ArrayList<>(overview.years(owner));
        if (!years.contains(selected)) years.add(selected);
        years.sort(Comparator.reverseOrder());
        var totals=overview.yearStats(owner,selected);
        return new Stats(List.copyOf(years),totals.total(),totals.highlights(),totals.stageCount(),totals.categoryCounts());
    }
}
