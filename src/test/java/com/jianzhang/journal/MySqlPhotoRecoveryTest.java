package com.jianzhang.journal;

import com.jianzhang.journal.archive.application.ArchiveService;
import com.jianzhang.journal.media.application.PhotoAssets;
import com.jianzhang.journal.shared.ArchiveProblem;

import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Runs the same disk/owner/recovery/transaction contracts against the disposable real MySQL schema. */
@SpringBootTest
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
@EnabledIfEnvironmentVariable(named="MYSQL_TEST_URL",matches="jdbc:mysql:.*")
class MySqlPhotoRecoveryTest extends PhotoRecoveryTest {
    @org.springframework.beans.factory.annotation.Autowired PhotoAssets assets;
    @org.junit.jupiter.api.Test void concurrentFutureVersionCannotRestoreSeventhPhoto()throws Exception{
        String id=entry(java.util.List.of(image(),image(),image(),image(),image()));
        String one=java.util.UUID.randomUUID().toString(),two=java.util.UUID.randomUUID().toString();
        for(String photo:java.util.List.of(one,two))db.update("INSERT INTO photos(id,entry_id,content_type,image_data,deleted_at) VALUES(?,?,?,?,CURRENT_TIMESTAMP)",photo,id,"image/png",original());
        var locked=new java.util.concurrent.CountDownLatch(1);var release=new java.util.concurrent.CountDownLatch(1);var snapshot=new java.util.concurrent.CountDownLatch(1);
        var observed=new org.springframework.jdbc.core.JdbcTemplate(db.getDataSource()){
            @Override public <T> java.util.List<T> query(String sql,org.springframework.jdbc.core.RowMapper<T> mapper,Object...args){var result=super.query(sql,mapper,args);if(sql.startsWith("SELECT e.*"))snapshot.countDown();return result;}
        };
        var secondService=new ArchiveService(observed,assets,new com.jianzhang.journal.archive.adapter.jdbc.JdbcArchiveReadRepository(observed),new com.jianzhang.journal.archive.adapter.jdbc.JdbcArchiveOverviewQueries(observed));
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactions);tx.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_REPEATABLE_READ);
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)){
            var first=pool.submit(()->tx.execute(status->{archive.restorePhoto(owner,id,one,0);locked.countDown();try{if(!release.await(10,java.util.concurrent.TimeUnit.SECONDS))throw new IllegalStateException("test release timed out");}catch(InterruptedException e){throw new RuntimeException(e);}return true;}));
            org.assertj.core.api.Assertions.assertThat(locked.await(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            var second=pool.submit(()->{try{tx.execute(status->{secondService.restorePhoto(owner,id,two,1);return true;});return false;}catch(ArchiveProblem expected){return expected.status()==400||expected.status()==409;}});
            // Before the fix the ordinary SELECT opens a stale snapshot before waiting on UPDATE.
            // With a locking first read it cannot reach that SELECT until the first transaction commits.
            snapshot.await(1,java.util.concurrent.TimeUnit.SECONDS);release.countDown();
            org.assertj.core.api.Assertions.assertThat(first.get(15,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            org.assertj.core.api.Assertions.assertThat(second.get(15,java.util.concurrent.TimeUnit.SECONDS)).as("the seventh active photo must be refused").isTrue();
        }finally{release.countDown();}
        org.assertj.core.api.Assertions.assertThat(archive.photos(owner,id)).hasSize(6);
    }
    @DynamicPropertySource static void mysql(DynamicPropertyRegistry properties){MySqlIntegrationTest.mysql(properties);}
}
