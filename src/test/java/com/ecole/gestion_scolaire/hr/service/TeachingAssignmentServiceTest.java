package com.ecole.gestion_scolaire.hr.service;

import com.ecole.gestion_scolaire.common.exception.BusinessRuleException;
import com.ecole.gestion_scolaire.hr.dto.TeachingAssignmentDatesRequest;
import com.ecole.gestion_scolaire.hr.entity.TeachingAssignment;
import com.ecole.gestion_scolaire.hr.enums.AssignmentStatus;
import com.ecole.gestion_scolaire.hr.repository.*;
import com.ecole.gestion_scolaire.identity.service.SurveillantCycleScope;
import com.ecole.gestion_scolaire.school.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class TeachingAssignmentServiceTest {
    private final TeachingAssignmentRepository repo=mock(TeachingAssignmentRepository.class);
    private final NamedParameterJdbcTemplate db=mock(NamedParameterJdbcTemplate.class);
    private final SurveillantCycleScope scope=mock(SurveillantCycleScope.class);
    private final TeachingAssignment a=mock(TeachingAssignment.class,RETURNS_DEEP_STUBS);
    private final LocalDate today=LocalDate.now(ZoneId.of("Africa/Algiers"));
    private TeachingAssignmentService service;
    @BeforeEach void setup(){
        service=new TeachingAssignmentService(repo,mock(TeacherRepository.class),mock(SubjectRepository.class),
            mock(SchoolYearRepository.class),mock(ClassGroupRepository.class),mock(TeacherSubjectRepository.class),scope,db);
        when(repo.findForUpdate(1L)).thenReturn(Optional.of(a));
        when(repo.save(a)).thenReturn(a);
        when(a.getId()).thenReturn(1L);
        when(a.getSchoolYear().getId()).thenReturn(2L);
        when(a.getSchoolYear().getStartDate()).thenReturn(today.minusMonths(3));
        when(a.getSchoolYear().getEndDate()).thenReturn(today.plusMonths(6));
        when(a.getClassGroup().getId()).thenReturn(3L);
        when(a.getClassGroup().getLevel().getCycle().getCode()).thenReturn("CO");
        when(a.getTeacher().getId()).thenReturn(4L);
        when(a.getSubject().getId()).thenReturn(5L);
        when(a.getStartDate()).thenReturn(today.minusMonths(1));
        when(a.getEndDate()).thenReturn(today.plusMonths(5));
        when(a.getStatus()).thenReturn(AssignmentStatus.ACTIVE);
        when(db.queryForList(anyString(),any(MapSqlParameterSource.class),eq(String.class))).thenReturn(List.of());
        when(db.queryForObject(anyString(),any(MapSqlParameterSource.class),eq(Boolean.class))).thenReturn(false);
    }
    @Test void unusedAssignmentCanBeDeleted(){
        service.delete(1L);
        verify(repo).delete(a);verify(repo).flush();
    }
    @Test void linkedAssignmentCannotBeDeleted(){
        when(db.queryForList(anyString(),any(MapSqlParameterSource.class),eq(String.class))).thenReturn(List.of("emploi du temps","notes"));
        assertThrows(BusinessRuleException.class,()->service.delete(1L));
        verify(repo,never()).delete(any());
    }
    @Test void lateDatabaseConstraintIsReportedAsConflict(){
        doThrow(new DataIntegrityViolationException("FK")).when(repo).flush();
        assertThrows(BusinessRuleException.class,()->service.delete(1L));
    }
    @Test void closePreservesAssignment(){
        service.end(1L,today);
        verify(a).setEndDate(today);verify(a).setStatus(AssignmentStatus.ENDED);verify(repo).save(a);
        verify(repo,never()).delete(any());
    }
    @Test void closeRejectsFutureDate(){
        assertThrows(BusinessRuleException.class,()->service.end(1L,today.plusDays(1)));
        verify(repo,never()).save(any());
    }
    @Test void closeRejectsConflictingSchedule(){
        when(db.queryForObject(contains("schedule_entry"),any(MapSqlParameterSource.class),eq(Boolean.class))).thenReturn(true);
        assertThrows(BusinessRuleException.class,()->service.end(1L,today));
        verify(repo,never()).save(any());
    }
    @Test void dateCorrectionDoesNotChangeClassOrSubject(){
        service.updateDates(1L,new TeachingAssignmentDatesRequest(today.minusMonths(2),today.plusMonths(5)));
        verify(a).setStartDate(today.minusMonths(2));verify(a).setEndDate(today.plusMonths(5));
        verify(a,never()).setClassGroup(any());verify(a,never()).setSubject(any());
    }
    @Test void usedAssignmentCannotBeShortenedByDateCorrection(){
        when(db.queryForList(anyString(),any(MapSqlParameterSource.class),eq(String.class))).thenReturn(List.of("évaluations"));
        assertThrows(BusinessRuleException.class,()->service.updateDates(1L,new TeachingAssignmentDatesRequest(today.minusDays(1),today)));
        verify(repo,never()).save(any());
    }
    @Test void closedAssignmentCannotBeDeleted(){
        when(a.getStatus()).thenReturn(AssignmentStatus.ENDED);
        assertThrows(BusinessRuleException.class,()->service.delete(1L));
        verify(repo,never()).delete(any());
    }
    @Test void deniedCycleCannotMutate(){
        doThrow(new AccessDeniedException("hors cycle")).when(scope).assertCycle("CO");
        assertThrows(AccessDeniedException.class,()->service.delete(1L));
        verify(repo,never()).delete(any());
    }
}
