package com.ecole.gestion_scolaire.excellence;

import static com.ecole.gestion_scolaire.excellence.ExcellenceSupport.*;
import java.time.*;
import java.util.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/excellence/admin")
@PreAuthorize("hasRole('ADMIN')")
public class ExcellenceAdminController {
    private final ExcellenceSupport support;
    private final JdbcTemplate db;
    public ExcellenceAdminController(ExcellenceSupport support) { this.support=support; this.db=support.db; }

    public record Configuration(Long schoolYearId,String titleFr,String titleAr,Integer term,OffsetDateTime opensAt,
                                OffsetDateTime closesAt,OffsetDateTime resultsAt,Integer minRatings) {}
    public record RosterImport(String cycleCode,String content) {}
    public record CandidateDecision(UUID candidateId,boolean active) {}
    public record CodeRequest(Long teacherId,String cycleCode,boolean replaceExisting) {}

    @GetMapping("/campaigns")
    @Transactional(readOnly=true)
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'EXCELLENCE_CAMPAGNES_CONSULTER', 'EXCELLENCE_CAMPAGNES_GERER', 'EXCELLENCE_STATISTIQUES_CONSULTER', 'EXCELLENCE_COMMENTAIRES_CONSULTER', 'EXCELLENCE_CLASSEMENT_CONSULTER', 'EXCELLENCE_CANDIDATS_CONSULTER', 'EXCELLENCE_CANDIDATS_GERER', 'EXCELLENCE_CODES_VOTE_CONSULTER', 'EXCELLENCE_CODES_VOTE_GERER', 'EXCELLENCE_CODE_ENQUETE_CONSULTER', 'EXCELLENCE_CODE_ENQUETE_GERER', 'EXCELLENCE_PARTICIPATION_CONSULTER', 'EXCELLENCE_VOTES_CONSULTER', 'EXCELLENCE_RESULTATS_PUBLIER', 'EXCELLENCE_DIPLOMES_CONSULTER', 'EXCELLENCE_DIPLOMES_EXPORTER')")
    public List<Map<String,Object>> campaigns() {
        return db.queryForList("SELECT c.*,sy.label AS school_year FROM excellence_campaign c JOIN school_year sy ON sy.id=c.school_year_id ORDER BY c.id DESC");
    }
    private record Settings(String fr,String ar,int term,OffsetDateTime opens,OffsetDateTime closes,OffsetDateTime results,int minimum) {}
    private static Settings settings(Configuration r,Campaign existing) {
        valid(r!=null,"INVALID_CONFIGURATION");
        var opens=r.opensAt()!=null?r.opensAt():existing!=null?existing.opensAt():OffsetDateTime.now(ALGIERS);
        var results=r.resultsAt()!=null?r.resultsAt():existing!=null?existing.resultsAt():DEFAULT_RESULTS;
        var closes=r.closesAt()!=null?r.closesAt():existing!=null?existing.closesAt():results;
        int term=r.term()!=null?r.term():existing!=null?existing.term():1;
        int min=r.minRatings()!=null?r.minRatings():existing!=null?existing.minRatings():5;
        valid(opens.isBefore(closes)&&!closes.isAfter(results)&&closes.toInstant().isAfter(Instant.now())&&term>=1&&term<=3&&min>=5&&min<=100,"INVALID_DATES_OR_THRESHOLD");
        return new Settings(clean(r.titleFr()!=null?r.titleFr():existing!=null?existing.titleFr():"Les distinctions de l’excellence",180,true),
            clean(r.titleAr()!=null?r.titleAr():existing!=null?existing.titleAr():"وسام التميز",180,true),term,opens,closes,results,min);
    }
    @PostMapping("/campaigns")
    @Transactional
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'EXCELLENCE_CAMPAGNES_GERER')")
    public Campaign create(@RequestBody Configuration r) {
        Settings s=settings(r,null);
        valid(r.schoolYearId()!=null&&support.exists("SELECT EXISTS(SELECT 1 FROM school_year WHERE id=?)",r.schoolYearId()),"INVALID_SCHOOL_YEAR");
        Long id=db.queryForObject("""
            INSERT INTO excellence_campaign(school_year_id,title_fr,title_ar,term,opens_at,closes_at,results_at,min_ratings)
            VALUES(?,?,?,?,?,?,?,?) RETURNING id
            """,Long.class,r.schoolYearId(),s.fr(),s.ar(),s.term(),s.opens(),s.closes(),s.results(),s.minimum());
        Campaign c=support.campaign(id,"FOR UPDATE");snapshot(c);return c;
    }
    @PutMapping("/campaigns/{id}")
    @Transactional
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'EXCELLENCE_CAMPAGNES_GERER')")
    public Campaign update(@PathVariable long id,@RequestBody Configuration r) {
        Campaign c=support.campaign(id,"FOR UPDATE");draft(c);
        Settings s=settings(r,c);
        valid(r.schoolYearId()==null||r.schoolYearId()==c.schoolYearId(),"SCHOOL_YEAR_IMMUTABLE");
        db.update("UPDATE excellence_campaign SET title_fr=?,title_ar=?,term=?,opens_at=?,closes_at=?,results_at=?,min_ratings=? WHERE id=?",s.fr(),s.ar(),s.term(),s.opens(),s.closes(),s.results(),s.minimum(),id);
        return support.campaign(id,"");
    }
    // Freeze class/subject/teacher labels in the new module. No dependency on student enrolments.
    private void snapshot(Campaign c) {
        db.update("DELETE FROM excellence_question WHERE campaign_id=?",c.id());
        db.update("DELETE FROM excellence_class WHERE campaign_id=?",c.id());
        db.update("""
            INSERT INTO excellence_class(campaign_id,class_id,class_name,cycle_code,cycle_name)
            SELECT ?,cg.id,cg.name,cy.code,cy.name FROM class_group cg
            JOIN level l ON l.id=cg.level_id JOIN cycle cy ON cy.id=l.cycle_id
            WHERE cg.school_year_id=? AND cg.status='ACTIVE' AND l.active AND cy.active
            """,c.id(),c.schoolYearId());
        // One question per class/subject/teacher, even if duplicate active assignments exist.
        db.update("""
            INSERT INTO excellence_question(campaign_id,class_id,subject_id,subject_name,teacher_id,teacher_name)
            SELECT DISTINCT ec.campaign_id,ec.class_id,s.id,s.name,t.id,concat_ws(' ',p.last_name,p.first_name)
            FROM excellence_class ec JOIN teaching_assignment ta ON ta.class_group_id=ec.class_id
            JOIN subject s ON s.id=ta.subject_id JOIN teacher t ON t.id=ta.teacher_id
            JOIN employee e ON e.id=t.employee_id JOIN person p ON p.id=e.person_id
            WHERE ec.campaign_id=? AND ta.school_year_id=? AND ta.status='ACTIVE' AND t.status='ACTIVE'
              AND ta.start_date<=? AND (ta.end_date IS NULL OR ta.end_date>=?)
            """,c.id(),c.schoolYearId(),c.opensAt().atZoneSameInstant(ALGIERS).toLocalDate(),c.opensAt().atZoneSameInstant(ALGIERS).toLocalDate());
        // Curriculum subjects without any teacher assignment are still rated, but excluded from teacher rankings.
        db.update("""
            INSERT INTO excellence_question(campaign_id,class_id,subject_id,subject_name)
            SELECT DISTINCT ec.campaign_id,ec.class_id,s.id,s.name
            FROM excellence_class ec JOIN class_group cg ON cg.id=ec.class_id
            JOIN level_subject ls ON ls.level_id=cg.level_id AND ls.school_year_id=cg.school_year_id
            JOIN subject s ON s.id=ls.subject_id
            WHERE ec.campaign_id=? AND ls.active AND s.active AND NOT EXISTS(
                SELECT 1 FROM excellence_question q WHERE q.campaign_id=ec.campaign_id AND q.class_id=ec.class_id AND q.subject_id=s.id)
            """,c.id());
    }
    @PostMapping("/campaigns/{id}/refresh-classes")
    @Transactional
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'EXCELLENCE_CAMPAGNES_GERER')")
    public Map<String,Object> refresh(@PathVariable long id) {
        Campaign c=support.campaign(id,"FOR UPDATE");draft(c);
        snapshot(c);
        return Map.of("classes",db.queryForObject("SELECT count(*) FROM excellence_class WHERE campaign_id=?",Long.class,id),
                      "questions",db.queryForObject("SELECT count(*) FROM excellence_question WHERE campaign_id=?",Long.class,id));
    }
    @GetMapping("/campaigns/{id}/classes")
    @Transactional(readOnly=true)
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'EXCELLENCE_CAMPAGNES_CONSULTER', 'EXCELLENCE_CAMPAGNES_GERER')")
    public List<Map<String,Object>> classes(@PathVariable long id) {
        support.campaign(id,"");
        return db.queryForList("""
            SELECT ec.*,count(q.id) AS questions,count(q.teacher_id) AS assigned_questions
            FROM excellence_class ec LEFT JOIN excellence_question q ON q.campaign_id=ec.campaign_id AND q.class_id=ec.class_id
            WHERE ec.campaign_id=? GROUP BY ec.campaign_id,ec.class_id ORDER BY ec.cycle_code,ec.class_name
            """,id);
    }
    @GetMapping("/campaigns/{id}/classes/{classId}/questions")
    @Transactional(readOnly=true)
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'EXCELLENCE_CAMPAGNES_CONSULTER', 'EXCELLENCE_CAMPAGNES_GERER')")
    public List<Map<String,Object>> classQuestions(@PathVariable long id,@PathVariable long classId) {
        support.campaign(id,"");
        require(support.exists("SELECT EXISTS(SELECT 1 FROM excellence_class WHERE campaign_id=? AND class_id=?)",id,classId),HttpStatus.NOT_FOUND,"CLASS_NOT_FOUND");
        return db.queryForList("SELECT id,subject_id,subject_name,teacher_id,teacher_name FROM excellence_question WHERE campaign_id=? AND class_id=? ORDER BY subject_name,teacher_name,id",id,classId);
    }
    @PostMapping("/campaigns/{id}/open")
    @Transactional
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'EXCELLENCE_CAMPAGNES_GERER')")
    public Campaign openCampaign(@PathVariable long id) {
        Campaign c=support.campaign(id,"FOR UPDATE");draft(c);
        require(Instant.now().isBefore(c.closesAt().toInstant()),HttpStatus.CONFLICT,"CAMPAIGN_EXPIRED");
        require(support.exists("SELECT EXISTS(SELECT 1 FROM excellence_class WHERE campaign_id=?)",id),HttpStatus.CONFLICT,"NO_CLASSES");
        require(support.exists("SELECT EXISTS(SELECT 1 FROM excellence_survey_access WHERE campaign_id=?)",id),HttpStatus.CONFLICT,"SURVEY_CODE_NOT_CONFIGURED");
        require(!support.exists("SELECT EXISTS(SELECT 1 FROM excellence_candidate WHERE campaign_id=? AND needs_review)",id),HttpStatus.CONFLICT,"ROSTER_REVIEW_REQUIRED");
        db.update("UPDATE excellence_campaign SET state='OPEN' WHERE id=?",id);
        return support.campaign(id,"");
    }
    @PostMapping("/campaigns/{id}/close")
    @Transactional
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'EXCELLENCE_CAMPAGNES_GERER')")
    public Campaign closeCampaign(@PathVariable long id) {
        Campaign c=support.campaign(id,"FOR UPDATE");
        require("OPEN".equals(c.state()),HttpStatus.CONFLICT,"CAMPAIGN_NOT_OPEN");
        db.update("UPDATE excellence_campaign SET state='CLOSED' WHERE id=?",id);
        return support.campaign(id,"");
    }

    // TXT / UTF-8 TSV files from the digitization system; input is never logged or committed to source control.
    @PostMapping("/campaigns/{id}/candidates/import")
    @Transactional
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'EXCELLENCE_CANDIDATS_GERER')")
    public Map<String,Object> importRoster(@PathVariable long id,@RequestBody RosterImport r) {
        draft(support.campaign(id,"FOR UPDATE"));
        valid(r!=null,"INVALID_ROSTER");String cycle=cycle(r.cycleCode());
        valid(r.content()!=null&&r.content().length()<=500_000,"INVALID_ROSTER_SIZE");
        String[] lines=r.content().replace("\uFEFF","").split("\\R",-1);
        valid(lines.length<=5001,"ROSTER_TOO_LARGE");
        int inserted=0,skipped=0;
        Set<String> importedKeys=new HashSet<>();
        for(int i=0;i<lines.length;i++) {
            if(lines[i].isBlank())continue;
            String[] p=lines[i].split("\\t",-1);
            if(i==0&&p.length==4&&(p[0].strip().equals("اللقب")||p[0].strip().equalsIgnoreCase("Nom")))continue;
            valid(p.length==4,"INVALID_ROSTER_COLUMNS_LINE_"+(i+1));
            String last=name(p[0]),first=name(p[1]),className=clean(p[2],150,true),stream=clean(p[3],150,false);
            String key=nameKey(last,first),search=key(last+" "+first)+" "+key(first+" "+last);
            // Do not silently drop same-name pupils across distinct classes.
            int n=db.update("""
                INSERT INTO excellence_candidate(id,campaign_id,cycle_code,last_name,first_name,class_name,stream,name_key,search_key)
                VALUES(?,?,?,?,?,?,?,?,?) ON CONFLICT(campaign_id,cycle_code,name_key,class_name,stream) DO NOTHING
                """,UUID.randomUUID(),id,cycle,last,first,className,stream,key,search.length()>350?search.substring(0,350):search);
            inserted+=n;skipped+=1-n;if(n>0)importedKeys.add(key);
        }
        // Including cross-cycle homonyms. All affected entries must be explicitly reviewed by ADMIN.
        for(String key:importedKeys) {
            db.update("""
                UPDATE excellence_candidate SET needs_review=true,active=false WHERE campaign_id=? AND name_key=?
                AND (SELECT count(*) FROM excellence_candidate WHERE campaign_id=? AND name_key=?)>1
                """,id,key,id,key);
        }
        Long pending=db.queryForObject("SELECT count(*) FROM excellence_candidate WHERE campaign_id=? AND needs_review",Long.class,id);
        return Map.of("inserted",inserted,"skipped",skipped,"pendingReview",pending);
    }
    @GetMapping("/campaigns/{id}/candidates")
    @Transactional(readOnly=true)
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'EXCELLENCE_CANDIDATS_CONSULTER', 'EXCELLENCE_CANDIDATS_GERER')")
    public Map<String,Object> candidates(@PathVariable long id,@RequestParam(required=false) String cycleCode,
        @RequestParam(required=false) String query,@RequestParam(defaultValue="false") boolean reviewOnly,
        @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="15") int size) {
        support.campaign(id,"");valid(page>=0&&page<=100000&&size>=1&&size<=100,"INVALID_PAGE");
        String sql=" FROM excellence_candidate WHERE campaign_id=?";List<Object> args=new ArrayList<>();args.add(id);
        if(cycleCode!=null){sql+=" AND cycle_code=?";args.add(cycle(cycleCode));}
        if(reviewOnly)sql+=" AND needs_review";
        if(query!=null&&!query.isBlank()){sql+=" AND position(? in search_key)>0";args.add(key(clean(query,120,true)));}
        Long total=db.queryForObject("SELECT count(*)"+sql,Long.class,args.toArray());
        args.add(size);args.add((long)page*size);
        var rows=db.queryForList("SELECT id,cycle_code,last_name,first_name,class_name,stream,active,needs_review"+sql+" ORDER BY name_key,class_name,id LIMIT ? OFFSET ?",args.toArray());
        return Map.of("content",rows,"totalElements",total,"page",page,"size",size);
    }
    @PostMapping("/campaigns/{id}/candidates/review")
    @Transactional
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'EXCELLENCE_CANDIDATS_GERER')")
    public Map<String,Object> review(@PathVariable long id,@RequestBody List<CandidateDecision> decisions) {
        draft(support.campaign(id,"FOR UPDATE"));valid(decisions!=null&&!decisions.isEmpty()&&decisions.size()<=500,"INVALID_REVIEW");
        Set<UUID> seen=new HashSet<>();
        for(var d:decisions) {
            valid(d!=null&&d.candidateId()!=null&&seen.add(d.candidateId()),"INVALID_CANDIDATE");
            require(db.update("UPDATE excellence_candidate SET active=?,needs_review=false WHERE campaign_id=? AND id=?",d.active(),id,d.candidateId())==1,HttpStatus.NOT_FOUND,"CANDIDATE_NOT_FOUND");
        }
        return Map.of("updated",seen.size());
    }

    @GetMapping("/campaigns/{id}/teachers")
    @Transactional(readOnly=true)
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'EXCELLENCE_CODES_VOTE_CONSULTER', 'EXCELLENCE_CODES_VOTE_GERER')")
    public List<Map<String,Object>> teachers(@PathVariable long id) {
        support.campaign(id,"");
        return db.queryForList("""
            SELECT DISTINCT t.id AS teacher_id,p.last_name,p.first_name,e.employee_number,ec.cycle_code,
                   v.used,v.revoked,v.cycle_code AS voting_cycle,(v.code_hash IS NOT NULL) AS code_issued,v.vote_source
            FROM excellence_question q JOIN excellence_class ec ON ec.campaign_id=q.campaign_id AND ec.class_id=q.class_id
            JOIN teacher t ON t.id=q.teacher_id JOIN employee e ON e.id=t.employee_id JOIN person p ON p.id=e.person_id
            LEFT JOIN excellence_voter v ON v.campaign_id=q.campaign_id AND v.teacher_id=t.id
            WHERE q.campaign_id=? AND t.status='ACTIVE' ORDER BY p.last_name,p.first_name,ec.cycle_code
            """,id);
    }
    @GetMapping("/campaigns/{id}/voters")
    @Transactional(readOnly=true)
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'EXCELLENCE_CODES_VOTE_CONSULTER', 'EXCELLENCE_CODES_VOTE_GERER')")
    public List<Map<String,Object>> voters(@PathVariable long id) {
        support.campaign(id,"");
        return db.queryForList("SELECT teacher_id,last_name,first_name,cycle_code,used,revoked,(code_hash IS NOT NULL) AS code_issued,vote_source FROM excellence_voter WHERE campaign_id=? ORDER BY last_name,first_name",id);
    }
    @PostMapping("/campaigns/{id}/codes")
    @Transactional
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'EXCELLENCE_CODES_VOTE_GERER')")
    public ResponseEntity<List<Map<String,Object>>> codes(@PathVariable long id,@RequestBody List<CodeRequest> requests) {
        Campaign c=support.campaign(id,"FOR UPDATE");
        require(("DRAFT".equals(c.state())||"OPEN".equals(c.state()))&&Instant.now().isBefore(c.closesAt().toInstant()),HttpStatus.CONFLICT,"CAMPAIGN_CLOSED");
        valid(requests!=null&&!requests.isEmpty()&&requests.size()<=100,"INVALID_CODE_REQUEST");
        Set<Long> seen=new HashSet<>();List<Map<String,Object>> result=new ArrayList<>();
        for(var req:requests) {
            valid(req!=null&&req.teacherId()!=null&&seen.add(req.teacherId()),"INVALID_TEACHER");
            String cycle=cycle(req.cycleCode());
            require(support.exists("SELECT EXISTS(SELECT 1 FROM excellence_candidate WHERE campaign_id=? AND cycle_code=? AND active AND NOT needs_review)",id,cycle),HttpStatus.CONFLICT,"NO_ELIGIBLE_CANDIDATES_FOR_CYCLE");
            var teachers=db.queryForList("""
                SELECT p.last_name,p.first_name FROM teacher t JOIN employee e ON e.id=t.employee_id JOIN person p ON p.id=e.person_id
                WHERE t.id=? AND t.status='ACTIVE' AND EXISTS(
                 SELECT 1 FROM excellence_question q JOIN excellence_class ec ON ec.campaign_id=q.campaign_id AND ec.class_id=q.class_id
                 WHERE q.campaign_id=? AND q.teacher_id=t.id AND ec.cycle_code=?)
                """,req.teacherId(),id,cycle);
            require(teachers.size()==1,HttpStatus.BAD_REQUEST,"TEACHER_NOT_ELIGIBLE_FOR_CYCLE");
            var t=teachers.get(0);
            String last=name(Objects.toString(t.get("last_name"),"")),first=name(Objects.toString(t.get("first_name"),""));
            var old=db.queryForList("SELECT used FROM excellence_voter WHERE campaign_id=? AND teacher_id=?",id,req.teacherId());
            if(!old.isEmpty()) require(req.replaceExisting()&&!Boolean.TRUE.equals(old.get(0).get("used")),HttpStatus.CONFLICT,"CODE_EXISTS_OR_ALREADY_VOTED");
            String raw=code();
            int n=db.update("""
                INSERT INTO excellence_voter(campaign_id,teacher_id,last_name,first_name,name_key,cycle_code,code_hash)
                VALUES(?,?,?,?,?,?,?) ON CONFLICT(campaign_id,teacher_id) DO UPDATE SET last_name=excluded.last_name,
                first_name=excluded.first_name,name_key=excluded.name_key,cycle_code=excluded.cycle_code,
                code_hash=excluded.code_hash,revoked=false WHERE NOT excellence_voter.used
                """,id,req.teacherId(),last,first,nameKey(last,first),cycle,hash(raw));
            require(n==1,HttpStatus.CONFLICT,"ALREADY_VOTED");
            result.add(Map.of("teacherId",req.teacherId(),"lastName",last,"firstName",first,"cycleCode",cycle,"code",raw));
        }
        // Codes are returned once: send them individually and privately to teachers.
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }
    @PostMapping("/campaigns/{id}/voters/{teacherId}/revoke")
    @Transactional
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'EXCELLENCE_CODES_VOTE_GERER')")
    public void revoke(@PathVariable long id,@PathVariable long teacherId) {
        Campaign c=support.campaign(id,"FOR UPDATE");
        require(("DRAFT".equals(c.state())||"OPEN".equals(c.state()))&&Instant.now().isBefore(c.closesAt().toInstant()),HttpStatus.CONFLICT,"CAMPAIGN_CLOSED");
        require(db.update("UPDATE excellence_voter SET revoked=true WHERE campaign_id=? AND teacher_id=? AND NOT used AND code_hash IS NOT NULL",id,teacherId)==1,HttpStatus.CONFLICT,"VOTER_NOT_FOUND_OR_USED");
    }
}
