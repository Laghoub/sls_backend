-- Technical profile only: no registration, administrative enrolment, guardian, account or charge.
CREATE TABLE digitization_auto_profile (
 student_id BIGINT PRIMARY KEY REFERENCES student(id) ON DELETE RESTRICT,
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 merged_into BIGINT REFERENCES student(id) ON DELETE RESTRICT,
 merged_at TIMESTAMPTZ,
 merged_by VARCHAR(150),
 CHECK (merged_into IS NULL OR merged_into<>student_id)
);

-- Allow a stable identifier-less imported roster to be taught; no official grade
-- revision can be imported without a genuine official number (V54 rules).
CREATE OR REPLACE VIEW pedagogical_class_roster AS
SELECT se.id,se.student_id,se.school_year_id,se.current_class_group_id,se.status,FALSE AS provisional
FROM student_enrollment se
UNION ALL
SELECT CAST(NULL AS BIGINT),pe.student_id,pe.school_year_id,pe.class_group_id,'ACTIVE',TRUE
FROM provisional_pedagogical_enrollment pe
JOIN digitization_roster r ON r.id=pe.roster_id AND r.school_year_id=pe.school_year_id
JOIN digitization_identity i ON i.id=r.identity_id AND i.student_id=pe.student_id
JOIN digitization_class d ON d.id=r.external_class_id AND d.school_year_id=pe.school_year_id AND d.class_group_id=pe.class_group_id
JOIN class_group cg ON cg.id=pe.class_group_id AND cg.school_year_id=pe.school_year_id AND cg.status='ACTIVE'
JOIN student s ON s.id=pe.student_id JOIN person p ON p.id=s.person_id
WHERE pe.active AND s.status='ACTIVE'
 AND (p.birth_date IS NULL OR r.birth_date IS NULL OR p.birth_date=r.birth_date)
 AND NOT EXISTS(SELECT 1 FROM student_enrollment se WHERE se.student_id=pe.student_id AND se.school_year_id=pe.school_year_id)
 AND NOT EXISTS(SELECT 1 FROM registration_case rc WHERE rc.student_id=pe.student_id AND rc.school_year_id=pe.school_year_id
       AND (rc.status IN ('ANNULE','FINALISE') OR rc.requested_level_id<>cg.level_id
         OR (rc.requested_class_group_id IS NOT NULL AND rc.requested_class_group_id<>cg.id)));

-- Serialize with all import/association mutations. Idempotent, including on upgrade.
-- Identity is keyed by the official roster, never by an automatic French/Arabic name match.
CREATE FUNCTION digitization_prepare_pedagogy(p_year BIGINT,p_actor VARCHAR) RETURNS INTEGER
LANGUAGE plpgsql AS $$
DECLARE r RECORD; pupil BIGINT; person_ref BIGINT; seq BIGINT; n INTEGER:=0;
BEGIN
 LOCK TABLE digitization_identity IN SHARE ROW EXCLUSIVE MODE;
 FOR r IN
   SELECT ro.id,ro.identity_id,ro.school_year_id,ro.last_name_ar,ro.first_name_ar,ro.birth_date,d.class_group_id,cg.level_id,
          i.student_id
   FROM digitization_roster ro JOIN digitization_identity i ON i.id=ro.identity_id
   JOIN digitization_class d ON d.id=ro.external_class_id
   JOIN class_group cg ON cg.id=d.class_group_id AND cg.school_year_id=ro.school_year_id AND cg.status='ACTIVE'
   WHERE ro.school_year_id=p_year AND NOT EXISTS(SELECT 1 FROM provisional_pedagogical_enrollment pe WHERE pe.roster_id=ro.id)
   ORDER BY ro.id
 LOOP
   pupil:=r.student_id;
   IF pupil IS NULL THEN
     INSERT INTO person(last_name,first_name,birth_date,created_at,updated_at)
       VALUES(r.last_name_ar,r.first_name_ar,r.birth_date,now(),now()) RETURNING id INTO person_ref;
     seq:=nextval('student_number_seq');
     INSERT INTO student(person_id,student_number,status,created_at,updated_at)
       VALUES(person_ref,'ELV-'||extract(year FROM CURRENT_DATE)::integer||'-'||lpad(seq::text,greatest(6,length(seq::text)),'0'),'ACTIVE',now(),now()) RETURNING id INTO pupil;
     INSERT INTO digitization_auto_profile(student_id) VALUES(pupil);
     UPDATE digitization_identity SET student_id=pupil,linked_at=now(),linked_by=p_actor WHERE id=r.identity_id;
     INSERT INTO digitization_event(event_type,entity_id,new_ref,actor) VALUES('PEDAGOGICAL_STUDENT_CREATED',r.id,pupil,p_actor);
   END IF;
   PERFORM id FROM student WHERE id=pupil FOR UPDATE;
   IF EXISTS(SELECT 1 FROM student s JOIN person p ON p.id=s.person_id WHERE s.id=pupil AND s.status='ACTIVE'
               AND (p.birth_date IS NULL OR r.birth_date IS NULL OR p.birth_date=r.birth_date))
     AND NOT EXISTS(SELECT 1 FROM student_enrollment en WHERE en.student_id=pupil AND en.school_year_id=p_year)
     AND NOT EXISTS(SELECT 1 FROM provisional_pedagogical_enrollment pe WHERE pe.student_id=pupil AND pe.school_year_id=p_year)
     AND NOT EXISTS(SELECT 1 FROM registration_case rc WHERE rc.student_id=pupil AND rc.school_year_id=p_year
           AND (rc.status IN ('ANNULE','FINALISE') OR rc.requested_level_id<>r.level_id
             OR (rc.requested_class_group_id IS NOT NULL AND rc.requested_class_group_id<>r.class_group_id)))
   THEN
     INSERT INTO provisional_pedagogical_enrollment(roster_id,student_id,school_year_id,class_group_id,created_student,created_by,updated_by)
       VALUES(r.id,pupil,p_year,r.class_group_id,EXISTS(SELECT 1 FROM digitization_auto_profile ap WHERE ap.student_id=pupil),p_actor,p_actor);
     INSERT INTO digitization_event(event_type,entity_id,new_ref,actor) VALUES('PEDAGOGICAL_ACTIVATED',r.id,pupil,p_actor);
     n:=n+1;
   END IF;
 END LOOP;
 RETURN n;
