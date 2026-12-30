package com.ecole.gestion_scolaire.excellence;

import static com.ecole.gestion_scolaire.excellence.ExcellenceSupport.*;
import java.util.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.web.bind.annotation.*;

/**
 * Read-only administrative statistics, independent of the existing podium and vote APIs.
 * Raw response identifiers and individual scores never leave the database.
 */
@RestController
@RequestMapping("/api/excellence/admin/campaigns/{id}/survey-analysis")
@PreAuthorize("hasRole('ADMIN')")
public class ExcellenceSurveyAnalyticsController {
    private final ExcellenceSupport support;
    private final JdbcTemplate db;
    public ExcellenceSurveyAnalyticsController(ExcellenceSupport support){this.support=support;this.db=support.db;}

    private record Query(String sql,List<Object> args){}
    // Use campaign snapshots, not the current teaching assignments (which may have changed).
    private static Query scope(long campaign,ExcellenceSurveyFilters f){
        var args=new ArrayList<Object>();args.add(campaign);
        String sql="""
            WITH scoped_classes AS (
              SELECT ec.campaign_id,ec.class_id,ec.class_name,ec.cycle_code,ec.cycle_name
              FROM excellence_class ec WHERE ec.campaign_id=?
            """+f.classWhere(args)+"""
            ), scoped_responses AS (
              SELECT r.id AS response_id,r.campaign_id,r.class_id,r.respondent
              FROM excellence_response r JOIN scoped_classes ec ON ec.campaign_id=r.campaign_id AND ec.class_id=r.class_id
              WHERE TRUE
            """;
        if(f.respondent()!=null){sql+=" AND r.respondent=?";args.add(f.respondent());}
        return new Query(sql+")",args);
    }
    private static Query ratingScope(long id,ExcellenceSurveyFilters f){
        Query scope=scope(id,f);var args=new ArrayList<>(scope.args());
        List<String> branches=new ArrayList<>();
        if(f.teaching()){
            branches.add("""
              SELECT r.response_id,r.respondent,ec.class_id,ec.class_name,ec.cycle_code,ec.cycle_name,
                q.teacher_id,q.teacher_name,q.subject_id,q.subject_name,CAST(NULL AS varchar) AS service_code,
                CAST('TEACHING' AS varchar) AS category,er.score
              FROM scoped_responses r JOIN scoped_classes ec ON ec.campaign_id=r.campaign_id AND ec.class_id=r.class_id
              JOIN excellence_rating er ON er.response_id=r.response_id AND er.campaign_id=r.campaign_id AND er.class_id=r.class_id
              JOIN excellence_question q ON q.id=er.question_id AND q.campaign_id=er.campaign_id AND q.class_id=er.class_id
              WHERE TRUE
              """+f.questionWhere(args));
        }
        if(f.services()){
            String service= """
              SELECT r.response_id,r.respondent,ec.class_id,ec.class_name,ec.cycle_code,ec.cycle_name,
                CAST(NULL AS bigint) AS teacher_id,CAST(NULL AS text) AS teacher_name,
                CAST(NULL AS bigint) AS subject_id,CAST(NULL AS varchar) AS subject_name,sr.service_code,
                CAST('SERVICES' AS varchar) AS category,sr.score
              FROM scoped_responses r JOIN scoped_classes ec ON ec.campaign_id=r.campaign_id AND ec.class_id=r.class_id
              JOIN excellence_service_rating sr ON sr.response_id=r.response_id
              WHERE TRUE
              """;
            if(SERVICE_CODES.contains(f.category())){service+=" AND sr.service_code=?";args.add(f.category());}
            branches.add(service);
        }
        return new Query(scope.sql()+", rating_rows AS ("+String.join(" UNION ALL ",branches)+") ",args);
    }
    /*
     * Expand each selected rating into aggregate scopes then give every anonymous response
     * the same weight within that scope, matching the existing teacher ranking's definition.
     * Raw answer distribution is returned separately and labelled as such.
     */
    private static final String AGGREGATES="""
        , expanded AS (
          SELECT g.dimension,g.group_class,g.group_teacher,g.group_subject,g.group_cycle,g.group_service,
                 g.group_respondent,g.group_category,r.response_id,r.score,
                 r.class_name,r.teacher_name,r.subject_name,r.cycle_name
          FROM rating_rows r
          CROSS JOIN LATERAL (VALUES
             ('OVERALL',NULL::bigint,NULL::bigint,NULL::bigint,NULL::varchar,NULL::varchar,NULL::varchar,NULL::varchar),
             ('CLASS',r.class_id,NULL,NULL,r.cycle_code,NULL,NULL,NULL),
             ('CYCLE',NULL,NULL,NULL,r.cycle_code,NULL,NULL,NULL),
             ('TEACHER',NULL,r.teacher_id,NULL,NULL,NULL,NULL,NULL),
             ('TEACHER_CLASS',r.class_id,r.teacher_id,NULL,r.cycle_code,NULL,NULL,NULL),
             ('SUBJECT',NULL,NULL,r.subject_id,NULL,NULL,NULL,NULL),
             ('TEACHER_SUBJECT_CLASS',r.class_id,r.teacher_id,r.subject_id,r.cycle_code,NULL,NULL,NULL),
             ('SERVICE',NULL,NULL,NULL,NULL,r.service_code,NULL,NULL),
             ('SERVICE_CLASS',r.class_id,NULL,NULL,r.cycle_code,r.service_code,NULL,NULL),
             ('RESPONDENT',NULL,NULL,NULL,NULL,NULL,r.respondent,NULL),
             ('CATEGORY',NULL,NULL,NULL,NULL,NULL,NULL,r.category),
             ('CLASS_CATEGORY',r.class_id,NULL,NULL,r.cycle_code,NULL,NULL,r.category)
          ) g(dimension,group_class,group_teacher,group_subject,group_cycle,group_service,group_respondent,group_category)
          WHERE (g.dimension NOT IN ('TEACHER','TEACHER_CLASS','TEACHER_SUBJECT_CLASS') OR r.teacher_id IS NOT NULL)
            AND (g.dimension NOT IN ('SUBJECT','TEACHER_SUBJECT_CLASS') OR r.subject_id IS NOT NULL)
            AND (g.dimension NOT IN ('SERVICE','SERVICE_CLASS') OR r.service_code IS NOT NULL)
        ), per_response AS (
          SELECT dimension,group_class,group_teacher,group_subject,group_cycle,group_service,group_respondent,group_category,
             response_id,avg(score) AS response_average,count(*) AS answer_count,
             max(class_name) AS class_name,max(teacher_name) AS teacher_name,
             max(subject_name) AS subject_name,max(cycle_name) AS cycle_name
          FROM expanded
          GROUP BY dimension,group_class,group_teacher,group_subject,group_cycle,group_service,group_respondent,group_category,response_id
        ), result AS (
          SELECT dimension,group_class AS class_id,group_teacher AS teacher_id,group_subject AS subject_id,
            group_cycle AS cycle_code,group_service AS service_code,group_respondent AS respondent,group_category AS category,
            CASE WHEN group_class IS NOT NULL THEN max(class_name) END AS class_name,
            CASE WHEN group_teacher IS NOT NULL THEN max(teacher_name) END AS teacher_name,
            CASE WHEN group_subject IS NOT NULL THEN max(subject_name) END AS subject_name,
            CASE WHEN group_cycle IS NOT NULL THEN max(cycle_name) END AS cycle_name,
            count(*) AS responses,sum(answer_count) AS ratings,
            round(avg(response_average),2) AS mean,
            round(100.0*count(*) FILTER(WHERE response_average>=8)/count(*),2) AS positive,
            round(100.0*count(*) FILTER(WHERE response_average>5 AND response_average<8)/count(*),2) AS neutral,
            round(100.0*count(*) FILTER(WHERE response_average<=5)/count(*),2) AS low
          FROM per_response
          GROUP BY dimension,group_class,group_teacher,group_subject,group_cycle,group_service,group_respondent,group_category
        ), threshold AS (SELECT CAST(? AS integer) AS minimum)
        SELECT dimension,class_id,teacher_id,subject_id,cycle_code,service_code,respondent,category,
          class_name,teacher_name,subject_name,cycle_name,responses,ratings,responses>=minimum AS sufficient,
          CASE WHEN responses>=minimum THEN mean END AS average,
          CASE WHEN responses>=minimum THEN positive END AS positive_rate,
          CASE WHEN responses>=minimum THEN neutral END AS neutral_rate,
          CASE WHEN responses>=minimum THEN low END AS low_rate
        FROM result CROSS JOIN threshold
        ORDER BY dimension,class_name NULLS FIRST,teacher_name NULLS FIRST,subject_name NULLS FIRST,service_code,cycle_code,respondent,category,class_id,teacher_id,subject_id
        """;

