package com.jianzhang.journal.archive.application;

import com.jianzhang.journal.archive.domain.ArchiveModels;
import com.jianzhang.journal.shared.InvalidForm;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;

/** Owner-free API models: identity is always supplied by the authenticated principal. */
public final class MemoryModels {
    private MemoryModels() {}

    public record Fragment(String id, String body, LocalDate occurredOn, String precision, long version,
                           boolean deleted, String convertedEntryId, boolean convertedEntryUnavailable,
                           String dateLabel, String createdAt, String updatedAt) {}
    public record FragmentDetail(Fragment fragment, List<ArchiveModels.Photo> photos, List<ArchiveModels.Photo> removedPhotos) {}
    public record FragmentPage(List<FragmentDetail> items,int page,boolean hasNext) {}
    public record FragmentIndex(List<String> hashes,String next) {}
    public record BatchItem(@NotBlank @Size(max=36) String submissionKey,
                            @NotBlank @Size(max=10000) String body,
                            @NotBlank @Size(max=10) String precision, LocalDate occurredOn,
                            @Valid ConversionRequest conversion) {}
    public record FragmentBatch(@NotNull @Size(min=1,max=20) List<@NotNull @Valid BatchItem> items) {}
    public record Topic(String id, String title, String description, long version, long entryCount,
                        String createdAt, String updatedAt) {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TopicEntry(String entryId, boolean unavailable, ArchiveModels.Entry entry) {}
    public record TopicDetail(Topic topic, List<TopicEntry> entries) {}

    public static final class FragmentRequest {
        @NotBlank @Size(max=10000) private String body = "";
        @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) private LocalDate occurredOn;
        @NotBlank @Size(max=10) private String precision = "UNKNOWN";
        @Min(0) private Long version;
        @Size(max=36) private String submissionKey;
        public String getBody() { return body; }
        public void setBody(String value) { body=value; }
        public LocalDate getOccurredOn() { return occurredOn; }
        public void setOccurredOn(LocalDate value) { occurredOn=value; }
        public String getPrecision() { return precision; }
        public void setPrecision(String value) { precision=value; }
        public Long getVersion() { return version; }
        public void setVersion(Long value) { version=value; }
        public String getSubmissionKey() { return submissionKey; }
        public void setSubmissionKey(String value) { submissionKey=value; }
        public void validateIntent(String id) { intent(id,version,submissionKey); }
    }
    public record ConversionRequest(@NotNull @Min(0) Long version,
                                    @NotBlank @Size(max=36) String submissionKey,
                                    @NotBlank @Size(max=36) String stageId,
                                    @Size(max=120) String title, @Size(max=30000) String feelings) {}
    public record TopicRequest(@NotBlank @Size(max=120) String title,
                               @Size(max=10000) String description,
                               @NotNull @Size(max=200) List<@NotBlank @Size(max=36) String> entryIds,
                               @Min(0) Long version, @Size(max=36) String submissionKey) {
        public void validateIntent(String id) { intent(id,version,submissionKey); }
    }
    static void intent(String id,Long version,String key) {
        if(id==null) InvalidForm.require(key!=null&&!key.isBlank(),"submissionKey","请提供本次提交的唯一标识。");
        else InvalidForm.require(version!=null&&version>=0,"version","请提供当前记录的版本。");
    }
}
