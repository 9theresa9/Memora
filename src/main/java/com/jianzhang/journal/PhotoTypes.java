package com.jianzhang.journal;

final class PhotoTypes {
    private PhotoTypes() {}
    static boolean heif(String type){return "image/heic".equals(type)||"image/heif".equals(type);}
    static boolean legacy(String type){return "image/jpeg".equals(type)||"image/png".equals(type);}
    static boolean supported(String type){return legacy(type)||heif(type);}
    static String thumbnail(String type){return heif(type)?"image/jpeg":type;}
    static String extension(String type){return switch(type){case "image/png"->".png";case "image/heic"->".heic";case "image/heif"->".heif";default->".jpg";};}
}
