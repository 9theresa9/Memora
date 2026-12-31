package com.jianzhang.journal.media.application;

public final class PhotoTypes {
    private PhotoTypes() {}
    public static boolean heif(String type){return "image/heic".equals(type)||"image/heif".equals(type);}
    static boolean legacy(String type){return "image/jpeg".equals(type)||"image/png".equals(type);}
    public static boolean supported(String type){return legacy(type)||heif(type);}
    public static String thumbnail(String type){return heif(type)?"image/jpeg":type;}
    public static String extension(String type){return switch(type){case "image/png"->".png";case "image/heic"->".heic";case "image/heif"->".heif";default->".jpg";};}
}
