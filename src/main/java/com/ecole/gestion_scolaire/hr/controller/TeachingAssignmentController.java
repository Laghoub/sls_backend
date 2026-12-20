package com.ecole.gestion_scolaire.hr.controller;

import com.ecole.gestion_scolaire.hr.dto.*;
import com.ecole.gestion_scolaire.hr.service.TeachingAssignmentService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/hr/teaching-assignments")
public class TeachingAssignmentController {
    private final TeachingAssignmentService service;
    public TeachingAssignmentController(TeachingAssignmentService service) { this.service = service; }

    @PostMapping
    @PreAuthorize("hasAuthority('ENSEIGNANT_AFFECTER')")
    public ResponseEntity<TeachingAssignmentResponse> create(@Valid @RequestBody TeachingAssignmentRequest q) {
        return ResponseEntity.status(201).body(service.create(q));
    }

    @GetMapping("/teacher/{teacherId}")
    @PreAuthorize("hasAuthority('ENSEIGNANT_CONSULTER')")
    public List<TeachingAssignmentResponse> teacher(@PathVariable Long teacherId) {
        return service.byTeacher(teacherId);
    }

    @GetMapping("/class/{classId}")
    @PreAuthorize("hasAuthority('ENSEIGNANT_CONSULTER')")
    public List<TeachingAssignmentResponse> classe(@PathVariable Long classId, @RequestParam Long schoolYearId) {
        return service.byClass(schoolYearId, classId);
    }

    @PatchMapping("/{id}/dates")
    @PreAuthorize("hasAuthority('ENSEIGNANT_AFFECTER')")
    public TeachingAssignmentResponse updateDates(@PathVariable Long id, @Valid @RequestBody TeachingAssignmentDatesRequest q) {
        return service.updateDates(id, q);
    }

    @PatchMapping("/{id}/end")
    @PreAuthorize("hasAuthority('ENSEIGNANT_AFFECTER')")
    public TeachingAssignmentResponse end(@PathVariable Long id,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return service.end(id, date);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('ENSEIGNANT_AFFECTER')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        service.delete(id);
    }
}
