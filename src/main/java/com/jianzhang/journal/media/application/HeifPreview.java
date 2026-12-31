package com.jianzhang.journal.media.application;

import com.jianzhang.journal.shared.ArchiveProblem;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.concurrent.TimeUnit;
import javax.imageio.*;
import javax.imageio.stream.ImageOutputStream;

/** Native decoding is isolated in a bounded helper; JPEG/PNG never need that dependency. */
final class HeifPreview {
    private static final int MAX_EDGE=1600, MAX_BYTES=8*1024*1024;
    private static final String DEFAULT_DECODER="/usr/local/bin/jianzhang-heif-decode";
    private HeifPreview() {}

    static boolean candidate(byte[] bytes){
        if(bytes.length<16||bytes[4]!='f'||bytes[5]!='t'||bytes[6]!='y'||bytes[7]!='p')return false;
        long box=Integer.toUnsignedLong(java.nio.ByteBuffer.wrap(bytes,0,4).getInt());
        if(box<16||box>bytes.length||box>4096||box%4!=0)return false;
        boolean known=false;
        for(int offset=8;offset<box;offset+=4){
            if(offset==12)continue; // minor version is not a brand
            String brand=new String(bytes,offset,4,java.nio.charset.StandardCharsets.US_ASCII);
            if(java.util.Set.of("avif","avis","hevc","hevx","hevm","hevs","msf1").contains(brand))return false;
            if(java.util.Set.of("mif1","heic","heix","heim","heis").contains(brand))known=true;
        }
        return known;
    }

    static PhotoSanitizer.PreparedPhoto decode(byte[] source){
        if(source.length<16||source.length>MAX_BYTES||!candidate(source))throw invalid();
        Path directory=null;Process process=null;
        try{
            Path decoder=Path.of(System.getProperty("journal.heif.decoder",System.getenv().getOrDefault("JOURNAL_HEIF_DECODER",DEFAULT_DECODER)));
            if(!decoder.isAbsolute()||!Files.isRegularFile(decoder)||!Files.isExecutable(decoder))throw unavailable();
            directory=Files.createTempDirectory("journal-heif-",PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
            Path input=directory.resolve("source.heif"),output=directory.resolve("preview.rgb");
            Files.createFile(input,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
            Files.createFile(output,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
            Files.write(input,source,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS);
            ProcessBuilder builder=new ProcessBuilder(decoder.toString());
            builder.directory(directory.toFile()).redirectInput(input.toFile()).redirectOutput(output.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD);
            builder.environment().clear();
            builder.environment().put("LC_ALL","C");
            process=builder.start();
            if(!process.waitFor(30,TimeUnit.SECONDS)){process.destroyForcibly();throw invalid();}
            if(process.exitValue()==2)throw new ArchiveProblem(400,"照片尺寸太大，请先缩小至 2000 万像素以内。");
            if(process.exitValue()==4)throw unavailable();
            if(process.exitValue()!=0)throw invalid();
            if(Files.size(output)>16L+3L*MAX_EDGE*MAX_EDGE)throw invalid();
            try(DataInputStream decoded=new DataInputStream(Files.newInputStream(output,LinkOption.NOFOLLOW_LINKS))){
                if(decoded.readInt()!=0x4a5a4846)throw invalid();
                String mime=switch(decoded.readInt()){case 1->"image/heic";case 2->"image/heif";default->throw invalid();};
                int width=decoded.readInt(),height=decoded.readInt();
                if(width<1||height<1||width>MAX_EDGE||height>MAX_EDGE||Files.size(output)!=16L+3L*width*height)throw invalid();
                BufferedImage image=new BufferedImage(width,height,BufferedImage.TYPE_3BYTE_BGR);
                try{
                    byte[] pixels=((DataBufferByte)image.getRaster().getDataBuffer()).getData();
                    decoded.readFully(pixels);if(decoded.read()!=-1)throw invalid();
                    for(int i=0;i<pixels.length;i+=3){byte red=pixels[i];pixels[i]=pixels[i+2];pixels[i+2]=red;}
                    ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                    ImageWriter writer=ImageIO.getImageWritersByFormatName("jpeg").next();
                    try(ImageOutputStream jpeg=ImageIO.createImageOutputStream(bytes)){
                        ImageWriteParam params=writer.getDefaultWriteParam();
                        params.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);params.setCompressionQuality(.90f);
                        writer.setOutput(jpeg);writer.write(null,new IIOImage(image,null,null),params);jpeg.flush();
                    }finally{writer.dispose();}
                    if(bytes.size()<1||bytes.size()>MAX_BYTES)throw invalid();
                    return new PhotoSanitizer.PreparedPhoto(new PhotoSanitizer.CleanPhoto(bytes.toByteArray(),"image/jpeg"),mime);
                }finally{image.flush();}
            }
        }catch(ArchiveProblem error){throw error;}
        catch(InterruptedException error){Thread.currentThread().interrupt();throw unavailable();}
        catch(IOException|RuntimeException error){throw unavailable();}
        finally{
            if(process!=null&&process.isAlive()){
                process.destroyForcibly();
                try{process.waitFor(2,TimeUnit.SECONDS);}catch(InterruptedException error){Thread.currentThread().interrupt();}
            }
            if(directory!=null){
                for(String name:new String[]{"preview.rgb","source.heif"})try{Files.deleteIfExists(directory.resolve(name));}catch(IOException ignored){}
                try{Files.deleteIfExists(directory);}catch(IOException ignored){}
            }
        }
    }
    private static ArchiveProblem invalid(){return new ArchiveProblem(400,"HEIC/HEIF 照片无法安全解码，请换一张静态照片后重试。");}
    private static ArchiveProblem unavailable(){return new ArchiveProblem(503,"服务器暂时无法处理 HEIC/HEIF 照片，请联系管理员或使用 JPEG/PNG。");}
}
