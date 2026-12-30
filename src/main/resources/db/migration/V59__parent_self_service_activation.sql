-- Additive: old administrative activation links remain valid (both values NULL).
-- Public requests bind the mail recipient and the verified school dossier.
ALTER TABLE account_activation_token ADD COLUMN public_email_hash VARCHAR(64);
ALTER TABLE account_activation_token ADD COLUMN public_student_id BIGINT REFERENCES student(id) ON DELETE CASCADE;
ALTER TABLE account_activation_token ADD CONSTRAINT chk_public_activation_binding
 CHECK ((public_email_hash IS NULL AND public_student_id IS NULL) OR
        (public_email_hash IS NOT NULL AND public_student_id IS NOT NULL));
