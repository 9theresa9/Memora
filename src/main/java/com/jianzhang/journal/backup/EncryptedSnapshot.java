package com.jianzhang.journal.backup;

import com.jianzhang.journal.media.adapter.storage.DiskPhotoStorage;
import com.jianzhang.journal.media.port.PhotoStorage;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import org.bouncycastle.crypto.InvalidCipherTextException;
import org.bouncycastle.crypto.engines.AESEngine;
import org.bouncycastle.crypto.modes.GCMBlockCipher;
import org.bouncycastle.crypto.modes.GCMModeCipher;
import org.bouncycastle.crypto.params.AEADParameters;
import org.bouncycastle.crypto.params.KeyParameter;
import org.springframework.jdbc.core.JdbcTemplate;

/** Trusted offline administrator tool. No web endpoint, persisted key, or noninteractive secret input. */
public final class EncryptedSnapshot {
    private static final byte[] MAGIC="JZENC001".getBytes(StandardCharsets.US_ASCII);
    private static final int HEADER_BYTES=48, TAG_BYTES=16, ITERATIONS=600_000;
    private static final long MAX_BYTES=20L*1024*1024*1024;
    private static final SecureRandom RANDOM=new SecureRandom();
    // Avoid duplicate scans in this JVM. The final atomic link still protects across processes.
    private static final Set<Path> ACTIVE_WRITES=ConcurrentHashMap.newKeySet();
    private final JdbcTemplate db;private final PhotoStorage storage;
    public EncryptedSnapshot(JdbcTemplate db){this(db,DiskPhotoStorage.defaults());}
    public EncryptedSnapshot(JdbcTemplate db,PhotoStorage storage){this.db=db;this.storage=Objects.requireNonNull(storage);}

    public void write(Path destination,char[] passphrase)throws Exception {
        validatePassphrase(passphrase);
        Path target=destination.toAbsolutePath().normalize();
        if(!ACTIVE_WRITES.add(target))throw new FileAlreadyExistsException(target.toString());
        try {
            writeReserved(target,passphrase);
        } finally {
            ACTIVE_WRITES.remove(target);
        }
    }

    private void writeReserved(Path target,char[] passphrase)throws Exception {
        if(!target.toString().endsWith(".jzb")||Files.exists(target,LinkOption.NOFOLLOW_LINKS))
            throw new IllegalArgumentException("Encrypted backup must be a new .jzb path; existing files are never overwritten");
        Path directory=privateDirectory(target.getParent());
        Path plain=directory.resolve("snapshot.zip"),encrypted=directory.resolve("encrypted.jzb"),verified=directory.resolve("verified.zip");
        try {
            // The existing writer completes checksum and semantic inspection before returning.
            new DatabaseSnapshot(db,storage).write(plain);
            byte[] salt=new byte[16],nonce=new byte[12];RANDOM.nextBytes(salt);RANDOM.nextBytes(nonce);
            byte[] header=ByteBuffer.allocate(HEADER_BYTES).put(MAGIC).putInt(1).putInt(ITERATIONS).put(salt).put(nonce).putInt(1).array();
            try(var input=Files.newInputStream(plain);var output=privateOutput(encrypted)) {
                output.write(header);crypt(true,input,output,passphrase,header);
            }
            // Authenticate the exact generated file and compare the validated inner ZIP before publication.
            decrypt(encrypted,verified,passphrase);
            if(!MessageDigest.isEqual(digest(plain),digest(verified)))throw new IOException("Encrypted snapshot verification failed");
            Files.createLink(target,encrypted);
        } finally {cleanup(directory,plain,encrypted,verified);}
    }

    public void restore(Path source,char[] passphrase,boolean dryRun)throws Exception {
        validatePassphrase(passphrase);
        Path directory=privateDirectory(Path.of(System.getProperty("java.io.tmpdir")));
        Path plaintext=directory.resolve("authenticated-snapshot.zip");
        try {
            // No snapshot database access or ZIP parsing occurs until the entire envelope authenticates.
            decrypt(source,plaintext,passphrase);
            new DatabaseSnapshot(db,storage).restore(plaintext,dryRun);
        } finally {cleanup(directory,plaintext);}
    }

    public void verify(Path source,char[] passphrase)throws Exception {
        validatePassphrase(passphrase);
        Path directory=privateDirectory(Path.of(System.getProperty("java.io.tmpdir")));
        Path plaintext=directory.resolve("authenticated-snapshot.zip");
        try {
            decrypt(source,plaintext,passphrase);
            new DatabaseSnapshot(db,storage).verify(plaintext);
        } finally {cleanup(directory,plaintext);}
    }

