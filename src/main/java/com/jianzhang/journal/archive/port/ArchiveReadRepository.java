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
    default List<Entry> findEntries(String owner,EntrySearch search){return findEntries(owner,search,false);}
    List<Entry> findEntries(String owner,EntrySearch search,boolean cards);
    record TopicLink(String entryId,Entry entry) {}
    List<TopicLink> findTopicEntries(String owner,String topicId);
    record Shortcut(String id,String title,java.time.LocalDate date) {}
    List<Shortcut> anniversaries(String owner,java.time.LocalDate today);
    List<Shortcut> suggestions(String owner,String keyword,java.time.LocalDate date);
    default List<Entry> findRecentEntries(String owner){return findRecentEntries(owner,false);}
    List<Entry> findRecentEntries(String owner,boolean cards);
    List<Entry> findStageEntries(String owner,String id);
}
