package com.jianzhang.journal;

import com.jianzhang.journal.archive.port.ArchiveOverviewQueries;
import com.jianzhang.journal.archive.port.ArchiveReadRepository;
import com.jianzhang.journal.archive.port.ArchiveReadRepository.EntrySearch;
import com.jianzhang.journal.archive.domain.ArchiveModels.Entry;
import com.jianzhang.journal.archive.domain.ArchiveModels.Count;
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
        when(overview.yearCount("owner", 2024, false)).thenReturn(26L);
        when(overview.yearCount("owner", 2024, true)).thenReturn(21L);
        when(overview.yearStages("owner", 2024)).thenReturn(2L);
        when(overview.categoryCounts("owner", 2024)).thenReturn(counts);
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
        var result = result("owner", null);
        assertEquals(current, result.year());
        assertEquals(List.of(current), result.years());
    }
}
