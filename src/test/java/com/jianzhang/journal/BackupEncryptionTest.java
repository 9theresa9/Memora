package com.jianzhang.journal;

import java.io.*;
import java.lang.reflect.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.*;
import java.util.zip.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import static org.assertj.core.api.Assertions.*;

class BackupEncryptionTest {
    @TempDir Path directory;
    private static char[] passphrase(){return "synthetic archive passphrase 2026".toCharArray();}
    private JdbcTemplate database() {
        String url="jdbc:h2:mem:encrypted-"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1";
        Flyway.configure().dataSource(url,"sa","").load().migrate();
        return new JdbcTemplate(new DriverManagerDataSource(url,"sa",""));
    }
    private JdbcTemplate source(){var db=database();db.update("INSERT INTO users(username,password_hash) VALUES('encrypted-owner','synthetic-secret-hash')");db.update("INSERT INTO stages(id,owner,title,summary,submission_key) VALUES('encrypted-stage','encrypted-owner','Sensitive title','Sensitive private memory','encrypted-stage-key')");return db;}
    // Reflection keeps the initial feature-missing run executable before the implementation exists.
    private static Class<?> type(){try{return Class.forName("com.jianzhang.journal.EncryptedSnapshot");}catch(ClassNotFoundException e){throw new AssertionError("Encrypted snapshot functionality is missing",e);}}
    private static void invoke(JdbcTemplate db,String name,Class<?>[] signature,Object...args)throws Exception {
        var constructor=type().getDeclaredConstructor(JdbcTemplate.class);constructor.setAccessible(true);
        var method=type().getDeclaredMethod(name,signature);method.setAccessible(true);
        try{method.invoke(constructor.newInstance(db),args);}catch(InvocationTargetException e){if(e.getCause() instanceof Exception error)throw error;throw e;}
    }
    private static void write(JdbcTemplate db,Path file)throws Exception{invoke(db,"write",new Class<?>[]{Path.class,char[].class},file,passphrase());}
    private static void restore(JdbcTemplate db,Path file,char[] key,boolean dryRun)throws Exception{invoke(db,"restore",new Class<?>[]{Path.class,char[].class,boolean.class},file,key,dryRun);}
    private static void encryptFixture(Path plain,Path destination)throws Exception {
        byte[] salt=new byte[16],nonce=new byte[12];new java.security.SecureRandom().nextBytes(salt);new java.security.SecureRandom().nextBytes(nonce);
        byte[] header=ByteBuffer.allocate(48).put("JZENC001".getBytes(StandardCharsets.US_ASCII)).putInt(1).putInt(600_000).put(salt).put(nonce).putInt(1).array();
        var spec=new javax.crypto.spec.PBEKeySpec(passphrase(),salt,600_000,256);
        byte[] key=javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        var cipher=javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");cipher.init(javax.crypto.Cipher.ENCRYPT_MODE,new javax.crypto.spec.SecretKeySpec(key,"AES"),new javax.crypto.spec.GCMParameterSpec(128,nonce));cipher.updateAAD(header);
        try(var out=Files.newOutputStream(destination,StandardOpenOption.CREATE_NEW)){out.write(header);out.write(cipher.doFinal(Files.readAllBytes(plain)));}finally{Arrays.fill(key,(byte)0);spec.clearPassword();}
    }
    private static void empty(JdbcTemplate db){for(String table:List.of("users","stages","entries"))assertThat(db.queryForObject("SELECT COUNT(*) FROM "+table,Integer.class)).isZero();}

