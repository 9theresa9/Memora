package com.jianzhang.journal.archive.application;

import jakarta.validation.constraints.*;

public final class Forms {
 private Forms() {}
 public static class StageForm {
  @NotBlank @Size(max=80) private String title = "";
  @Size(max=10000) private String summary = "";
  @Min(1) @Max(9999) private Integer startYear = null;
  @Min(1) @Max(9999) private Integer endYear = null;
   private boolean ongoing = false;
  @Min(0) private long version = 0;
  @Size(max=36) private String submissionKey = java.util.UUID.randomUUID().toString();
  public String getTitle() { return title; }
  public void setTitle(String value) { title=value; }
  public String getSummary() { return summary; }
  public void setSummary(String value) { summary=value; }
  public Integer getStartYear() { return startYear; }
  public void setStartYear(Integer value) { startYear=value; }
  public Integer getEndYear() { return endYear; }
  public void setEndYear(Integer value) { endYear=value; }
  public boolean getOngoing() { return ongoing; }
  public void setOngoing(boolean value) { ongoing=value; }
  public long getVersion() { return version; }
  public void setVersion(long value) { version=value; }
  public String getSubmissionKey() { return submissionKey; }
  public void setSubmissionKey(String value) { submissionKey=value; }
 }
 public static class EntryForm {
  @Size(max=36) private String stageId = "";
  @Size(max=120) private String title = "";
  @NotBlank @Size(max=100000) private String body = "";
  @Size(max=30000) private String feelings = "";
  @org.springframework.format.annotation.DateTimeFormat(iso=org.springframework.format.annotation.DateTimeFormat.ISO.DATE) private java.time.LocalDate occurredOn = null;
  @NotBlank @Size(max=10) private String precision = "DAY";
  @NotBlank @Size(max=20) private String category = "DAILY";
  @Size(max=60) private String mood = "";
  @Size(max=160) private String place = "";
  @Size(max=300) private String tags = "";
   private boolean highlight = false;
  @Min(0) private long version = 0;
  @Size(max=36) private String submissionKey = java.util.UUID.randomUUID().toString();
  public String getStageId() { return stageId; }
  public void setStageId(String value) { stageId=value; }
  public String getTitle() { return title; }
  public void setTitle(String value) { title=value; }
  public String getBody() { return body; }
  public void setBody(String value) { body=value; }
  public String getFeelings() { return feelings; }
  public void setFeelings(String value) { feelings=value; }
  public java.time.LocalDate getOccurredOn() { return occurredOn; }
  public void setOccurredOn(java.time.LocalDate value) { occurredOn=value; }
  public String getPrecision() { return precision; }
  public void setPrecision(String value) { precision=value; }
  public String getCategory() { return category; }
  public void setCategory(String value) { category=value; }
  public String getMood() { return mood; }
  public void setMood(String value) { mood=value; }
  public String getPlace() { return place; }
  public void setPlace(String value) { place=value; }
  public String getTags() { return tags; }
  public void setTags(String value) { tags=value; }
  public boolean getHighlight() { return highlight; }
  public void setHighlight(boolean value) { highlight=value; }
  public long getVersion() { return version; }
  public void setVersion(long value) { version=value; }
  public String getSubmissionKey() { return submissionKey; }
  public void setSubmissionKey(String value) { submissionKey=value; }
 }
}
