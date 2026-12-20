package com.ecole.gestion_scolaire.hr.dto;

import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

/** Date-only correction: teacher, subject, class and school year are immutable. */
public record TeachingAssignmentDatesRequest(@NotNull LocalDate startDate, LocalDate endDate) {}
