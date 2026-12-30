package com.ecole.gestion_scolaire.student.service;

import com.ecole.gestion_scolaire.identity.entity.Person;
import com.ecole.gestion_scolaire.identity.dto.PersonUpdateRequest;
import com.ecole.gestion_scolaire.identity.repository.PersonRepository;
import com.ecole.gestion_scolaire.identity.service.PersonService;
import com.ecole.gestion_scolaire.student.dto.*;
import com.ecole.gestion_scolaire.student.entity.Student;
import com.ecole.gestion_scolaire.student.repository.StudentRepository;
import com.ecole.gestion_scolaire.common.exception.BusinessRuleException;
import com.ecole.gestion_scolaire.common.exception.ResourceNotFoundException;
import org.springframework.stereotype.Service;
import com.ecole.gestion_scolaire.common.dto.PageResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.*;

@Service
@Transactional(readOnly = true)
public class StudentService {
    private final StudentRepository repo;
    private final com.ecole.gestion_scolaire.identity.service.SurveillantCycleScope cycleScope;
    private final PersonRepository personRepo;
    private final PersonService personService;

    private final StudentNumberGenerator studentNumberGenerator;

    public StudentService(
            StudentRepository studentRepository,
            PersonRepository personRepository,
            PersonService personService,
            StudentNumberGenerator studentNumberGenerator,
            com.ecole.gestion_scolaire.identity.service.SurveillantCycleScope cycleScope
    ) {
        this.cycleScope = cycleScope;
        this.repo = studentRepository;
        this.personRepo = personRepository;
        this.personService = personService;
        this.studentNumberGenerator =studentNumberGenerator;
    }

    public List<StudentResponse> findAll() {
        return repo.findAllByOrderByStudentNumberAsc().stream().filter(s -> permitted(s.getId())).map(this::toResponse).toList();
    }

    public StudentResponse findById(Long id) {
        return toResponse(get(id));
    }

    @Transactional
    public StudentResponse create(StudentCreateRequest r) {
        if (repo.existsByPersonId(r.personId()))
            throw new BusinessRuleException("Cette personne possède déjà un profil élève.");
        String number = normalize(r.studentNumber());
        if (repo.existsByStudentNumber(number)) throw new BusinessRuleException("Ce numéro élève existe déjà.");
        Person p = personRepo.findById(r.personId()).orElseThrow(() -> new ResourceNotFoundException("Personne introuvable : " + r.personId()));
        Student s = new Student();
        s.setPerson(p);
        s.setStudentNumber(number);
        s.setInitialAdmissionDate(r.initialAdmissionDate());
        s.setStatus(normalize(r.status()));
        return toResponse(repo.save(s));
    }

    @Transactional
    public StudentResponse update(
            Long id,
            StudentUpdateRequest r
    ) {

        Student s = get(id);
        if ("MERGED_PEDAGOGICAL".equals(s.getStatus()))
            throw new BusinessRuleException("Ce profil a été rapproché d’un autre dossier élève.");
        if (r.person()!=null) {
            var p=r.person();
            var existing=s.getPerson();
            // The official identity remains linked to the same student. Do not silently
            // invalidate published grades through a conflicting date of birth.
            if (!Objects.equals(existing.getBirthDate(),p.birthDate()) &&
                    repo.officialBirthDates(id).stream().anyMatch(d -> !Objects.equals(d,p.birthDate())))
                throw new BusinessRuleException("La date de naissance ne correspond pas à la numérisation. Vérifiez le dossier officiel avant de la modifier.");
            // The photo is not part of this form; preserve it even if omitted.
            personService.update(existing.getId(),new PersonUpdateRequest(
                    p.lastName(),p.firstName(),p.birthDate(),p.birthPlace(),p.nationality(),p.sex(),
                    p.address(),p.phone(),p.secondaryPhone(),p.email(),existing.getPhotoReference()));
        }

        s.setInitialAdmissionDate(
                r.initialAdmissionDate()
        );

        s.setStatus(
                normalize(r.status())
        );

        return toResponse(
                repo.save(s)
        );
    }

    public Student get(Long id) {
        Student student = repo.findById(id).orElseThrow(() -> new ResourceNotFoundException("Élève introuvable : " + id));
        if (!permitted(id)) throw new org.springframework.security.access.AccessDeniedException("Élève hors du cycle autorisé");
        return student;
    }

    private StudentResponse toResponse(Student s) {
        return new StudentResponse(s.getId(), s.getPerson().getId(), s.getStudentNumber(), s.getInitialAdmissionDate(), s.getStatus(), s.getCreatedAt(), s.getUpdatedAt(), s.getPerson().getFirstName(), s.getPerson().getLastName());
    }

    private String normalize(String v) {
        return v == null ? null : v.trim().toUpperCase(Locale.ROOT);
    }


    @Transactional
    public StudentWithPersonResponse createWithPerson(
            StudentWithPersonCreateRequest request
    ) {

        Person person =
                personService.createEntity(
                        request.person()
                );

        String studentNumber =
                studentNumberGenerator.generate();


        /*
         * La séquence PostgreSQL garantit déjà
         * normalement l'unicité.
         *
         * La contrainte UNIQUE en base reste
         * notre dernière protection.
         */
        if (
                repo.existsByStudentNumber(
                        studentNumber
                )
        ) {

            throw new BusinessRuleException(
                    "Le matricule élève généré existe déjà."
            );
        }


        Student student =
                new Student();

        student.setPerson(person);

        student.setStudentNumber(
                studentNumber
        );

        student.setInitialAdmissionDate(
                request.initialAdmissionDate()
        );

        student.setStatus(
                request.status()
                        .trim()
                        .toUpperCase()
        );


        OffsetDateTime now =
                OffsetDateTime.now();



        Student saved =
                repo.save(student);


        return new StudentWithPersonResponse(
                toResponse(saved),
                personService.toResponse(person)
        );
    }

    @Transactional(readOnly = true)
    public PageResponse<StudentResponse> search(
            String search,
            int page,
            int size
    ) {

        int safePage = Math.max(page, 0);

        int safeSize = Math.min(
                Math.max(size, 1),
                100
        );

        Pageable pageable =
                PageRequest.of(
                        safePage,
                        safeSize,
                        Sort.by(
                                Sort.Direction.DESC,
                                "createdAt"
                        )
                );


        String normalizedSearch =
                search == null
                        ? ""
                        : search.trim();


        Page<StudentResponse> result =
                (cycleScope.restrictedCycle() == null
                  ? repo.search(normalizedSearch, pageable)
                  : repo.searchForCycle(normalizedSearch, cycleScope.restrictedCycle(), pageable))
                .map(this::toResponse);


        return PageResponse.from(result);
    }


    private boolean permitted(Long id) {
        String cycle = cycleScope.restrictedCycle();
        return cycle == null || repo.isStudentInCycle(id, cycle);
    }

}
