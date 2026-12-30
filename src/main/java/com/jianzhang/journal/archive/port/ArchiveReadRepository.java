package com.jianzhang.journal.archive.port;

import com.jianzhang.journal.archive.domain.ArchiveModels.Entry;
import com.jianzhang.journal.archive.domain.ArchiveModels.Stage;
import java.util.List;
import java.util.Optional;

/** Owner-scoped stage/entry reads. Application validation and missing-item errors remain in the use case. */
public interface ArchiveReadRepository {
    record EntrySearch(String q,Integer year,String category,String stageId,boolean highlight,boolean trash,int page) {}
    List<Stage> findStages(String owner);
    Optional<Stage> findStage(String owner,String id);
    Optional<Entry> findEntry(String owner,String id,boolean includeTrash);
    List<Entry> findEntries(String owner,EntrySearch search);
    record TopicLink(String entryId,Entry entry) {}
    List<TopicLink> findTopicEntries(String owner,String topicId);
    record Shortcut(String id,String title,java.time.LocalDate date) {}
    List<Shortcut> anniversaries(String owner,java.time.LocalDate today);
    List<Shortcut> suggestions(String owner,String keyword,java.time.LocalDate date);
    List<Entry> findRecentEntries(String owner);
    List<Entry> findStageEntries(String owner,String id);
}
