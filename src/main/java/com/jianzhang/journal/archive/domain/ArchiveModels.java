package com.jianzhang.journal.archive.domain;

import java.time.LocalDate;
import java.util.List;

public final class ArchiveModels {
    private ArchiveModels() {}
    public record Option(String value, String label) {}
    public record Count(String label, long count) {}
    public record Stage(String id, String title, String summary, Integer startYear, Integer endYear,
                        boolean ongoing, long version, long experienceCount, long reflectionCount) {}
    public record Entry(String id, String stageId, String stageTitle, String title, String body, String feelings,
                        LocalDate occurredOn, String precision, String category, String mood, String place,
                        String tags, boolean highlight, long version, boolean deleted, String dateLabel,
                        String categoryLabel) {}
    public record Reflection(String id, String body, String createdAt) {}
    public record ReflectionPreview(String body, String createdAt, String targetTitle, String targetPath) {}
    public record Photo(String id,String contentType) {public Photo(String id){this(id,null);}}
    public static final List<Option> CATEGORIES = List.of(new Option("WORK","工作与事业"),new Option("GROWTH","学习与成长"),
        new Option("TRAVEL","旅行与远方"),new Option("RELATIONSHIPS","人与关系"),new Option("DAILY","日常生活"),new Option("MILESTONE","重要转折"));
    public static final List<Option> PRECISIONS = List.of(new Option("DAY","记得这一天"),new Option("MONTH","只记得月份"),new Option("YEAR","只记得年份"),new Option("UNKNOWN","时间记不清了"));
    public static String categoryLabel(String value) { return CATEGORIES.stream().filter(o->o.value().equals(value)).findFirst().map(Option::label).orElse("日常生活"); }
    public static String dateLabel(LocalDate date,String precision) {
        if(date==null) return "日期未定";
        return switch(precision) { case "YEAR" -> date.getYear()+" 年左右"; case "MONTH" -> date.getYear()+" 年 "+date.getMonthValue()+" 月"; default -> date.getYear()+" 年 "+date.getMonthValue()+" 月 "+date.getDayOfMonth()+" 日"; };
    }
}
