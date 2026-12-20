package com.ecole.gestion_scolaire.hr.service;

import com.ecole.gestion_scolaire.hr.dto.*;
import com.ecole.gestion_scolaire.hr.entity.*;
import com.ecole.gestion_scolaire.hr.enums.*;
import com.ecole.gestion_scolaire.hr.repository.*;
import com.ecole.gestion_scolaire.school.repository.*;
import com.ecole.gestion_scolaire.school.entity.SchoolYear;
import com.ecole.gestion_scolaire.common.exception.*;
import com.ecole.gestion_scolaire.identity.service.SurveillantCycleScope;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

@Service
@Transactional
public class TeachingAssignmentService {
    private final TeachingAssignmentRepository repo;
    private final TeacherRepository teachers;
    private final SubjectRepository subjects;
    private final SchoolYearRepository years;
    private final ClassGroupRepository classes;
    private final TeacherSubjectRepository teacherSubjects;
    private final SurveillantCycleScope scope;
    private final NamedParameterJdbcTemplate db;

    public TeachingAssignmentService(TeachingAssignmentRepository r, TeacherRepository t, SubjectRepository s,
            SchoolYearRepository y, ClassGroupRepository c, TeacherSubjectRepository ts,
            SurveillantCycleScope scope, NamedParameterJdbcTemplate db) {
        repo=r; teachers=t; subjects=s; years=y; classes=c; teacherSubjects=ts;
        this.scope=scope; this.db=db;
    }

    public TeachingAssignmentResponse create(TeachingAssignmentRequest q) {
        var c=classes.findById(q.classGroupId()).orElseThrow(()->new ResourceNotFoundException("Classe introuvable"));
        scope.assertCycle(c.getLevel().getCycle().getCode());
        if(!c.getSchoolYear().getId().equals(q.schoolYearId()))
            throw new BusinessRuleException("La classe n'appartient pas à l'année scolaire sélectionnée.");
        if(repo.existsBySchoolYearIdAndTeacherIdAndSubjectIdAndClassGroupIdAndStatus(q.schoolYearId(), q.teacherId(), q.subjectId(), q.classGroupId(), AssignmentStatus.ACTIVE))
            throw new BusinessRuleException("Cette affectation existe déjà.");
        if(!teacherSubjects.existsByTeacherIdAndSubjectId(q.teacherId(), q.subjectId()))
            throw new BusinessRuleException("La matière doit d'abord être rattachée à l'enseignant.");
        var a=new TeachingAssignment();
        a.setSchoolYear(years.findById(q.schoolYearId()).orElseThrow(()->new ResourceNotFoundException("Année scolaire introuvable")));
        validateDates(a.getSchoolYear(), q.startDate(), q.endDate());
        a.setTeacher(teachers.findById(q.teacherId()).orElseThrow(()->new ResourceNotFoundException("Enseignant introuvable")));
        a.setSubject(subjects.findById(q.subjectId()).orElseThrow(()->new ResourceNotFoundException("Matière introuvable")));
        a.setClassGroup(c);
        a.setStartDate(q.startDate());
        a.setEndDate(q.endDate());
        assertNoOverlap(a,q.startDate(),q.endDate());
        return map(repo.save(a));
    }

    /** Updates dates only; do not retroactively shrink an assignment already used by other modules. */
    public TeachingAssignmentResponse updateDates(Long id, TeachingAssignmentDatesRequest q) {
        var a=getForMutation(id);
        requireActive(a);
        validateDates(a.getSchoolYear(), q.startDate(), q.endDate());
        if(Objects.equals(a.getStartDate(),q.startDate()) && Objects.equals(a.getEndDate(),q.endDate())) return map(a);
        boolean narrows=q.startDate().isAfter(a.getStartDate()) ||
            (q.endDate()!=null && (a.getEndDate()==null || q.endDate().isBefore(a.getEndDate())));
        if(narrows) {
            var linked=dependencies(a);
            if(!linked.isEmpty()) throw new BusinessRuleException(
                "Impossible de réduire les dates d'une affectation déjà utilisée ("+String.join(", ",linked)+
                "). Pour mettre fin à l'affectation, utilisez Clôturer après avoir vérifié l'emploi du temps.");
        }
        // An extension or date correction must not overlap a previous assignment for the very same tuple.
        assertNoOverlap(a,q.startDate(),q.endDate());
        a.setStartDate(q.startDate());
        a.setEndDate(q.endDate());
        return map(repo.save(a));
    }