END $$;

-- Existing mapped imports become available on upgrade. Withdrawn or conflicting
-- dossiers are deliberately not revived.
DO $$ DECLARE y RECORD; BEGIN
 FOR y IN SELECT DISTINCT school_year_id FROM digitization_class WHERE class_group_id IS NOT NULL LOOP
   PERFORM digitization_prepare_pedagogy(y.school_year_id,'MIGRATION_V57');
 END LOOP;
END $$;

-- Configurations are explicit, per class/term, separate from teachers' notes.
CREATE TABLE digitization_bulletin_config (
 external_class_id BIGINT NOT NULL REFERENCES digitization_class(id) ON DELETE RESTRICT,
 term SMALLINT NOT NULL CHECK(term BETWEEN 1 AND 3),
 profile VARCHAR(30) NOT NULL,
 round_subject BOOLEAN NOT NULL DEFAULT FALSE,
 include_bonus BOOLEAN NOT NULL DEFAULT TRUE,
 bonus_blank_zero BOOLEAN NOT NULL DEFAULT FALSE,
 confirmed_by VARCHAR(150) NOT NULL,
 confirmed_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 PRIMARY KEY(external_class_id,term)
);
CREATE TABLE digitization_bulletin_subject (
 external_class_id BIGINT NOT NULL,
 term SMALLINT NOT NULL,
 subject_key VARCHAR(220) NOT NULL,
 label VARCHAR(200) NOT NULL,
 coefficient NUMERIC(8,3),
 included BOOLEAN NOT NULL,
 blank_exempt BOOLEAN NOT NULL DEFAULT FALSE,
 PRIMARY KEY(external_class_id,term,subject_key),
 FOREIGN KEY(external_class_id,term) REFERENCES digitization_bulletin_config(external_class_id,term) ON DELETE CASCADE,
 CHECK(coefficient IS NULL OR coefficient>0)
);
CREATE TABLE digitization_bulletin_dispense (
 external_class_id BIGINT NOT NULL,
 term SMALLINT NOT NULL,
 identity_id BIGINT NOT NULL REFERENCES digitization_identity(id) ON DELETE RESTRICT,
 subject_key VARCHAR(220) NOT NULL,
 choice VARCHAR(10) NOT NULL CHECK(choice IN ('EXEMPT','REQUIRED')),
 PRIMARY KEY(external_class_id,term,identity_id,subject_key),
 FOREIGN KEY(external_class_id,term,subject_key) REFERENCES digitization_bulletin_subject(external_class_id,term,subject_key) ON DELETE CASCADE
);

-- Do not allow a stale screen to recreate a mark or a registration on a
-- technical profile that has already been reconciled.
CREATE FUNCTION digitization_reject_merged_student() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF EXISTS(SELECT 1 FROM digitization_auto_profile WHERE student_id=NEW.student_id AND merged_into IS NOT NULL) THEN
   RAISE EXCEPTION 'Profil pédagogique déjà rapproché. Actualisez la liste.';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER dig_no_merged_teacher_grade BEFORE INSERT OR UPDATE OF student_id ON teacher_evaluation_grade FOR EACH ROW EXECUTE FUNCTION digitization_reject_merged_student();
