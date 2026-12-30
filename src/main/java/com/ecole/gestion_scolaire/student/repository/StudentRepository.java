package com.ecole.gestion_scolaire.student.repository;

import com.ecole.gestion_scolaire.student.entity.Student;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.*;

public interface StudentRepository extends JpaRepository<Student, Long> {
    public interface PedagogicalStudent {
        Long getStudentId();
        String getStudentNumber();
        String getFirstName();
        String getLastName();
        String getStatus();
    }
    @Query(value = """
      SELECT s.id AS "studentId",s.student_number AS "studentNumber",p.first_name AS "firstName",
             p.last_name AS "lastName",s.status AS "status"
      FROM pedagogical_class_roster r JOIN student s ON s.id=r.student_id
      JOIN person p ON p.id=s.person_id
      WHERE r.school_year_id=:year AND r.current_class_group_id=:classId AND r.status='ACTIVE'
      ORDER BY p.last_name,p.first_name,s.id
      """, nativeQuery = true)
    List<PedagogicalStudent> findPedagogicalClass(@Param("year") Long year, @Param("classId") Long classId);

    @Query(value = """
      SELECT s.id AS "studentId",s.student_number AS "studentNumber",
             coalesce(nullif(btrim(n.first_name_ar),''),p.first_name) AS "firstName",
             coalesce(nullif(btrim(n.last_name_ar),''),p.last_name) AS "lastName",
             s.status AS "status"
      FROM pedagogical_class_roster r JOIN student s ON s.id=r.student_id
      JOIN person p ON p.id=s.person_id
      LEFT JOIN pedagogical_official_name n ON n.student_id=s.id AND n.school_year_id=r.school_year_id
      WHERE r.school_year_id=:year AND r.current_class_group_id=:classId AND r.status='ACTIVE'
      ORDER BY "lastName","firstName",s.id
      """, nativeQuery = true)
    List<PedagogicalStudent> findPedagogicalClassArabic(@Param("year") Long year, @Param("classId") Long classId);

    @Query(value = """
      SELECT concat_ws(' ',nullif(btrim(n.first_name_ar),''),nullif(btrim(n.last_name_ar),''))
      FROM pedagogical_official_name n WHERE n.student_id=:student AND n.school_year_id=:year
      """, nativeQuery = true)
    Optional<String> findOfficialDisplayName(@Param("student") Long student, @Param("year") Long year);

    Optional<Student> findByPersonId(Long personId);

    Optional<Student> findByStudentNumber(String studentNumber);

    boolean existsByPersonId(Long personId);

    boolean existsByStudentNumber(String studentNumber);

    @Query("SELECT s FROM Student s WHERE s.status <> 'MERGED_PEDAGOGICAL' ORDER BY s.studentNumber")
    List<Student> findAllByOrderByStudentNumberAsc();

    @Query("""
        SELECT s
        FROM Student s
        JOIN s.person p
        WHERE s.status <> 'MERGED_PEDAGOGICAL' AND (
            :search IS NULL
            OR :search = ''
            OR LOWER(p.lastName)
                LIKE LOWER(CONCAT('%', :search, '%'))
            OR LOWER(p.firstName)
                LIKE LOWER(CONCAT('%', :search, '%'))
            OR LOWER(CONCAT(p.firstName, ' ', p.lastName))
                LIKE LOWER(CONCAT('%', :search, '%'))
            OR LOWER(CONCAT(p.lastName, ' ', p.firstName))
                LIKE LOWER(CONCAT('%', :search, '%'))
            OR LOWER(s.studentNumber)
                LIKE LOWER(CONCAT('%', :search, '%'))
            OR LOWER(s.status)
                LIKE LOWER(CONCAT('%', :search, '%'))
            OR LOWER(COALESCE(p.phone, ''))
                LIKE LOWER(CONCAT('%', :search, '%'))
            OR LOWER(COALESCE(p.email, ''))
                LIKE LOWER(CONCAT('%', :search, '%')))
        """)
    Page<Student> search(@Param("search") String search, Pageable pageable);

    @Query("""
      SELECT DISTINCT s FROM Student s JOIN s.person p
      WHERE EXISTS (SELECT e.id FROM StudentEnrollment e, ClassGroup cg
                    WHERE e.student = s AND cg.id = e.currentClassGroupId
                    AND cg.level.cycle.code = :cycle AND e.status = com.ecole.gestion_scolaire.registration.enums.EnrollmentStatus.ACTIVE)
      AND (:search IS NULL OR :search = '' OR LOWER(p.lastName) LIKE LOWER(CONCAT('%', :search, '%'))
           OR LOWER(p.firstName) LIKE LOWER(CONCAT('%', :search, '%'))
           OR LOWER(s.studentNumber) LIKE LOWER(CONCAT('%', :search, '%')))
      """)
    Page<Student> searchForCycle(@Param("search") String search, @Param("cycle") String cycle, Pageable pageable);

    @Query("""
      SELECT CASE WHEN COUNT(e) > 0 THEN true ELSE false END FROM StudentEnrollment e, ClassGroup cg
      WHERE e.student.id = :studentId AND cg.id = e.currentClassGroupId
      AND cg.level.cycle.code = :cycle AND e.status = com.ecole.gestion_scolaire.registration.enums.EnrollmentStatus.ACTIVE
      """)
    boolean isStudentInCycle(@Param("studentId") Long studentId, @Param("cycle") String cycle);


    @Query(value="""
      SELECT DISTINCT r.birth_date FROM digitization_identity i
      JOIN digitization_roster r ON r.identity_id=i.id
      WHERE i.student_id=:studentId AND r.birth_date IS NOT NULL
      """,nativeQuery=true)
    List<java.time.LocalDate> officialBirthDates(@Param("studentId") Long studentId);
}
