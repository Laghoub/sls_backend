package com.ecole.gestion_scolaire.student.dto;

import jakarta.validation.constraints.*;
import jakarta.validation.Valid;
import com.ecole.gestion_scolaire.identity.dto.PersonUpdateRequest;

import java.time.LocalDate;

public record StudentUpdateRequest(

        LocalDate initialAdmissionDate,

        @NotBlank
        @Size(max = 30)
        String status,
        @Valid PersonUpdateRequest person

) {
    public StudentUpdateRequest(LocalDate initialAdmissionDate,String status){this(initialAdmissionDate,status,null);}
}