CREATE TRIGGER dig_no_merged_term_eval BEFORE INSERT OR UPDATE OF student_id ON term_student_evaluation FOR EACH ROW EXECUTE FUNCTION digitization_reject_merged_student();
CREATE TRIGGER dig_no_merged_attendance BEFORE INSERT OR UPDATE OF student_id ON student_attendance FOR EACH ROW EXECUTE FUNCTION digitization_reject_merged_student();
CREATE TRIGGER dig_no_merged_grade BEFORE INSERT OR UPDATE OF student_id ON grade FOR EACH ROW EXECUTE FUNCTION digitization_reject_merged_student();
CREATE TRIGGER dig_no_merged_publication BEFORE INSERT OR UPDATE OF student_id ON term_evaluation_publication FOR EACH ROW EXECUTE FUNCTION digitization_reject_merged_student();
CREATE TRIGGER dig_no_merged_registration BEFORE INSERT OR UPDATE OF student_id ON registration_case FOR EACH ROW EXECUTE FUNCTION digitization_reject_merged_student();
CREATE TRIGGER dig_no_merged_enrollment BEFORE INSERT OR UPDATE OF student_id ON student_enrollment FOR EACH ROW EXECUTE FUNCTION digitization_reject_merged_student();
CREATE TRIGGER dig_no_merged_guardian BEFORE INSERT OR UPDATE OF student_id ON student_guardian FOR EACH ROW EXECUTE FUNCTION digitization_reject_merged_student();

