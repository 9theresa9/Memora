-- Match the anniversary predicate and keep the date range and tie breakers
-- ordered so LIMIT can stop at the third exact match.
ALTER TABLE entries
    ADD INDEX entry_anniversary
        (owner, deleted_at, date_precision, (MONTH(occurred_on)), (DAYOFMONTH(occurred_on)),
         occurred_on DESC, created_at DESC, id),
    ADD INDEX entry_chapter_timeline
        (owner, stage_id, deleted_at, occurred_on DESC, created_at DESC, id),
    DROP INDEX entry_stage;
