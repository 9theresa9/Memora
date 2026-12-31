ALTER TABLE server_drafts DROP CHECK ck_draft_kind,
 ADD CONSTRAINT ck_draft_kind_v10 CHECK (kind IN ('entry','fragment','topic','recall'));
