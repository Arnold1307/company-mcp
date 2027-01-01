-- New skills for shared scopes reach the catalog through a submission. The origin keeps a link to it.
ALTER TABLE personal_skill ADD COLUMN submission_id UUID REFERENCES submission(id) ON DELETE SET NULL;
ALTER TABLE rule_proposal ADD COLUMN accepted_submission_id UUID REFERENCES submission(id) ON DELETE SET NULL;

-- Who wrote the current files. That person cannot approve them, even if somebody else created the submission.
-- NULL (existing rows) means: the author.
ALTER TABLE submission ADD COLUMN content_by UUID REFERENCES app_user(id) ON DELETE SET NULL;
