package com.ecole.gestion_scolaire.excellence;

import static com.ecole.gestion_scolaire.excellence.ExcellenceSupport.*;
import java.util.*;
import org.springframework.http.*;
import java.io.IOException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/excellence/admin/campaigns/{id}")
@PreAuthorize("hasRole('ADMIN')")
public class ExcellenceResultsController {
    private final ExcellenceSupport support;
    private final JdbcTemplate db;
    public ExcellenceResultsController(ExcellenceSupport support) { this.support=support; this.db=support.db; }

    @GetMapping("/statistics")
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'EXCELLENCE_STATISTIQUES_CONSULTER')")
    public Map<String,Object> statistics(@PathVariable long id,@RequestParam(required=false) String cycleCode,
                                        @RequestParam(required=false) Long classId) {
        support.campaign(id,"");if(cycleCode!=null)cycle(cycleCode);
        // Typed nullable parameters (PostgreSQL requires type information for IS NULL).
        String filter=" WHERE ec.campaign_id=? AND (CAST(? AS varchar) IS NULL OR ec.cycle_code=?) AND (CAST(? AS bigint) IS NULL OR ec.class_id=?) ";
        Object[] args={id,cycleCode,cycleCode,classId,classId};
        var overview=db.queryForList("""
            SELECT count(r.id) AS responses,count(r.id) FILTER(WHERE r.respondent='PARENT') AS parents,
                   count(r.id) FILTER(WHERE r.respondent='STUDENT') AS students
            FROM excellence_class ec LEFT JOIN excellence_response r ON r.campaign_id=ec.campaign_id AND r.class_id=ec.class_id
            """+filter,args).get(0);
        var classes=db.queryForList("""
            SELECT ec.class_id,ec.class_name,ec.cycle_code,ec.cycle_name,count(r.id) AS responses,
                   count(r.id) FILTER(WHERE r.respondent='PARENT') AS parents,
                   count(r.id) FILTER(WHERE r.respondent='STUDENT') AS students
            FROM excellence_class ec LEFT JOIN excellence_response r ON r.campaign_id=ec.campaign_id AND r.class_id=ec.class_id
            """+filter+" GROUP BY ec.class_id,ec.class_name,ec.cycle_code,ec.cycle_name ORDER BY ec.cycle_code,ec.class_name",args);
        var subjects=db.queryForList("""
            SELECT ec.class_id,ec.class_name,ec.cycle_code,q.id AS question_id,q.subject_id,q.subject_name,
                   q.teacher_id,q.teacher_name,count(r.score) AS ratings,round(avg(r.score),2) AS average
            FROM excellence_class ec JOIN excellence_question q ON q.campaign_id=ec.campaign_id AND q.class_id=ec.class_id
            LEFT JOIN excellence_rating r ON r.question_id=q.id
            """+filter+" GROUP BY ec.class_id,ec.class_name,ec.cycle_code,q.id,q.subject_id,q.subject_name,q.teacher_id,q.teacher_name ORDER BY ec.cycle_code,ec.class_name,q.subject_name,q.teacher_name",args);
        var serviceScores=db.queryForList("""
            SELECT sr.service_code,count(sr.score) AS ratings,round(avg(sr.score),2) AS average
            FROM excellence_class ec JOIN excellence_response r ON r.campaign_id=ec.campaign_id AND r.class_id=ec.class_id
            JOIN excellence_service_rating sr ON sr.response_id=r.id
            """+filter+" GROUP BY sr.service_code ORDER BY sr.service_code",args);
        var distribution=db.queryForList("""
            SELECT r.score,count(*) AS ratings FROM excellence_class ec
            JOIN excellence_rating r ON r.campaign_id=ec.campaign_id AND r.class_id=ec.class_id
            """+filter+" GROUP BY r.score ORDER BY r.score",args);
        return Map.of("overview",overview,"classes",classes,"subjects",subjects,"services",serviceScores,
            "serviceDefinitions",SERVICES,"teachingDistribution",distribution,
            "teacherParticipation",ExcellenceParticipationController.overview(db,id,cycleCode,null));
    }

    private static final String TEACHER_RANKING = """
        WITH questions AS (
          SELECT q.id,q.teacher_id,q.teacher_name,ec.cycle_code FROM excellence_question q
          JOIN excellence_class ec ON ec.campaign_id=q.campaign_id AND ec.class_id=q.class_id
          WHERE q.campaign_id=? AND q.teacher_id IS NOT NULL AND ec.cycle_code IN ('PR','CO','LY')
        ), scopes AS (
          SELECT id,teacher_id,teacher_name,cycle_code FROM questions
          UNION ALL SELECT id,teacher_id,teacher_name,'ALL' FROM questions
        ), teachers AS (
          SELECT DISTINCT teacher_id,teacher_name,cycle_code FROM scopes
        ), per_response AS (
          SELECT s.teacher_id,s.cycle_code,r.response_id,avg(r.score) AS score
          FROM scopes s JOIN excellence_rating r ON r.question_id=s.id
          GROUP BY s.teacher_id,s.cycle_code,r.response_id
        ), stats AS (
          SELECT t.teacher_id,t.teacher_name,t.cycle_code,count(r.response_id) AS ratings,round(avg(r.score),2) AS average
          FROM teachers t LEFT JOIN per_response r ON r.teacher_id=t.teacher_id AND r.cycle_code=t.cycle_code
          GROUP BY t.teacher_id,t.teacher_name,t.cycle_code
        ), eligible AS (
          SELECT *,ratings>=? AS eligible FROM stats
        )
        SELECT *,CASE WHEN eligible THEN dense_rank() OVER(PARTITION BY cycle_code ORDER BY eligible DESC,average DESC NULLS LAST) END AS rank
        FROM eligible ORDER BY cycle_code,eligible DESC,average DESC NULLS LAST,teacher_name,teacher_id
        """;
    private List<Map<String,Object>> teacherRanking(Campaign c) { return db.queryForList(TEACHER_RANKING,c.id(),c.minRatings()); }
    @GetMapping("/teacher-ranking")
    @Transactional(readOnly=true)
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'EXCELLENCE_CLASSEMENT_CONSULTER', 'EXCELLENCE_RESULTATS_PUBLIER')")
    public List<Map<String,Object>> teacherRanking(@PathVariable long id) { return teacherRanking(support.campaign(id,"")); }

    private static final String VOTE_RANKING = """
        WITH totals AS (
          SELECT c.id AS candidate_id,c.last_name,c.first_name,c.cycle_code,c.class_name,c.stream,count(b.id) AS votes
          FROM excellence_candidate c LEFT JOIN excellence_ballot b ON b.campaign_id=c.campaign_id AND b.candidate_id=c.id
          WHERE c.campaign_id=? AND c.active AND NOT c.needs_review GROUP BY c.id
        )
        SELECT *,CASE WHEN votes>0 THEN dense_rank() OVER(PARTITION BY cycle_code ORDER BY votes DESC) END AS rank
        FROM totals ORDER BY cycle_code,votes DESC,last_name,first_name,class_name,candidate_id
        """;
    private List<Map<String,Object>> voteRanking(long id) { return db.queryForList(VOTE_RANKING,id); }
    @GetMapping("/vote-results")
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'EXCELLENCE_VOTES_CONSULTER', 'EXCELLENCE_RESULTATS_PUBLIER')")
    public Map<String,Object> voteResults(@PathVariable long id) {
        support.campaign(id,"");
        var participation=db.queryForList("""
            SELECT cycle_code,count(*) FILTER(WHERE code_hash IS NOT NULL AND NOT revoked) AS codes_issued,count(*) FILTER(WHERE used) AS votes_cast,
                   count(*) FILTER(WHERE code_hash IS NOT NULL AND revoked) AS revoked
            FROM excellence_voter WHERE campaign_id=? GROUP BY cycle_code ORDER BY cycle_code
            """,id);
        return Map.of("participation",participation,"ranking",voteRanking(id),
            "teacherParticipation",ExcellenceParticipationController.overview(db,id,null,null));
    }
    @GetMapping("/comments")
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'EXCELLENCE_COMMENTAIRES_CONSULTER')")
    public Map<String,Object> comments(@PathVariable long id,@RequestParam(required=false) String cycleCode,
            @RequestParam(required=false) Long classId,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="15") int size,
            @RequestParam(required=false) Long teacherId,@RequestParam(required=false) Long subjectId,
            @RequestParam(required=false) String category,@RequestParam(required=false) String search) {
        Campaign c=support.campaign(id,"");
        valid(page>=0&&page<=100000&&size>=1&&size<=100,"INVALID_PAGE");
        var query=commentQuery(id,c.minRatings(),cycleCode,classId,teacherId,subjectId,category,search);
        String from=query.from();var args=query.args();
        Long total=db.queryForObject("SELECT count(*) "+from,Long.class,args.toArray());
        var categories=db.queryForList("""
          SELECT coalesce(m.service_code,'TEACHING') AS category,count(*) AS comments
          """+from+" GROUP BY coalesce(m.service_code,'TEACHING') ORDER BY category",args.toArray());
        var paging=new ArrayList<>(args);paging.add(size);paging.add((long)page*size);
        var rows=db.queryForList(COMMENT_SELECT+from+" ORDER BY m.id LIMIT ? OFFSET ?",paging.toArray());
        return Map.of("content",rows,"totalElements",total==null?0L:total,"page",page,"size",size,
            "byCategory",categories,"minimumResponses",c.minRatings());
    }

    private record CommentQuery(String from,ArrayList<Object> args) {}
    private static final String COMMENT_SELECT="""
          SELECT m.id,m.body,m.service_code,m.question_id,ec.class_id,ec.class_name,ec.cycle_code,
             q.subject_id,q.subject_name,q.teacher_id,q.teacher_name,coalesce(m.service_code,'TEACHING') AS category
          """;
    private CommentQuery commentQuery(long id,int minimum,String cycleCode,Long classId,Long teacherId,Long subjectId,String category,String search) {
        // Comments intentionally have no response_id. Never infer a respondent or a score from a comment.
        var f=new ExcellenceSurveyFilters(cycleCode,classId,teacherId,subjectId,category,null);
        String keyword=clean(search,120,false);
        var args=new ArrayList<Object>(List.of(id));
        String from="""
            FROM excellence_comment m JOIN excellence_class ec ON ec.campaign_id=m.campaign_id AND ec.class_id=m.class_id
            LEFT JOIN excellence_question q ON q.id=m.question_id AND q.campaign_id=m.campaign_id AND q.class_id=m.class_id
            WHERE m.campaign_id=?
            """+f.classWhere(args)+f.questionWhere(args)+f.categoryWhere(args)+"""
              AND (SELECT count(*) FROM excellence_response r WHERE r.campaign_id=m.campaign_id AND r.class_id=m.class_id)>=?
            """;
        args.add(minimum);
        // Literal substring, not SQL wildcard interpretation. The value is always bound.
        if(!keyword.isBlank()){from+=" AND position(lower(?) in lower(m.body))>0";args.add(keyword);}
        return new CommentQuery(from,args);
    }

    /** Administrative export only, same anonymous and minimum-response predicate as the page. */
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'EXCELLENCE_COMMENTAIRES_CONSULTER') and @administrativeModuleAccess.any(authentication, 'EXCELLENCE_ENQUETE_EXPORTER')")
    public List<Map<String,Object>> allCommentsForExport(long id,String cycleCode,Long classId,Long teacherId,Long subjectId,String category,String search){
        Campaign c=support.campaign(id,"");
        var query=commentQuery(id,c.minRatings(),cycleCode,classId,teacherId,subjectId,category,search);
        return db.queryForList(COMMENT_SELECT+query.from()+" ORDER BY m.id",query.args().toArray());
    }

    /** Source-level compatibility with older internal callers. */
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'EXCELLENCE_COMMENTAIRES_CONSULTER')")
    public Map<String,Object> comments(long id,String cycleCode,Long classId,int page,int size){
        return comments(id,cycleCode,classId,page,size,null,null,null,null);
    }

    public record Selection(String kind,String cycleCode,Long teacherId,UUID candidateId,boolean authorized,Integer position) {
        int place(){return position==null?1:position;}
    }
    private record Winner(String kind,String cycle,String name,String detail,int position) {}
    @GetMapping("/winners")
    @Transactional(readOnly=true)
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'EXCELLENCE_RESULTATS_PUBLIER', 'EXCELLENCE_DIPLOMES_CONSULTER', 'EXCELLENCE_DIPLOMES_EXPORTER')")
    public List<Map<String,Object>> winners(@PathVariable long id) {
        support.campaign(id,"");return db.queryForList("SELECT kind,cycle_code,display_name,detail,podium_position AS position FROM excellence_winner WHERE campaign_id=? ORDER BY kind,cycle_code,podium_position",id);
    }
    @GetMapping("/certificate")
    @Transactional(readOnly=true)
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'EXCELLENCE_DIPLOMES_EXPORTER')")
    public ResponseEntity<byte[]> certificate(@PathVariable long id,@RequestParam String kind,@RequestParam String cycleCode,
                                                @RequestParam(defaultValue="ar") String language,
                                                @RequestParam(defaultValue="1") int position) throws IOException {
        Campaign c=support.campaign(id,"");
        valid(Set.of("TEACHER","STUDENT").contains(kind)&&(CYCLES.contains(cycleCode)||"ALL".equals(cycleCode))
                  &&Set.of("ar","fr").contains(language)&&position>=1&&position<=3,"INVALID_CERTIFICATE");
        var rows=db.queryForList("SELECT display_name,detail FROM excellence_winner WHERE campaign_id=? AND kind=? AND cycle_code=? AND podium_position=?",id,kind,cycleCode,position);
        require(rows.size()==1,HttpStatus.NOT_FOUND,"WINNER_NOT_FOUND");
        var winner=rows.get(0);
        String year=db.queryForObject("SELECT label FROM school_year WHERE id=?",String.class,c.schoolYearId());
        byte[] pdf=ExcellenceCertificatePdf.create(Objects.toString(winner.get("display_name")),Objects.toString(winner.get("detail"),""),cycleCode,kind,c.term(),year,"ar".equals(language),position);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\"distinction-"+kind.toLowerCase(Locale.ROOT)+"-"+cycleCode+"-"+position+".pdf\"").body(pdf);
    }
    // Admin validates after closure. Validating early schedules automatic visibility at results_at.
    // Once validated, the list is immutable and the public endpoint reveals only the authorized winners.
    @PostMapping("/publish")
    @Transactional
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'EXCELLENCE_RESULTATS_PUBLIER')")
    public Map<String,Object> publish(@PathVariable long id,@RequestBody List<Selection> selections) {
        Campaign c=support.campaign(id,"FOR UPDATE");ended(c);
        valid(selections!=null&&!selections.isEmpty()&&selections.size()<=21,"INVALID_WINNERS");
        var teachers=teacherRanking(c);var students=voteRanking(id);
        Map<String,List<Selection>> groups=new LinkedHashMap<>();
        for(Selection s:selections) {
            valid(s!=null&&s.kind()!=null&&s.cycleCode()!=null&&s.authorized()&&s.place()>=1&&s.place()<=3,
                "CONSENT_OR_SELECTION_REQUIRED");
            if("TEACHER".equals(s.kind()))
                valid(("ALL".equals(s.cycleCode())||CYCLES.contains(s.cycleCode()))&&s.teacherId()!=null&&s.candidateId()==null,"INVALID_TEACHER_WINNER");
            else if("STUDENT".equals(s.kind()))
                valid(CYCLES.contains(s.cycleCode())&&s.candidateId()!=null&&s.teacherId()==null,"INVALID_STUDENT_WINNER");
            else throw error(HttpStatus.BAD_REQUEST,"INVALID_WINNER_KIND");
            groups.computeIfAbsent(s.kind()+":"+s.cycleCode(),k->new ArrayList<>()).add(s);
        }
        List<Winner> winners=new ArrayList<>();
        for(var group:groups.values()) {
            group.sort(Comparator.comparingInt(Selection::place));
            Set<Object> chosen=new HashSet<>();
            int expected=1;
            for(var s:group) {
                valid(s.place()==expected++,"PODIUM_POSITIONS_MUST_BE_CONTIGUOUS");
                if("TEACHER".equals(s.kind())) {
                    var row=ExcellencePodium.select(teachers,s.cycleCode(),"teacher_id",s.teacherId(),chosen);
                    winners.add(new Winner(s.kind(),s.cycleCode(),Objects.toString(row.get("teacher_name")),"",s.place()));
                } else {
                    var row=ExcellencePodium.select(students,s.cycleCode(),"candidate_id",s.candidateId(),chosen);
                    winners.add(new Winner(s.kind(),s.cycleCode(),row.get("last_name")+" "+row.get("first_name"),Objects.toString(row.get("class_name"),""),s.place()));
                }
            }
        }
        for(Winner w:winners)db.update("INSERT INTO excellence_winner(campaign_id,kind,cycle_code,display_name,detail,podium_position) VALUES(?,?,?,?,?,?)",id,w.kind(),w.cycle(),w.name(),w.detail(),w.position());
        db.update("UPDATE excellence_campaign SET state='PUBLISHED',published_at=now() WHERE id=?",id);
        return support.publicStatus(support.campaign(id,""));
    }
}
