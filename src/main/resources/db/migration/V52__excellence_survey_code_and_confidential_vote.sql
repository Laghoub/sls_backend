-- Shared, campaign-scoped survey code. Never store the six clear-text characters.
CREATE TABLE excellence_survey_access (
    campaign_id BIGINT PRIMARY KEY REFERENCES excellence_campaign(id),
    code_hash VARCHAR(255) NOT NULL,
    revision UUID NOT NULL UNIQUE,
    generated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Previous V50/V51 votes stay anonymous. The new choice is stored only after explicit disclosure.
ALTER TABLE excellence_voter ADD COLUMN selected_candidate_id UUID;
ALTER TABLE excellence_voter ADD COLUMN vote_disclosure_accepted BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE excellence_voter ADD CONSTRAINT excellence_voter_selected_candidate_fk
    FOREIGN KEY (campaign_id,selected_candidate_id) REFERENCES excellence_candidate(campaign_id,id);
ALTER TABLE excellence_voter ADD CONSTRAINT excellence_voter_choice_disclosure_check
    CHECK ((selected_candidate_id IS NULL AND NOT vote_disclosure_accepted)
        OR (selected_candidate_id IS NOT NULL AND used AND vote_disclosure_accepted));