    @Test void encryptedRoundTripIsRandomPrivateAndDryRunDoesNotWrite()throws Exception {
        var source=source();Path first=directory.resolve("first.jzb"),second=directory.resolve("second.jzb");write(source,first);write(source,second);
        assertThat(Files.readAllBytes(first)).isNotEqualTo(Files.readAllBytes(second));
        assertThat(new String(Files.readAllBytes(first),StandardCharsets.ISO_8859_1)).doesNotContain("synthetic-secret-hash","Sensitive private memory");
        assertThat(Files.getPosixFilePermissions(first)).isEqualTo(PosixFilePermissions.fromString("rw-------"));
        var target=database();restore(target,first,passphrase(),true);empty(target);restore(target,first,passphrase(),false);
        LogicalBackupTest.assertSame(source,target);
        assertThatThrownBy(()->restore(target,first,passphrase(),true)).isInstanceOf(IllegalStateException.class).hasMessageContaining("empty");
        assertThat(Files.list(directory).map(p->p.getFileName().toString()).toList()).containsExactlyInAnyOrder("first.jzb","second.jzb");
    }
    @Test void verificationInspectsContentWithoutRequiringAnEmptyTargetOrWritingRows()throws Exception {
        var source=source();Path file=directory.resolve("verify.jzb");write(source,file);
        invoke(source,"verify",new Class<?>[]{Path.class,char[].class},file,passphrase());
        assertThat(source.queryForObject("SELECT COUNT(*) FROM users",Integer.class)).isEqualTo(1);
        assertThat(source.queryForObject("SELECT summary FROM stages",String.class)).isEqualTo("Sensitive private memory");
        assertThatThrownBy(()->invoke(source,"verify",new Class<?>[]{Path.class,char[].class},file,"wrong synthetic passphrase".toCharArray())).isInstanceOf(IOException.class);
    }
    @Test void wrongKeyEveryTamperAndTruncationFailBeforeAnyDatabaseWrites()throws Exception {
        Path original=directory.resolve("original.jzb");write(source(),original);byte[] bytes=Files.readAllBytes(original);var target=database();
        assertThatThrownBy(()->restore(target,original,"wrong synthetic passphrase".toCharArray(),false)).isInstanceOf(IOException.class);empty(target);
        int n=0;for(int location:new int[]{0,12,20,35,bytes.length/2,bytes.length-1}) {
            byte[] corrupted=bytes.clone();corrupted[location]^=1;Path bad=directory.resolve("bad-"+(n++)+".jzb");Files.write(bad,corrupted);
            assertThatThrownBy(()->restore(target,bad,passphrase(),false)).isInstanceOf(IOException.class);empty(target);
        }
        for(int length:new int[]{0,1,47,bytes.length-1}){Path bad=directory.resolve("truncated-"+length+".jzb");Files.write(bad,Arrays.copyOf(bytes,length));assertThatThrownBy(()->restore(target,bad,passphrase(),false)).isInstanceOf(IOException.class);empty(target);}
        Path extra=directory.resolve("extra.jzb");Files.write(extra,Arrays.copyOf(bytes,bytes.length+1));assertThatThrownBy(()->restore(target,extra,passphrase(),false)).isInstanceOf(IOException.class);empty(target);
    }
    @Test void authenticatedInnerChecksumFailureAlsoCannotWriteRows()throws Exception {
        var source=source();Path plain=directory.resolve("plain.zip"),bad=directory.resolve("bad.zip"),encrypted=directory.resolve("bad.jzb");new DatabaseSnapshot(source).write(plain);
        try(var zip=new ZipInputStream(Files.newInputStream(plain));var out=new ZipOutputStream(Files.newOutputStream(bad))){ZipEntry e;while((e=zip.getNextEntry())!=null){out.putNextEntry(new ZipEntry(e.getName()));byte[] bytes=zip.readAllBytes();if(e.getName().equals("manifest.properties")){String content=new String(bytes,StandardCharsets.ISO_8859_1);bytes=content.replaceFirst("sha256=[0-9a-f]{64}","sha256="+"0".repeat(64)).getBytes(StandardCharsets.ISO_8859_1);}out.write(bytes);out.closeEntry();}}
        encryptFixture(bad,encrypted);var target=database();assertThatThrownBy(()->restore(target,encrypted,passphrase(),false)).isInstanceOf(IOException.class).hasMessageContaining("checksum");empty(target);
    }
    @Test void refusesOverwriteIncludingDanglingSymlinksAndNeverLeavesPartialPublishedFile()throws Exception {
        var source=source();Path target=directory.resolve("existing.jzb");Files.writeString(target,"do not touch");
        assertThatThrownBy(()->write(source,target)).isInstanceOf(IllegalArgumentException.class);assertThat(Files.readString(target)).isEqualTo("do not touch");
        Path symlink=directory.resolve("symlink.jzb");Files.createSymbolicLink(symlink,directory.resolve("missing"));assertThatThrownBy(()->write(source,symlink)).isInstanceOf(IllegalArgumentException.class);assertThat(Files.isSymbolicLink(symlink)).isTrue();
        Path invalid=directory.resolve("invalid.jzb");assertThatThrownBy(()->invoke(source,"write",new Class<?>[]{Path.class,char[].class},invalid,new char[0])).isInstanceOf(IllegalArgumentException.class);assertThat(Files.exists(invalid)).isFalse();
    }
    @Test void concurrentPublishersCannotReplaceTheFirstCompleteEncryptedFile()throws Exception {
        var source=source();Path file=directory.resolve("race.jzb");var executor=java.util.concurrent.Executors.newFixedThreadPool(2);var start=new java.util.concurrent.CountDownLatch(1);
        var scans=new java.util.concurrent.atomic.AtomicInteger();
        var observed=new JdbcTemplate(new DelegatingDataSource(source.getDataSource()){
            @Override public java.sql.Connection getConnection() throws java.sql.SQLException {
                scans.incrementAndGet();
                return super.getConnection();
            }
        });
        java.util.concurrent.Callable<Boolean> publish=()->{start.await();try{write(observed,file);return true;}catch(FileAlreadyExistsException|IllegalArgumentException expected){return false;}};
        try {
            var first=executor.submit(publish);var second=executor.submit(publish);start.countDown();
            assertThat(List.of(first.get(30,java.util.concurrent.TimeUnit.SECONDS),second.get(30,java.util.concurrent.TimeUnit.SECONDS))).containsExactlyInAnyOrder(true,false);
            assertThat(scans.get()).as("one database snapshot per contested destination").isOne();
            var target=database();restore(target,file,passphrase(),false);LogicalBackupTest.assertSame(source,target);
            try(var paths=Files.list(directory)){assertThat(paths.map(p->p.getFileName().toString()).toList()).containsExactly("race.jzb");}
        }finally{executor.shutdownNow();}
    }
    @Test void invalidInnerSnapshotNeverPublishesEncryptedDestinationOrLeavesPlaintext()throws Exception {
        var source=source();source.update("INSERT INTO entries(id,owner,stage_id,title,body,feelings,date_precision,category,mood,place,tags,submission_key) VALUES('bad-entry','different-owner','encrypted-stage','Invalid','Body','','UNKNOWN','DAILY','','','','bad-key')");
        Path file=directory.resolve("invalid-source.jzb");assertThatThrownBy(()->write(source,file)).isInstanceOf(IOException.class);
        try(var paths=Files.list(directory)){assertThat(paths.toList()).isEmpty();}
        // A failed writer must release the reservation before the next attempt.
        assertThatThrownBy(()->write(source,file)).isInstanceOf(IOException.class).isNotInstanceOf(FileAlreadyExistsException.class);
    }
    @Test void boundedHeaderRejectsAttackerChosenKdfWorkBeforeDerivingKey()throws Exception {
        Path file=directory.resolve("header.jzb");write(source(),file);byte[] bytes=Files.readAllBytes(file);ByteBuffer.wrap(bytes).putInt(12,Integer.MAX_VALUE);Files.write(file,bytes);var target=database();
        org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(Duration.ofSeconds(2),()->assertThatThrownBy(()->restore(target,file,passphrase(),false)).isInstanceOf(IOException.class));empty(target);
    }
    @Test void oversizedSparseInputIsRejectedBeforeKdfOrDatabaseAccess()throws Exception {
        Path file=directory.resolve("oversized.jzb");try(var channel=Files.newByteChannel(file,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE)){channel.position(20L*1024*1024*1024+64);channel.write(ByteBuffer.wrap(new byte[]{0}));}
        var target=database();org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(Duration.ofSeconds(2),()->assertThatThrownBy(()->restore(target,file,passphrase(),false)).isInstanceOf(IOException.class).hasMessageContaining("size"));empty(target);
    }
    @Test void allEncryptedCommandsRequireInteractiveConsoleAndIgnoreEnvironmentPassphrases() {
        for(String command:List.of("backup-encrypted","restore-encrypted","verify-encrypted")){
            var env=new MockEnvironment().withProperty("journal.command",command).withProperty("journal.passphrase","must-never-be-consumed").withProperty("journal.backup-path",directory.resolve("console.jzb").toString()).withProperty("journal.restore-path",directory.resolve("console.jzb").toString());
            assertThatThrownBy(()->new Maintenance(env,database(),new BCryptPasswordEncoder()).run(new DefaultApplicationArguments())).isInstanceOf(IllegalStateException.class).hasMessageContaining("interactive");
        }
        assertThat(Files.exists(directory.resolve("console.jzb"))).isFalse();
    }
}
