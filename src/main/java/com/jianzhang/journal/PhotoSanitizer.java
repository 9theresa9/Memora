package com.jianzhang.journal;

import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.exif.ExifIFD0Directory;
import java.awt.Graphics2D;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.Iterator;
import javax.imageio.*;
import javax.imageio.stream.ImageInputStream;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

@Component
public class PhotoSanitizer {
    private static final int MAX_BYTES=8*1024*1024;
    public record CleanPhoto(byte[] bytes,String contentType) {}
    // Personal-site workload: only one large pixel decode runs at a time.
    public synchronized CleanPhoto clean(MultipartFile file){
        if(file.getSize()>MAX_BYTES)throw new ArchiveProblem(400,"单张照片不能超过 8 MiB。");
        try(InputStream input=file.getInputStream()){
            byte[] source=input.readNBytes(MAX_BYTES+1);if(source.length>MAX_BYTES)throw new ArchiveProblem(400,"单张照片不能超过 8 MiB。");
            try(ImageInputStream stream=ImageIO.createImageInputStream(new ByteArrayInputStream(source))){
                if(stream==null)throw invalid();Iterator<ImageReader> readers=ImageIO.getImageReaders(stream);if(!readers.hasNext())throw invalid();ImageReader reader=readers.next();
                try{
                    String format=reader.getFormatName().toLowerCase(java.util.Locale.ROOT);if(!format.equals("png")&&!format.equals("jpeg")&&!format.equals("jpg"))throw invalid();reader.setInput(stream,true,true);
                    int width=reader.getWidth(0),height=reader.getHeight(0);if(width<1||height<1||width>10000||height>10000||(long)width*height>20_000_000)throw new ArchiveProblem(400,"照片尺寸太大，请先缩小至 2000 万像素以内。");
                    BufferedImage decoded=reader.read(0);if(decoded==null)throw invalid();int orientation=orientation(source);boolean alpha=decoded.getColorModel().hasAlpha();
                    BufferedImage output=new BufferedImage(orientation>=5?height:width,orientation>=5?width:height,alpha?BufferedImage.TYPE_INT_ARGB:BufferedImage.TYPE_INT_RGB);
                    AffineTransform transform=switch(orientation){
                        case 2->new AffineTransform(-1,0,0,1,width,0);
                        case 3->new AffineTransform(-1,0,0,-1,width,height);
                        case 4->new AffineTransform(1,0,0,-1,0,height);
                        case 5->new AffineTransform(0,1,1,0,0,0);
                        case 6->new AffineTransform(0,1,-1,0,height,0);
                        case 7->new AffineTransform(0,-1,-1,0,height,width);
                        case 8->new AffineTransform(0,-1,1,0,0,width);
                        default->new AffineTransform();
                    };
                    Graphics2D graphics=output.createGraphics();graphics.drawImage(decoded,transform,null);graphics.dispose();decoded.flush();
                    ByteArrayOutputStream bytes=new ByteArrayOutputStream();String outFormat=alpha?"png":"jpg";if(!ImageIO.write(output,outFormat,bytes))throw invalid();output.flush();if(bytes.size()>MAX_BYTES)throw new ArchiveProblem(400,"处理后的照片超过 8 MiB，请缩小后重试。");return new CleanPhoto(bytes.toByteArray(),alpha?"image/png":"image/jpeg");
                }finally{reader.dispose();}
            }
        }catch(ArchiveProblem e){throw e;}catch(IOException|RuntimeException e){throw invalid();}
    }
    private int orientation(byte[] source){
        try{var metadata=ImageMetadataReader.readMetadata(new ByteArrayInputStream(source));var directory=metadata.getFirstDirectoryOfType(ExifIFD0Directory.class);Integer value=directory==null?null:directory.getInteger(ExifIFD0Directory.TAG_ORIENTATION);return value!=null&&value>=1&&value<=8?value:1;}catch(Exception ignored){return 1;}
    }
    private ArchiveProblem invalid(){return new ArchiveProblem(400,"照片无法读取。目前支持 JPEG 和 PNG，请换一张后重试。");}
}
