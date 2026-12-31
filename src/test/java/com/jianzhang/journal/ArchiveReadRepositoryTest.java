package com.jianzhang.journal;

import com.jianzhang.journal.archive.application.ArchiveService;
import com.jianzhang.journal.archive.application.Forms;
import com.jianzhang.journal.archive.port.ArchiveReadRepository.EntrySearch;
import com.jianzhang.journal.archive.port.ArchiveReadRepository;
import com.jianzhang.journal.shared.ArchiveProblem;

import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest
class ArchiveReadRepositoryTest {
    @Autowired ArchiveReadRepository reads;
    @Autowired ArchiveService archive;
    private String stage(String owner,String title){var form=new Forms.StageForm();form.setTitle(title);return archive.saveStage(owner,null,form);}
    private String entry(String owner,String stage,String title){var form=new Forms.EntryForm();form.setTitle(title);form.setBody("synthetic body");form.setStageId(stage);form.setOccurredOn(LocalDate.of(2026,10,19));return archive.saveEntry(owner,null,form,List.of());}
    private static EntrySearch filter(String q,boolean trash,int page){return new EntrySearch(q,null,null,null,false,trash,page);}
    @Test void ownerScopeAndMissingOrTrashedRowsArePreserved() {
        String owner="read-"+UUID.randomUUID(),chapter=stage(owner,"Private stage"),id=entry(owner,chapter,"Private entry");
        assertThat(reads.findStages(owner)).extracting(item->item.id()).containsExactly(chapter);
        assertThat(reads.findStage(owner,chapter)).isPresent();assertThat(reads.findStage("other",chapter)).isEmpty();
        assertThat(reads.findEntry(owner,id,false)).isPresent();assertThat(reads.findEntry("other",id,true)).isEmpty();
        archive.changeTrash(owner,id,0,true);
        assertThat(reads.findEntry(owner,id,false)).isEmpty();assertThat(reads.findEntry(owner,id,true).orElseThrow().deleted()).isTrue();
        assertThat(reads.findEntries(owner,filter(null,false,0))).isEmpty();assertThat(reads.findEntries(owner,filter(null,true,0))).extracting(item->item.id()).containsExactly(id);
        assertThatThrownBy(()->archive.entry("other",id,true)).isInstanceOf(ArchiveProblem.class).extracting("status").isEqualTo(404);
    }
    @Test void literalSearchAndStageJoinsRetainOriginalFilters() {
        String owner="search-"+UUID.randomUUID(),chapter=stage(owner,"Chapter");String literal=entry(owner,chapter,"100%_! literal");entry(owner,chapter,"100xx other");
        assertThat(reads.findEntries(owner,filter("%_!",false,0))).extracting(item->item.id()).containsExactly(literal);
        var result=archive.entries(owner,"LITERAL",2026,"DAILY",chapter,false,false,0);
        assertThat(result).hasSize(1);assertThat(result.getFirst().stageTitle()).isEqualTo("Chapter");
        assertThat(archive.stageEntries(owner,chapter)).hasSize(2);
        assertThatThrownBy(()->archive.entries("other",null,null,null,chapter,false,false,0)).isInstanceOf(ArchiveProblem.class).extracting("status").isEqualTo(404);
        assertThatThrownBy(()->archive.entries(owner,"x".repeat(201),null,null,null,false,false,0)).isInstanceOf(ArchiveProblem.class).extracting("status").isEqualTo(400);
        assertThatThrownBy(()->archive.entries(owner,null,10000,null,null,false,false,0)).isInstanceOf(ArchiveProblem.class).extracting("status").isEqualTo(400);
    }
    @Test void pagingRetainsTwentyPlusOneAndBounds() {
        String owner="page-"+UUID.randomUUID();for(int index=0;index<23;index++)entry(owner,null,"Entry "+index);
        var first=reads.findEntries(owner,filter(null,false,0));var next=reads.findEntries(owner,filter(null,false,1));
        assertThat(first).hasSize(21);assertThat(next).hasSize(3);assertThat(first.get(20).id()).isEqualTo(next.getFirst().id());
        assertThat(reads.findEntries(owner,filter(null,false,-1))).isEqualTo(first);
        assertThat(reads.findEntries(owner,filter(null,false,Integer.MAX_VALUE))).isEmpty();
    }
}
