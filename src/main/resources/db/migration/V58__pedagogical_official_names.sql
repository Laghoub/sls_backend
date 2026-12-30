-- Read-only projection, restricted to the student's officially associated identity.
-- Never overwrite the civil/administrative name or change pedagogical membership.
CREATE VIEW pedagogical_official_name AS
SELECT DISTINCT ON (i.student_id, r.school_year_id)
       i.student_id, r.school_year_id, r.first_name_ar, r.last_name_ar
FROM digitization_identity i
JOIN digitization_roster r ON r.identity_id=i.id
JOIN digitization_class d ON d.id=r.external_class_id AND d.school_year_id=r.school_year_id
WHERE i.student_id IS NOT NULL
ORDER BY i.student_id, r.school_year_id,
    (EXISTS (SELECT 1 FROM pedagogical_class_roster p
       WHERE p.student_id=i.student_id AND p.school_year_id=r.school_year_id
         AND p.current_class_group_id=d.class_group_id AND p.status='ACTIVE')) DESC,
    r.id DESC;
