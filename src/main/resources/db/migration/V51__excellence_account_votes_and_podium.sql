-- Keep existing codes, anonymous ballots and winners. Account voters need no code.
ALTER TABLE excellence_voter ALTER COLUMN code_hash DROP NOT NULL;
ALTER TABLE excellence_voter ADD COLUMN vote_source VARCHAR(12);
UPDATE excellence_voter SET vote_source='PUBLIC_CODE' WHERE used;
ALTER TABLE excellence_voter ADD CONSTRAINT excellence_voter_source_check
    CHECK ((used AND vote_source IS NOT NULL AND vote_source IN ('PUBLIC_CODE','ACCOUNT'))
           OR (NOT used AND vote_source IS NULL));

-- Existing winners remain first-place winners; previous publication stays immutable.
ALTER TABLE excellence_winner ADD COLUMN podium_position SMALLINT NOT NULL DEFAULT 1
    CHECK (podium_position BETWEEN 1 AND 3);
ALTER TABLE excellence_winner DROP CONSTRAINT excellence_winner_pkey;
ALTER TABLE excellence_winner ADD PRIMARY KEY (campaign_id,kind,cycle_code,podium_position);

CREATE INDEX excellence_question_teacher_idx ON excellence_question(campaign_id,teacher_id);
