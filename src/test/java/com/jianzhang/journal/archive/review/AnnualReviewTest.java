package com.jianzhang.journal.archive.review;

import com.jianzhang.journal.archive.domain.ArchiveModels.Count;
import com.jianzhang.journal.archive.domain.ArchiveModels.Entry;
import com.jianzhang.journal.archive.port.ArchiveOverviewQueries;
import com.jianzhang.journal.archive.port.ArchiveReadRepository.EntrySearch;
import com.jianzhang.journal.archive.port.ArchiveReadRepository;
import com.jianzhang.journal.shared.ArchiveProblem;

import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AnnualReviewTest {
    private final ArchiveReadRepository reads = mock(ArchiveReadRepository.class);
    private final ArchiveOverviewQueries overview = mock(ArchiveOverviewQueries.class);
    private AnnualReview result(String owner, Integer year) { return AnnualReview.load(owner, year, reads, overview); }

    @Test void combinesOwnerScopedAnnualReportsAndLimitsFeaturedEntries() {
        var entry = new Entry("e", null, null, "title", "", "", null, "UNKNOWN",
            "DAILY", "", "", "", true, 0, false, "", "");
        var counts = List.of(new Count("日常生活", 3));
        when(overview.years("owner")).thenReturn(List.of(2022, 2025));
        when(overview.yearStats("owner",2024)).thenReturn(new ArchiveOverviewQueries.YearStats(26,21,2,counts));
        var search = new EntrySearch(null, 2024, null, null, true, false, 0);
        when(reads.findEntries("owner", search)).thenReturn(Collections.nCopies(21, entry));

        var result = result("owner", 2024);
        assertEquals(List.of(2025, 2024, 2022), result.years());
        assertEquals(26, result.total());
        assertEquals(21, result.highlights());
        assertEquals(2, result.stageCount());
        assertEquals(counts, result.categoryCounts());
        assertEquals(Collections.nCopies(20, entry), result.entries());
        verify(reads).findEntries("owner", search);
    }

    @Test void invalidYearIsRejectedBeforeAnyRead() {
        for(int invalid : List.of(0, 10000)){
            var ex = assertThrows(ArchiveProblem.class, () -> result("owner", invalid));
            assertEquals(400, ex.status());
            assertEquals("请选择有效年份。", ex.getMessage());
        }
        verifyNoInteractions(overview, reads);
    }

    @Test void defaultsToCurrentYearWithoutDuplicatingIt() {
        int current = LocalDate.now().getYear();
        when(overview.years("owner")).thenReturn(List.of(current));
        when(overview.yearStats("owner",current)).thenReturn(new ArchiveOverviewQueries.YearStats(0,0,0,List.of()));
        var result = result("owner", null);
        assertEquals(current, result.year());
        assertEquals(List.of(current), result.years());
    }
}
