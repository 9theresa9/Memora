package com.jianzhang.journal;

import com.jianzhang.journal.archive.domain.ArchiveModels.Count;
import com.jianzhang.journal.archive.domain.ArchiveModels.Entry;
import com.jianzhang.journal.archive.port.ArchiveOverviewQueries;
import com.jianzhang.journal.archive.port.ArchiveReadRepository;
import com.jianzhang.journal.archive.port.ArchiveReadRepository.EntrySearch;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** One annual archive read model shared by JSON and server-rendered views. */
record AnnualReview(int year, List<Integer> years, long total, long highlights, long stageCount,
                    List<Count> categoryCounts, List<Entry> entries) {
    static AnnualReview load(String owner, Integer year, ArchiveReadRepository reads,
                             ArchiveOverviewQueries overview) {
        int selected = year == null ? LocalDate.now().getYear() : year;
        if (selected < 1 || selected > 9999) throw new ArchiveProblem(400, "请选择有效年份。");
        var years = new ArrayList<>(overview.years(owner));
        if (!years.contains(selected)) years.add(selected);
        years.sort(Comparator.reverseOrder());
        return new AnnualReview(selected, years, overview.yearCount(owner, selected, false),
            overview.yearCount(owner, selected, true), overview.yearStages(owner, selected),
            overview.categoryCounts(owner, selected),
            reads.findEntries(owner, new EntrySearch(null, selected, null, null, true, false, 0))
                .stream().limit(20).toList());
    }
}
