package com.jianzhang.journal;

import com.jianzhang.journal.archive.port.ArchiveOverviewQueries;
import com.jianzhang.journal.archive.adapter.jdbc.JdbcArchiveOverviewQueries;
import org.springframework.jdbc.core.RowMapper;
import static com.jianzhang.journal.archive.domain.ArchiveModels.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest
class ArchiveOverviewQueriesTest {
    @Autowired ArchiveOverviewQueries reads;
    @Autowired ArchiveService archive;
    @Autowired JdbcTemplate db;
    private String owner(){return "overview-"+UUID.randomUUID();}
    private String stage(String owner){var form=new Forms.StageForm();form.setTitle("Synthetic chapter");return archive.saveStage(owner,null,form);}
    private String entry(String owner,String stage,int year,String category,boolean highlight){
        var form=new Forms.EntryForm();form.setTitle("Synthetic entry");form.setBody("Synthetic only");form.setStageId(stage);
        form.setOccurredOn(LocalDate.of(year,1,1));form.setCategory(category);form.setHighlight(highlight);return archive.saveEntry(owner,null,form,List.of());
    }
    protected String reflection(String owner,String stage,String entry,String body,LocalDateTime created){
        String id=UUID.randomUUID().toString();
        db.update("INSERT INTO reflections(id,owner,stage_id,entry_id,body,submission_key,created_at) VALUES(?,?,?,?,?,?,?)",id,owner,stage,entry,body,UUID.randomUUID().toString(),created);
        return id;
    }
    protected void legacyCrossOwnerReflection(String owner,String stage,String entry,String body,LocalDateTime created){
        reflection(owner,stage,entry,body,created);
    }
    @Test void latestPreviewRetainsLiveTargetOwnerExcerptAndUtcDate(){
        String owner=owner(),chapter=stage(owner),id=entry(owner,chapter,2026,"DAILY",false),other=owner();
        reflection(owner,chapter,null,"Older",LocalDateTime.of(2020,1,1,0,0));
        reflection(owner,null,id,"x".repeat(500),LocalDateTime.of(2050,1,2,23,59,59,987654000));
        reflection(other,stage(other),null,"Another owner",LocalDateTime.of(2051,1,1,0,0));
        // Deliberately inconsistent legacy row: the preview join must reject this cross-owner target.
        legacyCrossOwnerReflection(owner,null,entry(other,null,2026,"DAILY",false),"Foreign target",LocalDateTime.of(2052,1,1,0,0));
        var latest=reads.latestReflection(owner).orElseThrow();
        assertThat(latest.body()).hasSize(360);assertThat(latest.createdAt()).isEqualTo("2050-01-02");
        assertThat(latest.targetTitle()).isEqualTo("Synthetic entry");assertThat(latest.targetPath()).isEqualTo("/entries/"+id+"#reflections-heading");
        archive.changeTrash(owner,id,0,true);
        assertThat(reads.latestReflection(owner).orElseThrow().body()).isEqualTo("Older");
        assertThat(reads.latestReflection(owner())).isEmpty();
    }
    @Test void reflectionListsPreserveTargetPrecedenceOwnerOrderAndUtcProjection(){
        String owner=owner(),chapter=stage(owner),id=entry(owner,chapter,2026,"DAILY",false),other=owner();
        LocalDateTime time=LocalDateTime.of(2020,12,31,23,59,59,123456000);
        String first=reflection(owner,chapter,null,"first",time),second=reflection(owner,chapter,null,"second",time);
        legacyCrossOwnerReflection(other,chapter,null,"private",time);reflection(owner,null,id,"entry reflection",time);
        assertThat(reads.reflections(owner,chapter,id)).extracting(Reflection::id).containsExactlyElementsOf(List.of(first,second).stream().sorted().toList());
        assertThat(reads.reflections(owner,null,id)).singleElement().satisfies(item->{assertThat(item.body()).isEqualTo("entry reflection");assertThat(item.createdAt()).isEqualTo("2020-12-31");});
        assertThat(reads.reflections(owner,null,"missing")).isEmpty();assertThat(reads.reflections(owner(),chapter,null)).isEmpty();
    }
    @Test void overviewCountsRetainNullYearTrashHighlightDistinctStagesAndCategoryOrder(){
        String owner=owner(),chapter=stage(owner),other=owner();
        entry(owner,chapter,2026,"WORK",true);entry(owner,chapter,2026,"DAILY",false);entry(owner,null,2025,"WORK",true);
        String trash=entry(owner,null,2026,"DAILY",true);archive.changeTrash(owner,trash,0,true);
        var unknown=new Forms.EntryForm();unknown.setTitle("Undated");unknown.setBody("Synthetic");unknown.setPrecision("UNKNOWN");archive.saveEntry(owner,null,unknown,List.of());
        entry(other,null,2024,"TRAVEL",true);reflection(owner,chapter,null,"Synthetic reflection",LocalDateTime.of(2026,1,1,0,0));
        assertThat(reads.count(owner,"entries")).isEqualTo(4);assertThat(reads.count(owner,"unknown")).isEqualTo(4);
        assertThat(reads.count(owner,"highlights")).isEqualTo(2);assertThat(reads.count(owner,"reflections")).isEqualTo(1);
        assertThat(reads.years(owner)).containsExactly(2026,2025);assertThat(reads.yearCount(owner,2026,false)).isEqualTo(2);
        assertThat(reads.yearCount(owner,2026,true)).isEqualTo(1);assertThat(reads.yearStages(owner,2026)).isEqualTo(1);
        assertThat(reads.categoryCounts(owner,2026)).extracting(Count::label).containsExactlyElementsOf(CATEGORIES.stream().map(Option::label).toList());
        assertThat(reads.categoryCounts(owner,2026)).extracting(Count::count).containsExactly(1L,0L,0L,0L,1L,0L);
        assertThat(reads.years(owner())).isEmpty();assertThat(reads.yearCount(owner(),2026,false)).isZero();
    }

    @Test void categoryCountsUseOneQueryAndRetainDatabaseComparisonRules(){
        String owner=owner();
        String legacy=entry(owner,null,2026,"WORK",false);
        db.update("UPDATE entries SET category=? WHERE owner=? AND id=?","work",owner,legacy);
        entry(owner,null,2026,"DAILY",true);
        entry(owner(),null,2026,"TRAVEL",false);
        var calls=new ArrayList<String>();
        var counting=new JdbcTemplate(db.getDataSource()){
            @Override public <T> T queryForObject(String sql,RowMapper<T> mapper,Object... args){
                calls.add(sql);return super.queryForObject(sql,mapper,args);
            }
            @Override public <T> T queryForObject(String sql,Class<T> type,Object... args){
                calls.add(sql);return super.queryForObject(sql,type,args);
            }
        };
        var overview=new JdbcArchiveOverviewQueries(counting);
        for(int year:List.of(2026,1901)){
            calls.clear();
            var expected=CATEGORIES.stream().map(c->new Count(c.label(),
                db.queryForObject("SELECT COUNT(*) FROM entries WHERE owner=? AND deleted_at IS NULL AND EXTRACT(YEAR FROM occurred_on)=? AND category=?",
                    Long.class,owner,year,c.value()))).toList();
            assertThat(overview.categoryCounts(owner,year)).containsExactlyElementsOf(expected);
            assertThat(calls).hasSize(1);
        }
    }
}
