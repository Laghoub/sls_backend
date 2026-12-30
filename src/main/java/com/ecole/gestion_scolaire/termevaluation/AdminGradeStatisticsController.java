package com.ecole.gestion_scolaire.termevaluation;

import com.ecole.gestion_scolaire.pedagogy.reports.StatisticsTablePdf;
import org.springframework.http.ResponseEntity;
import java.io.IOException;
import java.time.LocalDate;
import java.util.*;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/grade-statistics")
@PreAuthorize("hasAuthority('EVALUATION_TRIMESTRIELLE_CONTROLER')")
public class AdminGradeStatisticsController {
 private final NamedParameterJdbcTemplate db;
 public AdminGradeStatisticsController(NamedParameterJdbcTemplate db){this.db=db;}
 // One expected entry per active student, teacher, subject and class. A recorded absence counts as entered.
 private static final String WORKLOAD = """
 WITH assignments AS (
 SELECT a.id,a.teacher_id,a.subject_id,a.class_group_id
 FROM teaching_assignment a
 WHERE a.school_year_id=:year AND a.status IN ('ACTIVE','ENDED')
 AND a.start_date<=:endDate AND (a.end_date IS NULL OR a.end_date>=:startDate)
 ), expected AS (
 SELECT DISTINCT a.teacher_id,a.subject_id,a.class_group_id,en.student_id,
 cg.name AS class_name,su.name AS subject_name,concat_ws(' ',p.first_name,p.last_name) AS teacher_name
 FROM assignments a JOIN class_group cg ON cg.id=a.class_group_id
 JOIN subject su ON su.id=a.subject_id JOIN teacher t ON t.id=a.teacher_id
 JOIN employee emp ON emp.id=t.employee_id JOIN person p ON p.id=emp.person_id
 JOIN pedagogical_class_roster en ON en.current_class_group_id=a.class_group_id
 AND en.school_year_id=:year AND en.status='ACTIVE'
 WHERE (CAST(:classId AS BIGINT) IS NULL OR a.class_group_id=:classId)
 AND (CAST(:teacherId AS BIGINT) IS NULL OR a.teacher_id=:teacherId)
 AND (CAST(:subjectId AS BIGINT) IS NULL OR a.subject_id=:subjectId)
 ), recorded AS (
 SELECT DISTINCT a.teacher_id,a.subject_id,a.class_group_id,g.student_id
 FROM assignments a JOIN teacher_evaluation e ON e.teaching_assignment_id=a.id AND e.teacher_id=a.teacher_id
 JOIN teacher_evaluation_grade g ON g.evaluation_id=e.id
 WHERE e.evaluation_date BETWEEN :startDate AND :endDate
 AND upper(trim(e.title)) IN (:titles)
 AND e.status NOT IN ('CANCELLED','DELETED') AND (g.score IS NOT NULL OR g.absent=true)
 ), workload AS (
 SELECT x.*, (r.student_id IS NOT NULL) AS entered
 FROM expected x LEFT JOIN recorded r USING(teacher_id,subject_id,class_group_id,student_id)
 )
 """;
 private static final String COUNTS="""
 count(*) AS expected_count, count(*) FILTER (WHERE entered) AS entered_count,
 count(*) FILTER (WHERE NOT entered) AS missing_count,
 coalesce(round(100.0*count(*) FILTER (WHERE entered)/nullif(count(*),0),1),0) AS completion_percent
 """;
 @GetMapping
 @Transactional(readOnly=true, isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
 public Map<String,Object> statistics(@RequestParam Long schoolYearId,
 @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate from,
 @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate to,
 @RequestParam String type,@RequestParam(required=false) Long classGroupId,
 @RequestParam(required=false) Long teacherId,@RequestParam(required=false) Long subjectId){
 if(from.isAfter(to))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Période invalide");
 var titles=switch(type.trim().toUpperCase(Locale.ROOT)){
 case "DEVOIR" -> List.of("DEVOIR");
 case "EXAMEN" -> List.of("EXAMEN");
 case "EVALUATION","ÉVALUATION" -> List.of("EVALUATION","ÉVALUATION");
 default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Type invalide");
 };
 var p=new MapSqlParameterSource().addValue("year",schoolYearId).addValue("startDate",from).addValue("endDate",to)
 .addValue("titles",titles).addValue("classId",classGroupId).addValue("teacherId",teacherId).addValue("subjectId",subjectId);
 var result=new LinkedHashMap<String,Object>();
 result.put("summary",db.queryForMap(WORKLOAD+"SELECT "+COUNTS+" FROM workload",p));
 result.put("classes",db.queryForList(WORKLOAD+"SELECT class_group_id,class_name,"+COUNTS+" FROM workload GROUP BY class_group_id,class_name ORDER BY class_name",p));
 result.put("teachers",db.queryForList(WORKLOAD+"SELECT teacher_id,teacher_name,"+COUNTS+" FROM workload GROUP BY teacher_id,teacher_name ORDER BY teacher_name",p));
 result.put("assignments",db.queryForList(WORKLOAD+"SELECT teacher_id,teacher_name,class_group_id,class_name,subject_id,subject_name,"+COUNTS+" FROM workload GROUP BY teacher_id,teacher_name,class_group_id,class_name,subject_id,subject_name ORDER BY class_name,teacher_name,subject_name",p));
 return result;
 }
 @GetMapping("/pdf")
 @Transactional(readOnly=true, isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
 public ResponseEntity<byte[]> pdf(@RequestParam Long schoolYearId,
 @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate from,
 @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate to,
 @RequestParam String type,@RequestParam(required=false) Long classGroupId,
 @RequestParam(required=false) Long teacherId,@RequestParam(required=false) Long subjectId)throws IOException{
 var data=statistics(schoolYearId,from,to,type,classGroupId,teacherId,subjectId);
 @SuppressWarnings("unchecked") var summary=(Map<String,Object>)data.get("summary");
 @SuppressWarnings("unchecked") var assignments=(List<Map<String,Object>>)data.get("assignments");
 var rows=assignments.stream().map(r->StatisticsTablePdf.row(r,"class_name","teacher_name","subject_name","expected_count","entered_count","missing_count","completion_percent")).toList();
 return StatisticsTablePdf.response("statistiques-notes.pdf","Suivi de la saisie des notes — "+type,"Période : "+from+" au "+to+" | Année ID : "+schoolYearId+" | Classe : "+Objects.toString(classGroupId,"Toutes")+" | Enseignant : "+Objects.toString(teacherId,"Tous")+" | Matière : "+Objects.toString(subjectId,"Toutes"),"Attendues : "+summary.get("expected_count")+" | Saisies : "+summary.get("entered_count")+" | Manquantes : "+summary.get("missing_count")+" | Avancement : "+summary.get("completion_percent")+" %",new String[]{"Classe","Enseignant","Matière","Attendues","Saisies","Manquantes","%"},new float[]{100,200,170,75,75,95,63},rows);
 }

}