    /** The requested date is the last day of the assignment, not the first day of inactivity. */
    public TeachingAssignmentResponse end(Long id, LocalDate end) {
        var a=getForMutation(id);
        if(a.getStatus()==AssignmentStatus.ENDED && Objects.equals(a.getEndDate(),end)) return map(a);
        if(a.getStatus()==AssignmentStatus.ENDED)
            throw new BusinessRuleException("Cette affectation est déjà clôturée.");
        if(end==null) throw new BusinessRuleException("La date de clôture est obligatoire.");
        validateDates(a.getSchoolYear(), a.getStartDate(), end);
        if(end.isAfter(LocalDate.now(ZoneId.of("Africa/Algiers"))))
            throw new BusinessRuleException("La clôture immédiate ne peut pas être datée dans le futur.");
        if(a.getEndDate()!=null && end.isAfter(a.getEndDate()))
            throw new BusinessRuleException("La date de clôture ne peut pas dépasser la date de fin prévue.");

        var parameters=params(a).addValue("end",end);
        if(exists("""
            SELECT EXISTS (SELECT 1 FROM schedule_entry
                WHERE teaching_assignment_id=:id AND status='ACTIVE'
                AND (valid_until IS NULL OR valid_until>:end))
            """,parameters))
            throw new BusinessRuleException("Des créneaux actifs dépassent cette date. Terminez ou désactivez les créneaux concernés dans l'emploi du temps avant de clôturer.");
        if(exists("""
            SELECT EXISTS (
                SELECT 1 FROM class_session WHERE teacher_id=:teacher AND class_group_id=:classId
                    AND subject_id=:subject AND session_date>:end AND session_date<=:yearEnd
                UNION ALL SELECT 1 FROM assessment WHERE teaching_assignment_id=:id AND assessment_date>:end
                UNION ALL SELECT 1 FROM teacher_evaluation WHERE teaching_assignment_id=:id AND evaluation_date>:end
                UNION ALL SELECT 1 FROM term_student_evaluation e
                    JOIN term_evaluation_campaign c ON c.id=e.campaign_id
                    WHERE c.school_year_id=:year AND e.teacher_id=:teacher AND e.class_group_id=:classId AND e.subject_id=:subject
                    AND c.evaluation_from>:end
            )
            """,parameters))
            throw new BusinessRuleException("Des séances ou évaluations sont enregistrées après cette date. Choisissez une date de clôture compatible avec l'historique.");

        a.setEndDate(end);
        a.setStatus(AssignmentStatus.ENDED);
        return map(repo.save(a));
    }

    /** Physical deletion is only for unused erroneous assignments. No cascade or child deletion. */
    public void delete(Long id) {
        var a=getForMutation(id);
        if(a.getStatus()==AssignmentStatus.ENDED)
            throw new BusinessRuleException("Une affectation clôturée doit rester dans l'historique.");
        var linked=dependencies(a);
        if(!linked.isEmpty()) throw new BusinessRuleException(
            "Suppression impossible : cette affectation est déjà utilisée ("+String.join(", ",linked)+"). Utilisez Clôturer pour conserver l'historique.");
        try {
            repo.delete(a);
            // Surface any FK constraint violation in this transaction instead of after the response.
            repo.flush();
        } catch(DataIntegrityViolationException ex) {
            throw new BusinessRuleException("Suppression impossible : d'autres données utilisent cette affectation. Aucun enregistrement lié n'a été supprimé.");
        }
    }

    private List<String> dependencies(TeachingAssignment a) {
        // Direct references plus important records identified by school year / teacher / class / subject.
        return db.queryForList("""
            SELECT 'emploi du temps' AS reason WHERE EXISTS (SELECT 1 FROM schedule_entry WHERE teaching_assignment_id=:id)
            UNION ALL SELECT 'évaluations' WHERE EXISTS (SELECT 1 FROM assessment WHERE teaching_assignment_id=:id)
            UNION ALL SELECT 'résultats scolaires' WHERE EXISTS (SELECT 1 FROM student_subject_result WHERE teaching_assignment_id=:id)
            UNION ALL SELECT 'exercices' WHERE EXISTS (SELECT 1 FROM teacher_exercise WHERE teaching_assignment_id=:id)
            UNION ALL SELECT 'notes et évaluations du portail' WHERE EXISTS (SELECT 1 FROM teacher_evaluation WHERE teaching_assignment_id=:id)
            UNION ALL SELECT 'séances et assiduité' WHERE EXISTS (SELECT 1 FROM class_session
                WHERE teacher_id=:teacher AND class_group_id=:classId AND subject_id=:subject
                AND session_date BETWEEN :yearStart AND :yearEnd)
            UNION ALL SELECT 'évaluations trimestrielles' WHERE EXISTS (
                SELECT 1 FROM term_student_evaluation e JOIN term_evaluation_campaign c ON c.id=e.campaign_id
                WHERE c.school_year_id=:year AND e.teacher_id=:teacher AND e.class_group_id=:classId AND e.subject_id=:subject)
            UNION ALL SELECT 'campagne de satisfaction ouverte ou terminée' WHERE EXISTS (
                SELECT 1 FROM excellence_question q JOIN excellence_campaign c ON c.id=q.campaign_id
                WHERE c.school_year_id=:year AND c.state<>'DRAFT'
                AND q.teacher_id=:teacher AND q.class_id=:classId AND q.subject_id=:subject)
            """,params(a),String.class);
    }