-- Move only the known pedagogical data from an automatically-created profile.
-- Reject administrative references and collisions rather than overwriting notes.
CREATE FUNCTION digitization_merge_auto_profile(p_identity BIGINT,p_target BIGINT,p_actor VARCHAR) RETURNS BIGINT
LANGUAGE plpgsql AS $$
DECLARE src BIGINT; src_person BIGINT; rec RECORD; hit BOOLEAN; r RECORD;
BEGIN
 LOCK TABLE digitization_identity IN SHARE ROW EXCLUSIVE MODE;
 SELECT student_id INTO src FROM digitization_identity WHERE id=p_identity;
 IF src IS NULL OR src=p_target OR NOT EXISTS(SELECT 1 FROM digitization_auto_profile WHERE student_id=src AND merged_into IS NULL) THEN
   RAISE EXCEPTION 'Seul un profil technique non régularisé peut être rapproché.';
 END IF;
 PERFORM id FROM student WHERE id IN (src,p_target) ORDER BY id FOR UPDATE;
 LOCK TABLE teacher_evaluation_grade,term_student_evaluation,term_evaluation_publication,student_attendance,grade,digitization_official_grade IN SHARE ROW EXCLUSIVE MODE;
 SELECT person_id INTO src_person FROM student WHERE id=src;
 IF EXISTS(SELECT 1 FROM digitization_identity WHERE student_id=p_target AND id<>p_identity)
    OR NOT EXISTS(SELECT 1 FROM student WHERE id=p_target AND status='ACTIVE')
    OR EXISTS(SELECT 1 FROM digitization_auto_profile WHERE student_id=p_target AND merged_into IS NOT NULL) THEN
   RAISE EXCEPTION 'Le dossier cible est inactif ou possède déjà une autre identité.';
 END IF;
 -- Every actual FK to student, except the explicitly transferred pedagogical tables, must be empty.
 FOR rec IN SELECT c.conrelid::regclass AS tbl,a.attname AS col
     FROM pg_constraint c JOIN pg_attribute a ON a.attrelid=c.conrelid AND a.attnum=c.conkey[1]
     WHERE c.contype='f' AND c.confrelid='student'::regclass AND array_length(c.conkey,1)=1
       AND c.conrelid NOT IN ('digitization_identity'::regclass,'provisional_pedagogical_enrollment'::regclass,
          'digitization_auto_profile'::regclass,'teacher_evaluation_grade'::regclass,'term_evaluation_publication'::regclass,
          'student_attendance'::regclass,'grade'::regclass,'digitization_official_grade'::regclass)
 LOOP
   EXECUTE format('SELECT EXISTS(SELECT 1 FROM %s WHERE %I=$1)',rec.tbl,rec.col) INTO hit USING src;
   IF hit THEN RAISE EXCEPTION 'Le profil source possède des données administratives (%). Rapprochement automatique refusé.',rec.tbl; END IF;
 END LOOP;
 IF EXISTS(SELECT 1 FROM user_account WHERE person_id=src_person) OR EXISTS(SELECT 1 FROM guardian WHERE person_id=src_person)
    OR EXISTS(SELECT 1 FROM employee WHERE person_id=src_person) THEN
   RAISE EXCEPTION 'Le profil source possède déjà un compte ou une autre identité administrative.';
 END IF;
 FOR r IN SELECT ro.*,d.class_group_id,cg.level_id,cg.status AS class_status,p.birth_date AS target_birth
   FROM digitization_roster ro JOIN digitization_class d ON d.id=ro.external_class_id
   LEFT JOIN class_group cg ON cg.id=d.class_group_id
   JOIN student s ON s.id=p_target JOIN person p ON p.id=s.person_id WHERE ro.identity_id=p_identity
 LOOP
   IF (r.birth_date IS NOT NULL AND r.target_birth IS NOT NULL AND r.birth_date<>r.target_birth)
      OR EXISTS(SELECT 1 FROM student_enrollment en WHERE en.student_id=p_target AND en.school_year_id=r.school_year_id
        AND (r.class_group_id IS NULL OR en.current_class_group_id<>r.class_group_id OR en.status<>'ACTIVE'))
      OR EXISTS(SELECT 1 FROM provisional_pedagogical_enrollment pe WHERE pe.student_id=p_target AND pe.school_year_id=r.school_year_id)
      OR EXISTS(SELECT 1 FROM registration_case rc WHERE rc.student_id=p_target AND rc.school_year_id=r.school_year_id
         AND (rc.status='ANNULE' OR r.level_id IS NULL OR rc.requested_level_id<>r.level_id
           OR (rc.requested_class_group_id IS NOT NULL AND rc.requested_class_group_id<>r.class_group_id))) THEN
     RAISE EXCEPTION 'Les dossiers ne sont pas compatibles (classe, scolarisation ou naissance).';
   END IF;
 END LOOP;
 IF EXISTS(SELECT 1 FROM teacher_evaluation_grade a JOIN teacher_evaluation_grade b USING(evaluation_id) WHERE a.student_id=src AND b.student_id=p_target)
 OR EXISTS(SELECT 1 FROM term_student_evaluation a JOIN term_student_evaluation b USING(campaign_id,teacher_id,class_group_id,subject_id) WHERE a.student_id=src AND b.student_id=p_target)
 OR EXISTS(SELECT 1 FROM term_evaluation_publication a JOIN term_evaluation_publication b USING(campaign_id) WHERE a.student_id=src AND b.student_id=p_target)
 OR EXISTS(SELECT 1 FROM student_attendance a JOIN student_attendance b USING(class_session_id) WHERE a.student_id=src AND b.student_id=p_target)
 OR EXISTS(SELECT 1 FROM grade a JOIN grade b USING(assessment_id) WHERE a.student_id=src AND b.student_id=p_target)
 OR EXISTS(SELECT 1 FROM digitization_official_grade a JOIN digitization_official_grade b USING(school_year_id,subject_id,term) WHERE a.student_id=src AND b.student_id=p_target) THEN
   RAISE EXCEPTION 'Des notes, évaluations ou présences existent sur les deux profils. Aucune donnée déplacée : arbitrage administratif requis.';
 END IF;
 UPDATE teacher_evaluation_grade SET student_id=p_target WHERE student_id=src;
 UPDATE term_student_evaluation SET student_id=p_target WHERE student_id=src;
 UPDATE student_attendance SET student_id=p_target WHERE student_id=src;
 UPDATE grade SET student_id=p_target WHERE student_id=src;
 UPDATE digitization_official_grade SET student_id=p_target WHERE student_id=src;
 UPDATE term_evaluation_publication SET student_id=p_target,
   snapshot=jsonb_set(jsonb_set(snapshot,'{studentId}',to_jsonb(p_target)), '{studentName}',
    to_jsonb((SELECT concat(p.first_name,' ',p.last_name) FROM student s JOIN person p ON p.id=s.person_id WHERE s.id=p_target)))
   WHERE student_id=src;
 UPDATE provisional_pedagogical_enrollment SET student_id=p_target,updated_at=now(),updated_by=p_actor WHERE student_id=src;
 UPDATE digitization_identity SET student_id=p_target,linked_by=p_actor,linked_at=now() WHERE id=p_identity;
 UPDATE digitization_auto_profile SET merged_into=p_target,merged_by=p_actor,merged_at=now() WHERE student_id=src;
 UPDATE student SET status='MERGED_PEDAGOGICAL',updated_at=now() WHERE id=src;
 INSERT INTO digitization_event(event_type,entity_id,previous_ref,new_ref,actor)
   SELECT 'PEDAGOGICAL_RECONCILED',id,src,p_target,p_actor FROM digitization_roster WHERE identity_id=p_identity;
 RETURN p_target;
END $$;
