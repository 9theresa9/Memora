package com.jianzhang.journal;

import com.jianzhang.journal.media.adapter.web.MultipartPhotoUpload;
import com.jianzhang.journal.media.application.PhotoSanitizer;
import com.jianzhang.journal.media.port.PhotoUpload;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockMultipartFile;
import static org.assertj.core.api.Assertions.*;

class PhotoOrientationTest {
    private static PhotoUpload upload(String name,String filename,String contentType,byte[] bytes){return new MultipartPhotoUpload(new MockMultipartFile(name,filename,contentType,bytes));}

    static final Color[] COLORS={Color.RED,Color.GREEN,Color.BLUE,Color.YELLOW};
    byte[] fixture(int orientation)throws Exception{
        BufferedImage image=new BufferedImage(60,40,BufferedImage.TYPE_INT_RGB);Graphics2D g=image.createGraphics();for(int i=0;i<4;i++){g.setColor(COLORS[i]);g.fillRect((i%2)*30,(i/2)*20,30,20);}g.dispose();ByteArrayOutputStream jpg=new ByteArrayOutputStream();ImageIO.write(image,"jpg",jpg);
        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] bytes=jpg.toByteArray();out.write(bytes,0,2);DataOutputStream d=new DataOutputStream(out);d.writeShort(0xffe1);d.writeShort(34);d.write(new byte[]{'E','x','i','f',0,0,'M','M',0,42,0,0,0,8,0,1,1,18,0,3,0,0,0,1});d.writeShort(orientation);d.writeShort(0);d.writeInt(0);out.write(bytes,2,bytes.length-2);return out.toByteArray();
    }
    @ParameterizedTest @ValueSource(ints={1,2,3,4,5,6,7,8})
    void exifOrientationIsAppliedBeforeMetadataIsRemoved(int orientation)throws Exception{
        var clean=new PhotoSanitizer().clean(upload("files","phone.jpg","image/jpeg",fixture(orientation)));BufferedImage result=ImageIO.read(new ByteArrayInputStream(clean.bytes()));
        assertThat(result.getWidth()).isEqualTo(orientation>=5?40:60);assertThat(result.getHeight()).isEqualTo(orientation>=5?60:40);
        int[][] expected={{0,1,2,3},{1,0,3,2},{3,2,1,0},{2,3,0,1},{0,2,1,3},{2,0,3,1},{3,1,2,0},{1,3,0,2}};
        for(int i=0;i<4;i++){int x=(i%2==0?1:3)*result.getWidth()/4,y=(i/2==0?1:3)*result.getHeight()/4;Color actual=new Color(result.getRGB(x,y)),want=COLORS[expected[orientation-1][i]];assertThat(actual.getRed()).isCloseTo(want.getRed(),within(30));assertThat(actual.getGreen()).isCloseTo(want.getGreen(),within(30));assertThat(actual.getBlue()).isCloseTo(want.getBlue(),within(30));}
        assertThat(new String(clean.bytes(),java.nio.charset.StandardCharsets.ISO_8859_1)).doesNotContain("Exif");
    }
}
