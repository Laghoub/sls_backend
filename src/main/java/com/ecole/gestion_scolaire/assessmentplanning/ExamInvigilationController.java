package com.ecole.gestion_scolaire.assessmentplanning;

import com.ecole.gestion_scolaire.pedagogy.reports.StatisticsTablePdf;
import org.springframework.http.ResponseEntity;
import java.io.IOException;
import com.ecole.gestion_scolaire.identity.service.SurveillantCycleScope;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.time.LocalDate;
import java.util.*;

@RestController
@RequestMapping("/api/exam-invigilation")
public class ExamInvigilationController {
 private final JdbcTemplate db;
 private final SurveillantCycleScope scope;
 private static final String READ="hasAnyAuthority('ROLE_ADMIN','SURVEILLANCE_EXAMEN_CONSULTER','SURVEILLANCE_EXAMEN_AFFECTER')";
 private static final String WRITE="hasAnyAuthority('ROLE_ADMIN','SURVEILLANCE_EXAMEN_AFFECTER')";
 private static final String BASE="""
 SELECT e.id AS entry_id,s.id AS schedule_id,s.school_year_id,s.term,s.title,s.status,
 cg.id AS class_group_id,cg.name AS class_name,c.code AS cycle_code,
 e.assessment_date,e.start_time,e.end_time,e.room,su.name AS subject_name
 FROM assessment_schedule_entry e JOIN assessment_schedule s ON s.id=e.schedule_id
 JOIN class_group cg ON cg.id=s.class_group_id JOIN level l ON l.id=cg.level_id
 JOIN cycle c ON c.id=l.cycle_id JOIN subject su ON su.id=e.subject_id
 WHERE s.assessment_type='EXAMEN'
 """;
 private static final String ELIGIBLE="""
 SELECT DISTINCT t.id,p.first_name,p.last_name,emp.employee_number
 FROM teacher t JOIN employee emp ON emp.id=t.employee_id JOIN person p ON p.id=emp.person_id
 WHERE t.status='ACTIVE'
 """;
 public ExamInvigilationController(JdbcTemplate db,SurveillantCycleScope scope){this.db=db;this.scope=scope;}
 public record AssignmentRequest(@NotNull Long teacherId){}
 private String username(){return SecurityContextHolder.getContext().getAuthentication().getName();}
 private Map<String,Object> entry(long id){var rows=db.queryForList(BASE+" AND e.id=?",id);if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Examen introuvable");var row=rows.get(0);scope.assertCycle((String)row.get("cycle_code"));return row;}
 private Map<String,Object> writable(long id){var row=entry(id);if(!"PUBLISHED".equals(row.get("status")))throw new ResponseStatusException(HttpStatus.CONFLICT,"Le calendrier doit être publié et non archivé");return row;}
 private List<Map<String,Object>> assignments(long id){return db.queryForList("""
 SELECT i.id,i.teacher_id,i.published,p.first_name,p.last_name,emp.employee_number
 FROM exam_invigilation i JOIN teacher t ON t.id=i.teacher_id JOIN employee emp ON emp.id=t.employee_id
 JOIN person p ON p.id=emp.person_id WHERE i.entry_id=? ORDER BY p.last_name,p.first_name,i.id
 """,id);}
 @GetMapping("/entries") @PreAuthorize(READ)
 public List<Map<String,Object>> entries(@RequestParam Long schoolYearId,@RequestParam(required=false) Integer term,@RequestParam(required=false) @org.springframework.format.annotation.DateTimeFormat(iso=org.springframework.format.annotation.DateTimeFormat.ISO.DATE) LocalDate date,@RequestParam(required=false) Long classGroupId){
  String sql=BASE+" AND s.school_year_id=? AND s.status='PUBLISHED'";List<Object> args=new ArrayList<>();args.add(schoolYearId);
  String cycle=scope.restrictedCycle();if(cycle!=null){sql+=" AND c.code=?";args.add(cycle);}if(term!=null){sql+=" AND s.term=?";args.add(term);}if(date!=null){sql+=" AND e.assessment_date=?";args.add(date);}if(classGroupId!=null){sql+=" AND cg.id=?";args.add(classGroupId);}
  var rows=db.queryForList(sql+" ORDER BY e.assessment_date,e.start_time,cg.name,e.id",args.toArray());for(var row:rows)row.put("assignments",assignments(((Number)row.get("entry_id")).longValue()));return rows;
 }
 @GetMapping("/entries/{id}/teachers") @PreAuthorize(READ)
 public List<Map<String,Object>> teachers(@PathVariable long id){entry(id);return db.queryForList(ELIGIBLE+" ORDER BY p.last_name,p.first_name,t.id");}
 // Serialize assignment writes, including conflicts between different classes/cycles.
 private void lock(){db.execute("LOCK TABLE exam_invigilation IN SHARE ROW EXCLUSIVE MODE");}
 @PostMapping("/entries/{id}/assignments") @PreAuthorize(WRITE) @Transactional
 public List<Map<String,Object>> assign(@PathVariable long id,@Valid @RequestBody AssignmentRequest request){
  lock();var r=writable(id);long teacher=request.teacherId();
  if(!Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM teacher WHERE id=? AND status='ACTIVE')",Boolean.class,teacher)))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Enseignant inexistant ou inactif");
  Boolean conflict=db.queryForObject("""
 SELECT EXISTS(SELECT 1 FROM exam_invigilation i JOIN assessment_schedule_entry e ON e.id=i.entry_id
 JOIN assessment_schedule s ON s.id=e.schedule_id WHERE i.teacher_id=? AND s.status='PUBLISHED'
 AND e.assessment_date=? AND e.start_time<? AND e.end_time>?)
 """,Boolean.class,teacher,r.get("assessment_date"),r.get("end_time"),r.get("start_time"));
  if(Boolean.TRUE.equals(conflict))throw new ResponseStatusException(HttpStatus.CONFLICT,"Enseignant déjà affecté sur ce créneau");
  db.update("INSERT INTO exam_invigilation(entry_id,teacher_id,assigned_by) VALUES(?,?,(SELECT id FROM user_account WHERE username=?))",id,teacher,username());return assignments(id);
 }
 @DeleteMapping("/entries/{id}/assignments/{assignmentId}") @PreAuthorize(WRITE) @Transactional
 public void remove(@PathVariable long id,@PathVariable long assignmentId){lock();writable(id);if(db.update("DELETE FROM exam_invigilation WHERE id=? AND entry_id=?",assignmentId,id)==0)throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Affectation introuvable");}
 @PatchMapping("/entries/{id}/publish") @PreAuthorize(WRITE) @Transactional
 public List<Map<String,Object>> publish(@PathVariable long id){lock();writable(id);db.update("UPDATE exam_invigilation SET published=true WHERE entry_id=?",id);return assignments(id);}
 @GetMapping("/me") @PreAuthorize("hasAuthority('PORTAIL_ENSEIGNANT_ACCEDER')")
 public List<Map<String,Object>> mine(){return db.queryForList(BASE+"""
 AND s.status='PUBLISHED' AND EXISTS(SELECT 1 FROM exam_invigilation i JOIN teacher t ON t.id=i.teacher_id
 JOIN employee emp ON emp.id=t.employee_id JOIN user_account ua ON ua.person_id=emp.person_id
 WHERE i.entry_id=e.id AND i.published=true AND ua.username=?)
 ORDER BY e.assessment_date,e.start_time,e.id
 """,username());}
 @GetMapping("/pdf") @PreAuthorize(READ)
 @Transactional(readOnly=true, isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
 public ResponseEntity<byte[]> pdf(@RequestParam Long schoolYearId,@RequestParam(required=false) Integer term,
 @RequestParam(required=false) @org.springframework.format.annotation.DateTimeFormat(iso=org.springframework.format.annotation.DateTimeFormat.ISO.DATE) LocalDate date,
 @RequestParam(required=false) Long classGroupId,@RequestParam(required=false) String cycleCode,@RequestParam(required=false) Long teacherId)throws IOException{
 var rows=new ArrayList<List<String>>();
 for(var r:entries(schoolYearId,term,date,classGroupId)){
 if(cycleCode!=null&&!cycleCode.equals(r.get("cycle_code")))continue;
 @SuppressWarnings("unchecked") var assigned=(List<Map<String,Object>>)r.get("assignments");
 if(teacherId!=null&&assigned.stream().noneMatch(a->teacherId.equals(((Number)a.get("teacher_id")).longValue())))continue;
 String names=assigned.stream().map(a->StatisticsTablePdf.value(a,"first_name")+" "+StatisticsTablePdf.value(a,"last_name")+(Boolean.TRUE.equals(a.get("published"))?"":" (brouillon)")).collect(java.util.stream.Collectors.joining(" ; "));
 rows.add(List.of(StatisticsTablePdf.value(r,"assessment_date"),StatisticsTablePdf.value(r,"start_time")+" - "+StatisticsTablePdf.value(r,"end_time"),StatisticsTablePdf.value(r,"class_name"),StatisticsTablePdf.value(r,"subject_name"),names.isEmpty()?"Non affecté":names));
 }
 return StatisticsTablePdf.response("surveillances-examens.pdf","Planning des surveillances d'examens","Année ID : "+schoolYearId+" | Trimestre : "+Objects.toString(term,"Tous")+" | Date : "+Objects.toString(date,"Toutes")+" | Classe : "+Objects.toString(classGroupId,"Toutes")+" | Cycle : "+Objects.toString(cycleCode,Objects.toString(scope.restrictedCycle(),"Tous"))+" | Enseignant : "+Objects.toString(teacherId,"Tous"),"Créneaux : "+rows.size(),new String[]{"Date","Horaire","Classe","Matière","Surveillants"},new float[]{90,120,110,170,288},rows);
 }

}