    @GetMapping("/filters")
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'EXCELLENCE_STATISTIQUES_CONSULTER', 'EXCELLENCE_COMMENTAIRES_CONSULTER')")
    public ResponseEntity<Map<String,Object>> filters(@PathVariable long id){
        Campaign c=support.campaign(id,"");
        var classes=db.queryForList("""
          SELECT class_id,class_name,cycle_code,cycle_name FROM excellence_class
          WHERE campaign_id=? ORDER BY cycle_code,class_name,class_id
          """,id);
        var questions=db.queryForList("""
          SELECT q.class_id,ec.class_name,ec.cycle_code,q.subject_id,q.subject_name,q.teacher_id,q.teacher_name
          FROM excellence_question q JOIN excellence_class ec ON ec.campaign_id=q.campaign_id AND ec.class_id=q.class_id
          WHERE q.campaign_id=? GROUP BY q.class_id,ec.class_name,ec.cycle_code,q.subject_id,q.subject_name,q.teacher_id,q.teacher_name
          ORDER BY ec.cycle_code,ec.class_name,q.subject_name,q.teacher_name,q.class_id,q.subject_id,q.teacher_id
          """,id);
        var categories=new ArrayList<Map<String,String>>(List.of(
            Map.of("code","ALL","labelFr","Toutes les catégories","labelAr","جميع الفئات"),
            Map.of("code","TEACHING","labelFr","Enseignement","labelAr","التعليم"),
            Map.of("code","SERVICES","labelFr","Tous les services","labelAr","جميع الخدمات")));
        categories.addAll(SERVICES);
        return privateResponse(Map.of("classes",classes,"assignments",questions,"services",SERVICES,"categories",categories,
            "minimumResponses",c.minRatings(),"respondents",List.of(Map.of("code","PARENT","labelFr","Parents","labelAr","الأولياء"),
                                 Map.of("code","STUDENT","labelFr","Élèves","labelAr","التلاميذ"))));
    }

    @GetMapping
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'EXCELLENCE_STATISTIQUES_CONSULTER')")
    public ResponseEntity<Map<String,Object>> analyze(@PathVariable long id,
        @RequestParam(required=false) String cycleCode,@RequestParam(required=false) Long classId,
        @RequestParam(required=false) Long teacherId,@RequestParam(required=false) Long subjectId,
        @RequestParam(required=false) String category,@RequestParam(required=false) String respondent){
        Campaign c=support.campaign(id,"");
        var f=new ExcellenceSurveyFilters(cycleCode,classId,teacherId,subjectId,category,respondent);
        var query=ratingScope(id,f);
        var aggregateArgs=new ArrayList<>(query.args());aggregateArgs.add(c.minRatings());
        var rows=db.queryForList(query.sql()+AGGREGATES,aggregateArgs.toArray());
        var grouped=new LinkedHashMap<String,List<Map<String,Object>>>();
        for(var row:rows)grouped.computeIfAbsent(Objects.toString(row.get("dimension")),k->new ArrayList<>()).add(row);
        var overview=grouped.getOrDefault("OVERALL",List.of()).stream().findFirst().orElseGet(ExcellenceSurveyAnalyticsController::emptyOverview);
        var scope=scope(id,f);
        // Submission counts for the selected class/cycle/role scope, regardless of optional questions answered.
        var participation=db.queryForList(scope.sql()+"""
          SELECT count(*) AS responses,count(*) FILTER(WHERE respondent='PARENT') AS parents,
            count(*) FILTER(WHERE respondent='STUDENT') AS students FROM scoped_responses
          """,scope.args().toArray()).get(0);
        var participationClasses=db.queryForList(scope.sql()+"""
          SELECT ec.class_id,ec.class_name,ec.cycle_code,ec.cycle_name,count(r.response_id) AS responses,
            count(r.response_id) FILTER(WHERE r.respondent='PARENT') AS parents,
            count(r.response_id) FILTER(WHERE r.respondent='STUDENT') AS students
          FROM scoped_classes ec LEFT JOIN scoped_responses r ON ec.campaign_id=r.campaign_id AND ec.class_id=r.class_id
          GROUP BY ec.class_id,ec.class_name,ec.cycle_code,ec.cycle_name
          ORDER BY ec.cycle_code,ec.class_name,ec.class_id
          """,scope.args().toArray());
        // A distribution is useful only above the same confidentiality threshold as the average.
        List<Map<String,Object>> distribution=new ArrayList<>();
        if(Boolean.TRUE.equals(overview.get("sufficient"))){
            var scores=db.queryForList(query.sql()+" SELECT score,count(*) AS ratings FROM rating_rows GROUP BY score ORDER BY score",query.args().toArray());
            Map<Integer,Object> counts=new HashMap<>();
            for(var row:scores)counts.put(((Number)row.get("score")).intValue(),row.get("ratings"));
            for(int score=1;score<=10;score++)distribution.add(Map.of("score",score,"ratings",counts.getOrDefault(score,0)));
        }
        var result=new LinkedHashMap<String,Object>();
        result.put("campaignId",id);result.put("minimumResponses",c.minRatings());result.put("scaleMax",10);
        result.put("category",f.category());result.put("participation",participation);result.put("participationByClass",participationClasses);result.put("overview",overview);
        result.put("byClass",grouped.getOrDefault("CLASS",List.of()));
        result.put("byCycle",grouped.getOrDefault("CYCLE",List.of()));
        result.put("byTeacher",grouped.getOrDefault("TEACHER",List.of()));
        result.put("byTeacherClass",grouped.getOrDefault("TEACHER_CLASS",List.of()));
        result.put("bySubject",grouped.getOrDefault("SUBJECT",List.of()));
        result.put("byTeacherSubjectClass",grouped.getOrDefault("TEACHER_SUBJECT_CLASS",List.of()));
        result.put("byService",grouped.getOrDefault("SERVICE",List.of()));
        result.put("byServiceClass",grouped.getOrDefault("SERVICE_CLASS",List.of()));
        result.put("byRespondent",grouped.getOrDefault("RESPONDENT",List.of()));
        result.put("byCategory",grouped.getOrDefault("CATEGORY",List.of()));
        result.put("byClassCategory",grouped.getOrDefault("CLASS_CATEGORY",List.of()));
        result.put("scoreDistribution",distribution);
        result.put("highlights",highlights(grouped));
        result.put("method",Map.of(
            "average","Moyenne des moyennes individuelles anonymes dans le périmètre sélectionné : chaque réponse a le même poids.",
            "participation","Nombre de formulaires dans les classes et le type de répondant sélectionnés, même si certaines questions sont non renseignées.",
            "distribution","Nombre de notes de 1 à 10 effectivement déposées, sans identité.",
            "positive","Moyenne individuelle ≥ 8/10","neutral","Moyenne individuelle > 5 et < 8/10","low","Moyenne individuelle ≤ 5/10",
            "confidentiality","Moyennes masquées en dessous du nombre minimal de réponses de la campagne."));
        return privateResponse(result);
    }
    private static Map<String,Object> emptyOverview(){
        var m=new LinkedHashMap<String,Object>();
        m.put("dimension","OVERALL");m.put("responses",0);m.put("ratings",0);m.put("sufficient",false);
        for(String k:List.of("average","positive_rate","neutral_rate","low_rate"))m.put(k,null);
        return m;
    }
    private static Map<String,Object> highlights(Map<String,List<Map<String,Object>>> grouped){
        // Do not rank individual teachers or infer teaching quality from a survey.
        var domains=new ArrayList<Map<String,Object>>();
        for(String dimension:List.of("SUBJECT","SERVICE"))for(var row:grouped.getOrDefault(dimension,List.of()))
            if(Boolean.TRUE.equals(row.get("sufficient"))&&row.get("average") instanceof Number)domains.add(row);
        domains.sort(Comparator.comparingDouble(r->((Number)r.get("average")).doubleValue()));
        var low=domains.stream().filter(r->((Number)r.get("average")).doubleValue()<=5).limit(3).toList();
        var high=new ArrayList<>(domains);Collections.reverse(high);
        return Map.of("strengths",high.stream().filter(r->((Number)r.get("average")).doubleValue()>=8).limit(3).toList(),
            "attention",low,"note","Pistes d’analyse selon les avis recueillis, non une mesure objective de qualité.");
    }
    private static <T> ResponseEntity<T> privateResponse(T value){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value);}
}
