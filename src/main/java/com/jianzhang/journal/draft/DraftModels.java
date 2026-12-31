package com.jianzhang.journal.draft;

import tools.jackson.databind.JsonNode;

/** Owner-free outward models. Target state is advisory; final-record APIs still enforce their own versions. */
public final class DraftModels {
    private DraftModels() {}
    public record Target(String status,Long currentVersion,String currentId) {}
    public record Summary(String id,String kind,long revision,String targetId,Long targetVersion,String submissionKey,
                          String createdAt,String updatedAt,String expiresAt,Target target) {}
    public record Detail(String id,String kind,long revision,String targetId,Long targetVersion,String submissionKey,
                         JsonNode form,JsonNode attempt,String createdAt,String updatedAt,String expiresAt,Target target) {}
}
