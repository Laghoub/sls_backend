package com.ecole.gestion_scolaire.excellence;

import static com.ecole.gestion_scolaire.excellence.ExcellenceSupport.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.web.bind.annotation.*;

/** Admin-only participation and choices disclosed for new votes. Never infer the choice of a legacy anonymous vote. */
@RestController
@RequestMapping("/api/excellence/admin/campaigns/{id}")
@PreAuthorize("hasRole('ADMIN')")
public class ExcellenceParticipationController {
    private final ExcellenceSupport support;
    private final JdbcTemplate db;
    public ExcellenceParticipationController(ExcellenceSupport support) { this.support=support;this.db=support.db; }

    private static final String PARTICIPATION = """
        WITH assignments AS (
            SELECT q.teacher_id,string_agg(DISTINCT ec.cycle_code,',' ORDER BY ec.cycle_code) AS cycle_codes
            FROM excellence_question q JOIN excellence_class ec
              ON ec.campaign_id=q.campaign_id AND ec.class_id=q.class_id
            WHERE q.campaign_id=? AND q.teacher_id IS NOT NULL AND ec.cycle_code IN ('PR','CO','LY')
            GROUP BY q.teacher_id
        ), teachers AS (
            SELECT a.teacher_id,p.last_name,p.first_name,e.employee_number,a.cycle_codes,
                COALESCE(v.used,false) AS voted,v.cycle_code AS voting_cycle,v.vote_source,
                v.selected_candidate_id,
                choice.last_name AS selected_candidate_last_name,choice.first_name AS selected_candidate_first_name,
                choice.class_name AS selected_candidate_class_name,choice.stream AS selected_candidate_stream,
                CASE WHEN NOT COALESCE(v.used,false) THEN 'NOT_VOTED'
                    WHEN v.selected_candidate_id IS NULL THEN 'ANONYMOUS_LEGACY'
                    ELSE 'ADMIN_VISIBLE' END AS choice_status,
                (v.code_hash IS NOT NULL) AS code_issued,COALESCE(v.revoked,false) AS code_revoked,
                EXISTS(SELECT 1 FROM user_account ua JOIN user_role ur ON ur.user_account_id=ua.id
                    JOIN role r ON r.id=ur.role_id
                    WHERE ua.person_id=p.id AND ua.status='ACTIVE' AND r.code='ENSEIGNANT' AND r.active) AS has_active_account,
                t.status='ACTIVE' AS active_teacher
            FROM assignments a
            JOIN teacher t ON t.id=a.teacher_id JOIN employee e ON e.id=t.employee_id JOIN person p ON p.id=e.person_id
            LEFT JOIN excellence_voter v ON v.campaign_id=? AND v.teacher_id=t.id
            LEFT JOIN excellence_candidate choice ON choice.campaign_id=v.campaign_id
                AND choice.id=v.selected_candidate_id
            WHERE t.status='ACTIVE' OR COALESCE(v.used,false)
        ), filtered AS (
            SELECT * FROM teachers
            WHERE (CAST(? AS varchar) IS NULL OR ?=ANY(string_to_array(cycle_codes,',')))
              AND position(lower(?) in lower(concat_ws(' ',last_name,first_name,first_name,last_name,employee_number)))>0
        )
        """;
    private static Object[] filters(long id,String selected,String query) {
        if(selected!=null)cycle(selected);
        return new Object[]{id,id,selected,selected,clean(query,120,false)};
    }
    static Map<String,Object> overview(JdbcTemplate db,long id,String selected,String query) {
        return db.queryForList(PARTICIPATION+"""
            SELECT count(*) AS eligible_teachers,count(*) FILTER(WHERE voted) AS voted,
                count(*) FILTER(WHERE NOT voted) AS not_voted,
                count(*) FILTER(WHERE has_active_account) AS with_active_account,
                count(*) FILTER(WHERE NOT has_active_account) AS without_active_account,
                COALESCE(round(100.0*count(*) FILTER(WHERE voted)/NULLIF(count(*),0),2),0) AS participation_percent
            FROM filtered
            """,filters(id,selected,query)).get(0);
    }
    @GetMapping("/teacher-participation")
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'EXCELLENCE_PARTICIPATION_CONSULTER')")
    public ResponseEntity<Map<String,Object>> participation(@PathVariable long id,@RequestParam(required=false) String cycleCode,
            @RequestParam(required=false) Boolean voted,@RequestParam(required=false) String query,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="15") int size) {
        support.campaign(id,"");
        valid(page>=0&&page<=100000&&size>=1&&size<=100,"INVALID_PAGE");
        var summary=overview(db,id,cycleCode,query);
        Object[] base=filters(id,cycleCode,query);
        Object[] args=Arrays.copyOf(base,base.length+2);
        args[base.length]=voted;args[base.length+1]=voted;
        String where=" FROM filtered WHERE CAST(? AS boolean) IS NULL OR voted=? ";
        Long total=db.queryForObject(PARTICIPATION+"SELECT count(*)"+where,Long.class,args);
        Object[] pageArgs=Arrays.copyOf(args,args.length+2);
        pageArgs[args.length]=size;pageArgs[args.length+1]=(long)page*size;
        var rows=db.queryForList(PARTICIPATION+"SELECT *"+where+" ORDER BY last_name,first_name,teacher_id LIMIT ? OFFSET ?",pageArgs);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("overview",summary,"content",rows,"totalElements",total,"page",page,"size",size));
    }
}
