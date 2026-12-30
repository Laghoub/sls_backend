package com.ecole.gestion_scolaire.temporaryquiz;
import java.time.*;
import java.util.*;
import java.text.Normalizer;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.access.prepost.PreAuthorize;

@RestController
@RequestMapping("/api/temporary-quiz")
public class TemporaryQuizController {
 static final Instant OPEN=Instant.parse("2026-12-12T19:00:00Z");
 static final ZoneId ALGER=ZoneId.of("Africa/Algiers");
 private final JdbcTemplate db;
 public TemporaryQuizController(JdbcTemplate db){this.db=db;}
 record Start(String lastName,String firstName,String level,String language){}
 record Answer(int position,Integer choice){}
 static ResponseStatusException error(HttpStatus status,String code){return new ResponseStatusException(status,code);}
 static String clean(String s){if(s==null)throw error(HttpStatus.BAD_REQUEST,"INVALID_NAME");s=Normalizer.normalize(s,Normalizer.Form.NFKC).strip().replaceAll("(?U)\\s+"," ");if(s.isEmpty()||s.length()>100||!s.matches("[\\p{L}\\p{M} .’'-]+")||!s.matches(".*\\p{L}.*"))throw error(HttpStatus.BAD_REQUEST,"INVALID_NAME");return s;}
 static String key(String s){return Normalizer.normalize(s,Normalizer.Form.NFD).replaceAll("\\p{M}","").toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}]","");}
 static String shuffled(int n){List<Integer> a=new ArrayList<>();for(int i=0;i<n;i++)a.add(i);Collections.shuffle(a,new java.security.SecureRandom());return String.join(",",a.stream().map(String::valueOf).toList());}
 static int[] ints(String s){return Arrays.stream(s.split(",")).mapToInt(Integer::parseInt).toArray();}
 static OffsetDateTime time(Instant i){return i.atOffset(ZoneOffset.UTC);}
 @GetMapping("/public/status") public Map<String,Object> status(){Instant now=Instant.now();return Map.of("serverTime",now,"opensAt",OPEN,"open",!now.isBefore(OPEN),"secondsPerQuestion",30,"questionCount",20);}
 @PostMapping("/public/start") @Transactional public Map<String,Object> start(@RequestBody Start r){
  Instant now=Instant.now();if(now.isBefore(OPEN))throw error(HttpStatus.FORBIDDEN,"NOT_OPEN");
  if(!Set.of("1AS","2AS").contains(Objects.toString(r.level(),""))||!Set.of("ar","fr","en").contains(Objects.toString(r.language(),"")))throw error(HttpStatus.BAD_REQUEST,"INVALID_LEVEL_OR_LANGUAGE");
  String last=clean(r.lastName()),first=clean(r.firstName());UUID id=UUID.randomUUID();String order=shuffled(20);List<String> options=new ArrayList<>();for(int i=0;i<20;i++)options.add(shuffled(4));
  try{db.update("INSERT INTO temporary_quiz_attempts(id,identity_key,last_name,first_name,level,language,started_at,question_order,option_order,answers,deadline) VALUES (?,?,?,?,?,?,?,?,?,?,?)",id,key(last)+":"+key(first),last,first,r.level(),r.language(),time(now),order,String.join(";",options),String.join(",",Collections.nCopies(20,"-1")),time(now.plusSeconds(30)));}catch(DuplicateKeyException e){throw error(HttpStatus.CONFLICT,"ALREADY_ATTEMPTED");}
  return view(load(id));
 }
 static class Attempt {
  UUID id;String last,first,level,lang;Instant start,end,deadline;int pos,score,tabs;int[] order,answers;String[] options;
 }
 Attempt load(UUID id){return db.query("SELECT * FROM temporary_quiz_attempts WHERE id=? FOR UPDATE",(rs,n)->{Attempt a=new Attempt();a.id=id;a.last=rs.getString("last_name");a.first=rs.getString("first_name");a.level=rs.getString("level");a.lang=rs.getString("language");a.start=rs.getObject("started_at",OffsetDateTime.class).toInstant();var end=rs.getObject("finished_at",OffsetDateTime.class);a.end=end==null?null:end.toInstant();a.deadline=rs.getObject("deadline",OffsetDateTime.class).toInstant();a.pos=rs.getInt("position");a.score=rs.getInt("score");a.tabs=rs.getInt("tab_changes");a.order=ints(rs.getString("question_order"));a.answers=ints(rs.getString("answers"));a.options=rs.getString("option_order").split(";");return a;},id).stream().findFirst().orElseThrow(()->error(HttpStatus.NOT_FOUND,"ATTEMPT_NOT_FOUND"));}
 void save(Attempt a){db.update("UPDATE temporary_quiz_attempts SET position=?,answers=?,deadline=?,score=?,finished_at=?,tab_changes=? WHERE id=?",a.pos,String.join(",",Arrays.stream(a.answers).mapToObj(String::valueOf).toList()),time(a.deadline),a.score,a.end==null?null:time(a.end),a.tabs,a.id);}
 void advance(Attempt a,Instant at){a.pos++;if(a.pos==20)a.end=at;else a.deadline=at.plusSeconds(30);}
 void expire(Attempt a,Instant now){while(a.end==null&&!now.isBefore(a.deadline))advance(a,a.deadline);}
 Map<String,Object> view(Attempt a){Map<String,Object> m=new LinkedHashMap<>();m.put("attemptId",a.id);m.put("finished",a.end!=null);m.put("serverTime",Instant.now());m.put("position",a.pos);m.put("total",20);if(a.end==null){var q=QuizBank.forLevel(a.level).get(a.order[a.pos]);String[] t=q.in(a.lang);m.put("question",t[0]);m.put("difficulty",q.difficulty());m.put("options",Arrays.stream(ints(a.options[a.pos])).mapToObj(i->t[i+1]).toList());m.put("deadline",a.deadline);}return m;}
 @GetMapping("/public/attempts/{id}") @Transactional public Map<String,Object> current(@PathVariable UUID id){Attempt a=load(id);expire(a,Instant.now());save(a);return view(a);}
 @PostMapping("/public/attempts/{id}/answer") @Transactional public Map<String,Object> answer(@PathVariable UUID id,@RequestBody Answer r){Attempt a=load(id);Instant now=Instant.now();expire(a,now);if(a.end==null&&r.position()==a.pos){if(r.choice()!=null&&(r.choice()<0||r.choice()>3))throw error(HttpStatus.BAD_REQUEST,"INVALID_CHOICE");if(r.choice()!=null){int selected=ints(a.options[a.pos])[r.choice()];a.answers[a.pos]=selected;if(selected==0)a.score++;advance(a,now);} }save(a);return view(a);}
 @PostMapping("/public/attempts/{id}/tab-change") @Transactional public Map<String,Object> tab(@PathVariable UUID id){Attempt a=load(id);expire(a,Instant.now());if(a.end==null)a.tabs++;save(a);return view(a);}
 @GetMapping("/public/attempts/{id}/pdf") @Transactional public ResponseEntity<byte[]> pdf(@PathVariable UUID id)throws java.io.IOException{Attempt a=load(id);expire(a,Instant.now());save(a);if(a.end==null)throw error(HttpStatus.CONFLICT,"NOT_FINISHED");return QuizPdf.copy(a);}
 void finishExpired(){db.update("UPDATE temporary_quiz_attempts SET finished_at=deadline + (19-position)*interval '30 seconds', position=20 WHERE finished_at IS NULL AND deadline + (19-position)*interval '30 seconds' <= now()");}
 @GetMapping("/admin/results") @PreAuthorize("@administrativeModuleAccess.any(authentication, 'DEVOIR_EN_LIGNE_RESULTATS_CONSULTER')") @Transactional public List<Map<String,Object>> results(@RequestParam(required=false) String level){if(level!=null&&!Set.of("1AS","2AS").contains(level))throw error(HttpStatus.BAD_REQUEST,"INVALID_LEVEL");finishExpired();String sql="SELECT last_name AS \"lastName\",first_name AS \"firstName\",level,language,started_at AS \"startedAt\",finished_at AS \"finishedAt\",score,tab_changes AS \"tabChanges\" FROM temporary_quiz_attempts WHERE finished_at IS NOT NULL";return level==null?db.queryForList(sql+" ORDER BY started_at"):db.queryForList(sql+" AND level=? ORDER BY started_at",level);}
 @GetMapping("/admin/results/pdf") @PreAuthorize("@administrativeModuleAccess.any(authentication, 'DEVOIR_EN_LIGNE_RESULTATS_CONSULTER') and @administrativeModuleAccess.any(authentication, 'DEVOIR_EN_LIGNE_RESULTATS_EXPORTER')") @Transactional public ResponseEntity<byte[]> resultsPdf(@RequestParam(required=false) String level)throws java.io.IOException{return QuizPdf.results(results(level));}
}
