package com.ecole.gestion_scolaire.hr.repository;

import com.ecole.gestion_scolaire.hr.entity.TeachingAssignment;
import com.ecole.gestion_scolaire.hr.enums.AssignmentStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.*;

public interface TeachingAssignmentRepository extends JpaRepository<TeachingAssignment, Long> {
    List<TeachingAssignment> findByTeacherIdOrderByStartDateDesc(Long teacherId);
    List<TeachingAssignment> findBySchoolYearIdAndClassGroupIdAndStatus(Long schoolYearId, Long classGroupId, AssignmentStatus status);
    boolean existsBySchoolYearIdAndTeacherIdAndSubjectIdAndClassGroupIdAndStatus(Long y, Long t, Long s, Long c, AssignmentStatus st);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from TeachingAssignment a where a.id = :id")
    Optional<TeachingAssignment> findForUpdate(@Param("id") Long id);
}
