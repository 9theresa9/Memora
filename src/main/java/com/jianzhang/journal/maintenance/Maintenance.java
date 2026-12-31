package com.jianzhang.journal.maintenance;

import com.jianzhang.journal.backup.DatabaseSnapshot;
import com.jianzhang.journal.backup.EncryptedSnapshot;
import com.jianzhang.journal.media.adapter.storage.DiskPhotoStorage;
import com.jianzhang.journal.media.port.PhotoStorage;

import java.io.Console;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Arrays;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
public class Maintenance implements ApplicationRunner {
    private final Environment env;private final JdbcTemplate db;private final PasswordEncoder encoder;private final PhotoStorage storage;
    public Maintenance(Environment env,JdbcTemplate db,PasswordEncoder encoder){this(env,db,encoder,DiskPhotoStorage.defaults());}
    @org.springframework.beans.factory.annotation.Autowired
    public Maintenance(Environment env,JdbcTemplate db,PasswordEncoder encoder,PhotoStorage storage){this.env=env;this.db=db;this.encoder=encoder;this.storage=storage;}
    @Override public void run(ApplicationArguments args)throws Exception{
        String command=env.getProperty("journal.command","");if(command.isBlank())return;
        switch(command){case "photo-migrate"->photoMigration();case "photo-inventory"->System.out.println(new PhotoMigration(db,storage).inventory());case "create-owner"->owner(false);case "reset-password"->owner(true);case "backup"->backup();case "portable-backup"->portableBackup();case "restore"->restore();case "backup-encrypted","restore-encrypted","verify-encrypted"->encrypted(command);default->throw new IllegalArgumentException("Unknown maintenance command");}
    }
    private void photoMigration(){
        String mode=env.getProperty("journal.photo-migration-mode","verify");boolean apply=env.getProperty("journal.photo-migration-apply",Boolean.class,false);
        if(apply&&!env.getProperty("journal.offline-confirm",Boolean.class,false))throw new IllegalArgumentException("Stop the website and confirm --journal.offline-confirm=true before applying a photo migration");
        var report=new PhotoMigration(db,storage).run(mode,apply);
        System.out.println((apply?"Photo storage migration completed: ":"Dry-run completed; no bytes or metadata changed: ")+report+". Retained BLOBs/files were not deleted. This does not recover camera-original bytes from legacy re-encoded photos.");
    }
    private void owner(boolean reset){
        Console console=System.console();if(console==null)throw new IllegalStateException("Owner setup requires an interactive terminal. Do not pass passwords through arguments or environment variables.");
        if(!reset&&db.queryForObject("SELECT COUNT(*) FROM users",Integer.class)>0)throw new IllegalStateException("An owner already exists. Public signup and repeated bootstrap are disabled.");
        String username=console.readLine("账号名（3–80 位字母、数字、点、下划线或短横线）: ");if(username==null||!username.matches("[a-zA-Z0-9_.-]{3,80}"))throw new IllegalArgumentException("Invalid username");
        if(reset&&db.queryForObject("SELECT COUNT(*) FROM users WHERE username=?",Integer.class,username)!=1)throw new IllegalArgumentException("This owner account does not exist.");
        char[] password=console.readPassword("密码（至少 14 个字符；不会显示）: "),confirm=console.readPassword("再次输入密码: ");
        try{if(password==null||confirm==null||password.length<14||new String(password).getBytes(StandardCharsets.UTF_8).length>72||!Arrays.equals(password,confirm))throw new IllegalArgumentException("Passwords must match, contain at least 14 characters and no more than 72 UTF-8 bytes.");String hash=encoder.encode(java.nio.CharBuffer.wrap(password));if(reset)db.update("UPDATE users SET password_hash=? WHERE username=?",hash,username);else db.update("INSERT INTO users(username,password_hash) VALUES(?,?)",username,hash);console.printf(reset?"密码已更新。请重新启动网站后登录，旧会话已随停服失效。%n":"账号已创建。请重新启动网站后登录。%n");}finally{if(password!=null)Arrays.fill(password,'\0');if(confirm!=null)Arrays.fill(confirm,'\0');}
    }
    private void portableBackup()throws Exception {
        String destination=env.getProperty("journal.backup-path","");
        if(destination.isBlank())throw new IllegalArgumentException("Set --journal.backup-path to a new local .zip file");
        new DatabaseSnapshot(db,storage).write(Path.of(destination));
        System.out.println("Private full snapshot written, including account hashes and photos: "+Path.of(destination).toAbsolutePath());
    }
    private void restore()throws Exception {
        String source=env.getProperty("journal.restore-path","");
        if(source.isBlank())throw new IllegalArgumentException("Set --journal.restore-path to a trusted full snapshot");
        boolean apply=env.getProperty("journal.restore-apply",Boolean.class,false);
        new DatabaseSnapshot(db,storage).restore(Path.of(source),!apply);
        System.out.println(apply?"Full snapshot restored into the empty target database and photo directory.":"Dry-run passed: snapshot validated and target database and photo directory are empty. No content was written. Use --journal.restore-apply=true to import.");
    }
    private void encrypted(String command)throws Exception {
        Console console=System.console();
        if(console==null)throw new IllegalStateException("Encrypted snapshot commands require an interactive terminal. Never pass passphrases through arguments, configuration, or environment variables.");
        boolean backup=command.equals("backup-encrypted");
        String path=env.getProperty(backup?"journal.backup-path":"journal.restore-path","");
        if(path.isBlank())throw new IllegalArgumentException(backup?"Set --journal.backup-path to a new local .jzb file":"Set --journal.restore-path to a trusted encrypted snapshot");
        char[] passphrase=console.readPassword("Snapshot passphrase (14–1024 characters; hidden): ");
        char[] confirmation=null;
        try {
            if(backup){confirmation=console.readPassword("Confirm snapshot passphrase: ");if(passphrase==null||!Arrays.equals(passphrase,confirmation))throw new IllegalArgumentException("Passphrases must match");}
            EncryptedSnapshot snapshots=new EncryptedSnapshot(db,storage);
            if(backup){snapshots.write(Path.of(path),passphrase);console.printf("Encrypted full snapshot generated and locally authenticated: %s%n",Path.of(path).toAbsolutePath());}
            else if(command.equals("verify-encrypted")) {
                snapshots.verify(Path.of(path),passphrase);
                console.printf("Cryptographic and content verification passed. No application content was written; this is not a restore drill.%n");
            } else {
                boolean apply=env.getProperty("journal.restore-apply",Boolean.class,false);
                snapshots.restore(Path.of(path),passphrase,!apply);
                console.printf(apply?"Authenticated full snapshot restored into the empty target database and photo directory.%n":"Dry-run passed: full authentication, snapshot validation and empty-target checks completed. No content was written.%n");
            }
        } finally {if(passphrase!=null)Arrays.fill(passphrase,'\0');if(confirmation!=null)Arrays.fill(confirmation,'\0');}
    }
    private void backup()throws Exception{
        try(var connection=java.util.Objects.requireNonNull(db.getDataSource()).getConnection()) {
            if(!"H2".equals(connection.getMetaData().getDatabaseProductName())||DatabaseSnapshot.databaseVersion(connection)>=4) {portableBackup();return;}
        }

        String destination=env.getProperty("journal.backup-path","");if(destination.isBlank())throw new IllegalArgumentException("Set --journal.backup-path to a new local .zip file");Path target=Path.of(destination).toAbsolutePath().normalize();if(!target.toString().endsWith(".zip")||Files.exists(target))throw new IllegalArgumentException("Backup must be a new .zip path; existing files are never overwritten");
        Path parent=target.getParent();Files.createDirectories(parent);
        if(!Files.getFileStore(parent).supportsFileAttributeView("posix"))throw new IllegalStateException("Private backup creation requires a POSIX filesystem; use a private Linux server directory.");
        var directoryPermissions=java.nio.file.attribute.PosixFilePermissions.asFileAttribute(java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"));
        var filePermissions=java.nio.file.attribute.PosixFilePermissions.asFileAttribute(java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
        Path privateDirectory=Files.createTempDirectory(parent,".jianzhang-backup-",directoryPermissions);
        Path temporary=null;
        try{
            temporary=Files.createTempFile(privateDirectory,"snapshot-",".zip",filePermissions);
            db.execute("BACKUP TO '"+temporary.toString().replace("'","''")+"'");
            Files.setPosixFilePermissions(temporary,java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
            // Hard-link publication is atomic and fails if the destination already exists.
            // A plain ATOMIC_MOVE is allowed to replace an existing target on some platforms.
            Files.createLink(target,temporary);
        }finally{
            if(temporary!=null)Files.deleteIfExists(temporary);
            Files.deleteIfExists(privateDirectory);
        }
        System.out.println("Backup written. This private archive includes password hashes and photos: "+target);
    }
}