    private static void decrypt(Path source,Path plaintext,char[] passphrase)throws Exception {
        if(!Files.isRegularFile(source,LinkOption.NOFOLLOW_LINKS))throw new IllegalArgumentException("Encrypted restore requires a regular snapshot file");
        long length=Files.size(source);
        if(length<HEADER_BYTES+TAG_BYTES||length>MAX_BYTES+HEADER_BYTES+TAG_BYTES)throw new IOException("Invalid encrypted snapshot size; maximum is 20 GiB plus envelope overhead");
        try(var input=Files.newInputStream(source,LinkOption.NOFOLLOW_LINKS);var output=privateOutput(plaintext)) {
            byte[] header=input.readNBytes(HEADER_BYTES);validateHeader(header);
            // BC emits unauthenticated bytes while streaming. Keep them in this private file only;
            // the caller cannot consume it until crypt's doFinal validates the complete GCM tag.
            crypt(false,input,output,passphrase,header);
        }
    }

    private static void crypt(boolean encrypt,InputStream input,OutputStream output,char[] passphrase,byte[] header)throws Exception {
        validateHeader(header);
        byte[] salt=Arrays.copyOfRange(header,16,32),nonce=Arrays.copyOfRange(header,32,44);
        PBEKeySpec spec=new PBEKeySpec(passphrase,salt,ITERATIONS,256);
        byte[] key=null,in=new byte[65536],out=new byte[65568];KeyParameter parameter=null;
        try {
            key=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            parameter=new KeyParameter(key);
            GCMModeCipher cipher=GCMBlockCipher.newInstance(AESEngine.newInstance());
            cipher.init(encrypt,new AEADParameters(parameter,TAG_BYTES*8,nonce,header));
            long total=0;int read;
            while((read=input.read(in))!=-1) {
                total+=read;if(total>MAX_BYTES+(encrypt?0:TAG_BYTES))throw new IOException("Encrypted snapshot exceeds 20 GiB limit");
                int produced=cipher.processBytes(in,0,read,out,0);output.write(out,0,produced);
            }
            int produced=cipher.doFinal(out,0);output.write(out,0,produced);
        } catch(InvalidCipherTextException error) {
            throw new IOException("Encrypted snapshot authentication failed; passphrase is incorrect or file is damaged",error);
        } finally {
            spec.clearPassword();if(key!=null)Arrays.fill(key,(byte)0);if(parameter!=null)Arrays.fill(parameter.getKey(),(byte)0);
            Arrays.fill(in,(byte)0);Arrays.fill(out,(byte)0);
        }
    }

    private static void validateHeader(byte[] header)throws IOException {
        if(header.length!=HEADER_BYTES)throw new EOFException("Truncated encrypted snapshot header");
        ByteBuffer data=ByteBuffer.wrap(header);byte[] magic=new byte[MAGIC.length];data.get(magic);
        if(!Arrays.equals(magic,MAGIC)||data.getInt()!=1||data.getInt()!=ITERATIONS||data.getInt(44)!=1)
            throw new IOException("Unsupported encrypted snapshot format or encryption parameters");
    }
    private static void validatePassphrase(char[] passphrase) {
        if(passphrase==null||passphrase.length<14||passphrase.length>1024)
            throw new IllegalArgumentException("Use a passphrase between 14 and 1024 characters");
    }
    private static OutputStream privateOutput(Path file)throws IOException {
        Files.createFile(file,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        return new BufferedOutputStream(Files.newOutputStream(file));
    }
    private static Path privateDirectory(Path parent)throws IOException {
        Files.createDirectories(parent);
        if(!Files.getFileStore(parent).supportsFileAttributeView("posix"))throw new IllegalStateException("Private encrypted snapshots require a POSIX filesystem");
        return Files.createTempDirectory(parent,".jianzhang-encrypted-",PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
    }
    private static byte[] digest(Path path)throws Exception {
        MessageDigest digest=MessageDigest.getInstance("SHA-256");
        try(var input=new DigestInputStream(Files.newInputStream(path),digest)){input.transferTo(OutputStream.nullOutputStream());}
        return digest.digest();
    }
    private static void cleanup(Path directory,Path...files)throws IOException {
        IOException failure=null;
        for(Path file:files)try{Files.deleteIfExists(file);}catch(IOException e){if(failure==null)failure=e;else failure.addSuppressed(e);}
        try{Files.deleteIfExists(directory);}catch(IOException e){if(failure==null)failure=e;else failure.addSuppressed(e);}
        if(failure!=null)throw failure;
    }
}
