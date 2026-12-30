package com.jianzhang.journal.archive.port;

import com.jianzhang.journal.archive.domain.ArchiveModels.Count;
import com.jianzhang.journal.archive.domain.ArchiveModels.Reflection;
import com.jianzhang.journal.archive.domain.ArchiveModels.ReflectionPreview;
import java.util.List;
import java.util.Optional;

/** Owner-scoped, read-only projections for reflections, the home page and annual review. */
public interface ArchiveOverviewQueries {
    List<Reflection> reflections(String owner,String stageId,String entryId);
    Optional<ReflectionPreview> latestReflection(String owner);
    long count(String owner,String what);
    List<Integer> years(String owner);
    record YearStats(long total,long highlights,long stageCount,List<Count> categoryCounts) {}
    YearStats yearStats(String owner,int year);
}
