package com.ecole.gestion_scolaire.excellence;

import static com.ecole.gestion_scolaire.excellence.ExcellenceSupport.*;
import java.util.*;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/excellence/public")
public class ExcellencePublicController {
    private final ExcellenceSupport support;
    private final JdbcTemplate db;
    private final ExcellenceSurveyAccess access;
    public ExcellencePublicController(ExcellenceSupport support,ExcellenceSurveyAccess access) { this.support=support; this.db=support.db; this.access=access; }

    public record Rating(Long questionId,Integer score,String comment) {}
    public record ServiceRating(String serviceCode,Integer score,String comment) {}
    public record Survey(Long classId,String respondent,List<Rating> ratings,List<ServiceRating> services) {}
    public record VoteSearch(String code,String lastName,String firstName,String query) {}
    public record Vote(String code,String lastName,String firstName,UUID candidateId,boolean disclosureAccepted) {}
    public record SurveyCode(String code) {}

    @GetMapping("/status")
    @Transactional(readOnly=true)
    public Map<String,Object> status() {
        var ids=db.queryForList("SELECT id FROM excellence_campaign ORDER BY (state='DRAFT'),id DESC LIMIT 1",Long.class);
        if(ids.isEmpty())return Map.of("open",false,"published",false,"resultsAt",DEFAULT_RESULTS,"serverTime",Instant.now());
        return support.publicStatus(support.campaign(ids.get(0),""));
    }
    @PostMapping("/{id}/survey/access")
    @Transactional(readOnly=true)
    public ResponseEntity<Map<String,Object>> surveyAccess(@PathVariable long id,@RequestBody SurveyCode r,HttpServletRequest request) {
        valid(r!=null,"INVALID_REQUEST");
        var c=support.campaign(id,"");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(access.authorize(c,r.code(),request.getRemoteAddr()));
    }
    @GetMapping("/{id}/classes")
    @Transactional(readOnly=true)
    public ResponseEntity<List<Map<String,Object>>> classes(@PathVariable long id,
            @RequestHeader(value=ExcellenceSurveyAccess.TOKEN_HEADER,required=false) String token) {
        access.requireAccess(support.campaign(id,""),token);
        var rows=db.queryForList("SELECT class_id, class_name, cycle_code, cycle_name FROM excellence_class WHERE campaign_id=? ORDER BY CASE cycle_code WHEN 'PR' THEN 1 WHEN 'CO' THEN 2 ELSE 3 END,class_name,class_id",id);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(rows);
    }
    @GetMapping("/{id}/form/{classId}")
    @Transactional(readOnly=true)
    public ResponseEntity<Map<String,Object>> form(@PathVariable long id,@PathVariable long classId,
            @RequestHeader(value=ExcellenceSurveyAccess.TOKEN_HEADER,required=false) String token) {
        access.requireAccess(support.campaign(id,""),token);
        require(support.exists("SELECT EXISTS(SELECT 1 FROM excellence_class WHERE campaign_id=? AND class_id=?)",id,classId),HttpStatus.NOT_FOUND,"CLASS_NOT_FOUND");
        var questions=db.queryForList("SELECT id,subject_name,teacher_name FROM excellence_question WHERE campaign_id=? AND class_id=? ORDER BY subject_name,teacher_name,id",id,classId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("classId",classId,"questions",questions,"services",SERVICES,"minScore",1,"maxScore",10));
    }

