CREATE TABLE temporary_quiz_attempts (
 id uuid PRIMARY KEY, identity_key varchar(250) NOT NULL UNIQUE,
 last_name varchar(100) NOT NULL, first_name varchar(100) NOT NULL,
 level varchar(3) NOT NULL CHECK (level IN ('1AS','2AS')),
 language varchar(2) NOT NULL CHECK (language IN ('ar','fr','en')),
 started_at timestamptz NOT NULL, finished_at timestamptz,
 question_order text NOT NULL, option_order text NOT NULL,
 answers text NOT NULL, position integer NOT NULL DEFAULT 0,
 deadline timestamptz NOT NULL, score integer NOT NULL DEFAULT 0,
 tab_changes integer NOT NULL DEFAULT 0
);