    private void assertNoOverlap(TeachingAssignment a,LocalDate start,LocalDate end) {
        if(exists("""
            SELECT EXISTS (SELECT 1 FROM teaching_assignment t
                WHERE t.id<>:id AND t.school_year_id=:year AND t.teacher_id=:teacher
                AND t.class_group_id=:classId AND t.subject_id=:subject
                AND t.start_date<=:rangeEnd AND (t.end_date IS NULL OR t.end_date>=:rangeStart))
            """,params(a).addValue("rangeStart",start).addValue("rangeEnd",end==null?a.getSchoolYear().getEndDate():end)))
            throw new BusinessRuleException("Les nouvelles dates chevauchent une autre affectation du même enseignant, de la même matière et de la même classe.");
    }

    private boolean exists(String sql,MapSqlParameterSource params) {
        return Boolean.TRUE.equals(db.queryForObject(sql,params,Boolean.class));
    }

    private MapSqlParameterSource params(TeachingAssignment a) {
        return new MapSqlParameterSource()
            .addValue("id",a.getId()==null?0L:a.getId()).addValue("year",a.getSchoolYear().getId())
            .addValue("yearStart",a.getSchoolYear().getStartDate()).addValue("yearEnd",a.getSchoolYear().getEndDate())
            .addValue("teacher",a.getTeacher().getId()).addValue("classId",a.getClassGroup().getId())
            .addValue("subject",a.getSubject().getId());
    }

    private void validateDates(SchoolYear year,LocalDate from,LocalDate until) {
        if(from==null || (until!=null && until.isBefore(from)))
            throw new BusinessRuleException("La date de fin ne peut pas être antérieure à la date de début.");
        if(from.isBefore(year.getStartDate()) || from.isAfter(year.getEndDate())
                || (until!=null && until.isAfter(year.getEndDate())))
            throw new BusinessRuleException("Les dates doivent appartenir à l'année scolaire sélectionnée.");
    }

    private void requireActive(TeachingAssignment a) {
        if(a.getStatus()!=AssignmentStatus.ACTIVE)
            throw new BusinessRuleException("Seules les affectations actives peuvent être modifiées.");
    }

    @Transactional(readOnly=true)
    public List<TeachingAssignmentResponse> byTeacher(Long id) {
        String cycle=scope.restrictedCycle();
        return repo.findByTeacherIdOrderByStartDateDesc(id).stream()
            .filter(a->cycle==null || cycle.equalsIgnoreCase(a.getClassGroup().getLevel().getCycle().getCode()))
            .map(this::map).toList();
    }

    @Transactional(readOnly=true)
    public List<TeachingAssignmentResponse> byClass(Long y,Long c) {
        var classe=classes.findById(c).orElseThrow(()->new ResourceNotFoundException("Classe introuvable"));
        scope.assertCycle(classe.getLevel().getCycle().getCode());
        return repo.findBySchoolYearIdAndClassGroupIdAndStatus(y,c,AssignmentStatus.ACTIVE).stream().map(this::map).toList();
    }

    private TeachingAssignment getForMutation(Long id) {
        var a=repo.findForUpdate(id).orElseThrow(()->new ResourceNotFoundException("Affectation introuvable"));
        scope.assertCycle(a.getClassGroup().getLevel().getCycle().getCode());
        return a;
    }
    private TeachingAssignmentResponse map(TeachingAssignment a) {
        var p=a.getTeacher().getEmployee().getPerson();
        return new TeachingAssignmentResponse(a.getId(),a.getSchoolYear().getId(),a.getSchoolYear().getLabel(),
            a.getTeacher().getId(),p.getFirstName()+" "+p.getLastName(),a.getSubject().getId(),a.getSubject().getName(),
            a.getClassGroup().getId(),a.getClassGroup().getName(),a.getStartDate(),a.getEndDate(),a.getStatus().name());
    }
}
