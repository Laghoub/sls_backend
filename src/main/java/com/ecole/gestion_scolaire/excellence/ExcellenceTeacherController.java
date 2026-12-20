package com.ecole.gestion_scolaire.excellence;

import static com.ecole.gestion_scolaire.excellence.ExcellenceSupport.*;
import java.security.Principal;
import java.time.Instant;
import java.util.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/** Account voting shares the exact same per-teacher participation row as public code voting. */
@RestController
@RequestMapping("/api/excellence/teacher")
@PreAuthorize("hasRole('ENSEIGNANT')")
public class ExcellenceTeacherController {
    private final ExcellenceSupport support;
    private final JdbcTemplate db;
    public ExcellenceTeacherController(ExcellenceSupport support) { this.support=support;this.db=support.db; }

    public record Search(String cycleCode,String query) {}
    public record Vote(String cycleCode,UUID candidateId,boolean disclosureAccepted) {}
    private record Teacher(long id,String lastName,String firstName) {}
    private Teacher teacher(Principal principal) {
        require(principal!=null,HttpStatus.FORBIDDEN,"TEACHER_ACCOUNT_REQUIRED");
        var rows=db.query("""
            SELECT DISTINCT t.id,p.last_name,p.first_name FROM user_account ua
            JOIN person p ON p.id=ua.person_id JOIN employee e ON e.person_id=p.id
            JOIN teacher t ON t.employee_id=e.id
            JOIN user_role ur ON ur.user_account_id=ua.id
            JOIN role r ON r.id=ur.role_id
            WHERE ua.username=? AND ua.status='ACTIVE' AND t.status='ACTIVE'
              AND r.code='ENSEIGNANT' AND r.active
            """,(rs,n)->new Teacher(rs.getLong("id"),rs.getString("last_name"),rs.getString("first_name")),principal.getName());
        require(rows.size()==1,HttpStatus.FORBIDDEN,"TEACHER_ACCOUNT_REQUIRED");
        return rows.get(0);
    }
    private List<String> cycles(long id,long teacherId) {
        return db.queryForList("""
            SELECT DISTINCT ec.cycle_code FROM excellence_question q
            JOIN excellence_class ec ON ec.campaign_id=q.campaign_id AND ec.class_id=q.class_id
            WHERE q.campaign_id=? AND q.teacher_id=? AND ec.cycle_code IN ('PR','CO','LY')
            ORDER BY ec.cycle_code
            """,String.class,id,teacherId);
    }
    private List<Map<String,Object>> participation(long id,long teacherId,boolean lock) {
        return db.queryForList("SELECT cycle_code,used FROM excellence_voter WHERE campaign_id=? AND teacher_id=?"+(lock?" FOR UPDATE":""),id,teacherId);
    }
    private String selectedCycle(long id,long teacherId,String requested,List<Map<String,Object>> rows) {
        String selected=cycle(requested);
        require(cycles(id,teacherId).contains(selected),HttpStatus.FORBIDDEN,"TEACHER_NOT_ELIGIBLE_FOR_CYCLE");
        if(!rows.isEmpty()) {
            var row=rows.get(0);
            require(!Boolean.TRUE.equals(row.get("used")),HttpStatus.CONFLICT,"ALREADY_VOTED");
            require(selected.equals(row.get("cycle_code")),HttpStatus.BAD_REQUEST,"VOTING_CYCLE_MISMATCH");
        }
        return selected;
    }

    @GetMapping("/status")
    @Transactional(readOnly=true)
    public ResponseEntity<Map<String,Object>> status(Principal principal) {
        Teacher teacher=teacher(principal);
        var ids=db.queryForList("SELECT id FROM excellence_campaign ORDER BY (state='DRAFT'),id DESC LIMIT 1",Long.class);
        Map<String,Object> result=new LinkedHashMap<>();
        if(ids.isEmpty()) {
            result.putAll(Map.of("open",false,"published",false,"resultsAt",DEFAULT_RESULTS,"serverTime",Instant.now(),
                "eligible",false,"voted",false,"cycles",List.of()));
        } else {
            long id=ids.get(0);
            result.putAll(support.publicStatus(support.campaign(id,"")));
            var cycles=cycles(id,teacher.id());
            var rows=participation(id,teacher.id(),false);
            result.put("cycles",cycles);
            result.put("eligible",!cycles.isEmpty());
            result.put("voted",!rows.isEmpty()&&Boolean.TRUE.equals(rows.get(0).get("used")));
            result.put("votingCycle",rows.isEmpty()?null:rows.get(0).get("cycle_code"));
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }

    @PostMapping("/{id}/vote/search")
    @Transactional(readOnly=true)
    public ResponseEntity<List<Map<String,Object>>> search(Principal principal,@PathVariable long id,@RequestBody Search r) {
        open(support.campaign(id,""));
        valid(r!=null,"INVALID_REQUEST");
        Teacher teacher=teacher(principal);
        String selected=selectedCycle(id,teacher.id(),r.cycleCode(),participation(id,teacher.id(),false));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(support.searchCandidates(id,selected,r.query()));
    }

    @PostMapping("/{id}/vote")
    @Transactional
    public Map<String,Object> vote(Principal principal,@PathVariable long id,@RequestBody Vote r) {
        open(support.campaign(id,"FOR SHARE"));
        valid(r!=null&&r.candidateId()!=null,"INVALID_CANDIDATE");
        valid(r.disclosureAccepted(),"VOTE_DISCLOSURE_REQUIRED");
        Teacher teacher=teacher(principal);
        String selected=selectedCycle(id,teacher.id(),r.cycleCode(),participation(id,teacher.id(),false));
        // Two concurrent requests contend on the same unique key, even if there was no issued code.
        db.update("""
            INSERT INTO excellence_voter(campaign_id,teacher_id,last_name,first_name,name_key,cycle_code)
            VALUES(?,?,?,?,?,?) ON CONFLICT(campaign_id,teacher_id) DO NOTHING
            """,id,teacher.id(),teacher.lastName(),teacher.firstName(),nameKey(teacher.lastName(),teacher.firstName()),selected);
        var locked=participation(id,teacher.id(),true);
        require(locked.size()==1,HttpStatus.CONFLICT,"VOTER_NOT_FOUND");
        selectedCycle(id,teacher.id(),selected,locked);
        support.castVote(id,teacher.id(),selected,r.candidateId(),"ACCOUNT",r.disclosureAccepted());
        return Map.of("accepted",true);
    }
}
