ALTER TABLE server_drafts DROP CONSTRAINT ck_draft_kind;
ALTER TABLE server_drafts ADD CONSTRAINT ck_draft_kind_v8
 CHECK (CASE kind WHEN 'entry' THEN 1 WHEN 'fragment' THEN 1 WHEN 'topic' THEN 1 WHEN 'recall' THEN 1 ELSE 0 END = 1);