    private static void score(Integer s) { valid(s==null||(s>=1&&s<=10),"INVALID_SCORE"); }
    @PostMapping("/{id}/responses")
    @Transactional
    public Map<String,Object> submit(@PathVariable long id,@RequestBody Survey r,
            @RequestHeader(value=ExcellenceSurveyAccess.TOKEN_HEADER,required=false) String token) {
        access.requireAccess(support.campaign(id,"FOR SHARE"),token);
        valid(r!=null&&r.classId()!=null&&r.respondent()!=null&&Set.of("PARENT","STUDENT").contains(r.respondent()),"INVALID_RESPONSE");
        var allowed=new HashSet<>(db.queryForList("SELECT id FROM excellence_question WHERE campaign_id=? AND class_id=?",Long.class,id,r.classId()));
        require(support.exists("SELECT EXISTS(SELECT 1 FROM excellence_class WHERE campaign_id=? AND class_id=?)",id,r.classId()),HttpStatus.NOT_FOUND,"CLASS_NOT_FOUND");
        List<Rating> ratings=r.ratings()==null?List.of():r.ratings();
        List<ServiceRating> services=r.services()==null?List.of():r.services();
        valid(ratings.size()<=allowed.size()&&ratings.size()<=200&&services.size()<=SERVICE_CODES.size(),"TOO_MANY_ANSWERS");
        Set<Long> seen=new HashSet<>();Set<String> seenServices=new HashSet<>();
        UUID response=UUID.randomUUID();
        db.update("INSERT INTO excellence_response(id,campaign_id,class_id,respondent) VALUES(?,?,?,?)",response,id,r.classId(),r.respondent());
        int answers=0;
        for(var item:ratings) {
            valid(item!=null&&allowed.contains(item.questionId())&&seen.add(item.questionId()),"INVALID_OR_DUPLICATE_QUESTION");
            score(item.score());String comment=clean(item.comment(),600,false);
            if(item.score()!=null){db.update("INSERT INTO excellence_rating(response_id,campaign_id,class_id,question_id,score) VALUES(?,?,?,?,?)",response,id,r.classId(),item.questionId(),item.score());answers++;}
            if(!comment.isEmpty()){db.update("INSERT INTO excellence_comment(id,campaign_id,class_id,question_id,body) VALUES(?,?,?,?,?)",UUID.randomUUID(),id,r.classId(),item.questionId(),comment);answers++;}
        }
        for(var item:services) {
            valid(item!=null&&item.serviceCode()!=null&&SERVICE_CODES.contains(item.serviceCode())&&seenServices.add(item.serviceCode()),"INVALID_OR_DUPLICATE_SERVICE");
            score(item.score());String comment=clean(item.comment(),600,false);
            if(item.score()!=null){db.update("INSERT INTO excellence_service_rating(response_id,service_code,score) VALUES(?,?,?)",response,item.serviceCode(),item.score());answers++;}
            if(!comment.isEmpty()){db.update("INSERT INTO excellence_comment(id,campaign_id,class_id,service_code,body) VALUES(?,?,?,?,?)",UUID.randomUUID(),id,r.classId(),item.serviceCode(),comment);answers++;}
        }
        valid(answers>0,"EMPTY_RESPONSE");
        return Map.of("accepted",true);
    }

    private Map<String,Object> credential(long id,String code,String lastName,String firstName,boolean lock) {
        // Credentials always in POST body, never query parameters or URLs.
        require(code!=null&&code.matches("[A-Za-z0-9_-]{24}"),HttpStatus.FORBIDDEN,"INVALID_VOTER");
        String key=nameKey(name(lastName),name(firstName));
        var rows=db.queryForList("SELECT teacher_id,cycle_code,used,revoked,name_key FROM excellence_voter WHERE campaign_id=? AND code_hash=?"+(lock?" FOR UPDATE":""),id,hash(code));
        require(rows.size()==1,HttpStatus.FORBIDDEN,"INVALID_VOTER");
        var voter=rows.get(0);
        require(key.equals(voter.get("name_key"))&&!Boolean.TRUE.equals(voter.get("revoked")),HttpStatus.FORBIDDEN,"INVALID_VOTER");
        require(!Boolean.TRUE.equals(voter.get("used")),HttpStatus.CONFLICT,"ALREADY_VOTED");
        require(support.exists("SELECT EXISTS(SELECT 1 FROM teacher WHERE id=? AND status='ACTIVE')",voter.get("teacher_id")),HttpStatus.FORBIDDEN,"INVALID_VOTER");
        return voter;
    }
    @PostMapping("/{id}/vote/search")
    @Transactional(readOnly=true)
    public ResponseEntity<List<Map<String,Object>>> search(@PathVariable long id,@RequestBody VoteSearch r) {
        open(support.campaign(id,""));
        valid(r!=null,"INVALID_REQUEST");
        var voter=credential(id,r.code(),r.lastName(),r.firstName(),false);
        var results=support.searchCandidates(id,Objects.toString(voter.get("cycle_code")),r.query());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(results);
    }
    @PostMapping("/{id}/vote")
    @Transactional
    public Map<String,Object> vote(@PathVariable long id,@RequestBody Vote r) {
        open(support.campaign(id,"FOR SHARE"));
        valid(r!=null&&r.candidateId()!=null,"INVALID_CANDIDATE");
        valid(r.disclosureAccepted(),"VOTE_DISCLOSURE_REQUIRED");
        var voter=credential(id,r.code(),r.lastName(),r.firstName(),true);
        support.castVote(id,((Number)voter.get("teacher_id")).longValue(),Objects.toString(voter.get("cycle_code")),r.candidateId(),"PUBLIC_CODE",r.disclosureAccepted());
        return Map.of("accepted",true);
    }
    @GetMapping("/{id}/results")
    @Transactional(readOnly=true)
    public ResponseEntity<Map<String,Object>> results(@PathVariable long id) {
        var c=support.campaign(id,"");
        var result=support.publicStatus(c);
        result.put("winners",c.isPublic()?db.queryForList("SELECT kind,cycle_code,display_name,detail,podium_position AS position FROM excellence_winner WHERE campaign_id=? ORDER BY kind,cycle_code,podium_position",id):List.of());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }
}
