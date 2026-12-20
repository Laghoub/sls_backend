package com.ecole.gestion_scolaire.excellence;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.text.Normalizer;
import java.time.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ExcellenceSupport {
    static final ZoneId ALGIERS = ZoneId.of("Africa/Algiers");
    static final OffsetDateTime DEFAULT_RESULTS = LocalDate.of(2026,12,31).atStartOfDay(ALGIERS).toOffsetDateTime();
    static final String VOTE_PRIVACY="ADMIN_VISIBLE";
    static final String VOTE_NOTICE_FR="Votre vote est confidentiel : le choix de l’élève et votre identité sont consultables par l’administration, mais ne sont pas publiés.";
    static final String VOTE_NOTICE_AR="تصويتكم سري بالنسبة للعموم: يمكن للإدارة الاطلاع على هويتكم واختياركم، ولن يُنشر هذا الاختيار باسمكم.";
    static final Set<String> CYCLES = Set.of("PR","CO","LY");
    static final List<Map<String,String>> SERVICES = List.of(
        service("CANTEEN","Restauration","الإطعام المدرسي"),
        service("HYGIENE","Hygiène et propreté","النظافة"),
        service("ADMINISTRATION","Accueil et administration","الاستقبال والإدارة"),
        service("ORGANIZATION","Organisation scolaire","التنظيم المدرسي"),
        service("DISCIPLINE","Discipline et climat scolaire","الانضباط والمناخ المدرسي"),
        service("COMMUNICATION","Communication avec les familles","التواصل مع الأولياء"),
        service("TRANSPORT","Transport scolaire","النقل المدرسي")
    );
    static final Set<String> SERVICE_CODES = Set.of("CANTEEN","HYGIENE","ADMINISTRATION","ORGANIZATION","DISCIPLINE","COMMUNICATION","TRANSPORT");
    private static final SecureRandom RANDOM = new SecureRandom();
    final JdbcTemplate db;
    ExcellenceSupport(JdbcTemplate db) { this.db=db; }
    private static Map<String,String> service(String code,String fr,String ar) {
        return Map.of("code",code,"labelFr",fr,"labelAr",ar);
    }
    public record Campaign(long id,long schoolYearId,String titleFr,String titleAr,int term,OffsetDateTime opensAt,
                    OffsetDateTime closesAt,OffsetDateTime resultsAt,String state,int minRatings) {
        boolean isOpen() {
            Instant now=Instant.now();
            return "OPEN".equals(state)&&!now.isBefore(opensAt.toInstant())&&now.isBefore(closesAt.toInstant());
        }
        boolean isEnded() { return "CLOSED".equals(state)||"PUBLISHED".equals(state)||("OPEN".equals(state)&&!Instant.now().isBefore(closesAt.toInstant())); }
        boolean isPublic() { return "PUBLISHED".equals(state)&&!Instant.now().isBefore(resultsAt.toInstant()); }
    }
    Campaign campaign(long id,String lock) {
        return db.query("SELECT * FROM excellence_campaign WHERE id=? "+lock,(rs,n)->new Campaign(
            rs.getLong("id"),rs.getLong("school_year_id"),rs.getString("title_fr"),rs.getString("title_ar"),
            rs.getInt("term"),rs.getObject("opens_at",OffsetDateTime.class),rs.getObject("closes_at",OffsetDateTime.class),
            rs.getObject("results_at",OffsetDateTime.class),rs.getString("state"),rs.getInt("min_ratings")),id)
            .stream().findFirst().orElseThrow(()->error(HttpStatus.NOT_FOUND,"CAMPAIGN_NOT_FOUND"));
    }
    static void draft(Campaign c) { require("DRAFT".equals(c.state()),HttpStatus.CONFLICT,"CAMPAIGN_NOT_DRAFT"); }
    static void open(Campaign c) { require(c.isOpen(),HttpStatus.CONFLICT,"CAMPAIGN_NOT_OPEN"); }
    static void ended(Campaign c) { require(c.isEnded()&&!"PUBLISHED".equals(c.state()),HttpStatus.CONFLICT,"CAMPAIGN_NOT_CLOSED_OR_ALREADY_PUBLISHED"); }
    static ResponseStatusException error(HttpStatus status,String code) { return new ResponseStatusException(status,code); }
    static void require(boolean valid,HttpStatus status,String code) { if(!valid)throw error(status,code); }
    static void valid(boolean valid,String code) { require(valid,HttpStatus.BAD_REQUEST,code); }
    static String clean(String value,int max,boolean required) {
        String s=value==null?"":Normalizer.normalize(value,Normalizer.Form.NFKC).strip().replaceAll("(?U)\\s+"," ");
        valid(s.length()<=max&&(!required||!s.isBlank())&&!s.matches("(?s).*\\p{Cc}.*"),"INVALID_TEXT");
        return s;
    }
    static String name(String value) {
        String s=clean(value,150,true);
        valid(s.matches("[\\p{L}\\p{M} .’'\\-]+")&&s.matches(".*\\p{L}.*"),"INVALID_NAME");
        return s;
    }
    static String key(String s) {
        return Normalizer.normalize(s,Normalizer.Form.NFKD).replaceAll("[\\p{M}ـ]","")
            .toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+"," ").strip();
    }
    static String nameKey(String last,String first) { return key(last)+":"+key(first); }
    static String cycle(String value) {
        valid(value!=null&&CYCLES.contains(value),"INVALID_CYCLE");
        return value;
    }
    static String code() {
        byte[] raw=new byte[18]; RANDOM.nextBytes(raw);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
    }
    static String hash(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch(java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    Map<String,Object> publicStatus(Campaign c) {
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("campaignId",c.id()); result.put("titleFr",c.titleFr()); result.put("titleAr",c.titleAr());
        result.put("term",c.term()); result.put("opensAt",c.opensAt()); result.put("closesAt",c.closesAt());
        result.put("resultsAt",c.resultsAt()); result.put("serverTime",Instant.now());
        result.put("open",c.isOpen()); result.put("published",c.isPublic());
        result.put("surveyCodeRequired",true);
        result.put("votePrivacy",VOTE_PRIVACY);
        result.put("voteDisclosureRequired",true);
        result.put("voteNoticeFr",VOTE_NOTICE_FR);
        result.put("voteNoticeAr",VOTE_NOTICE_AR);
        return result;
    }
    List<Map<String,Object>> searchCandidates(long id,String selected,String query) {
        String q=key(clean(query,120,true));valid(q.length()>=2,"SEARCH_TOO_SHORT");
        return db.queryForList("""
            SELECT id,last_name,first_name,class_name,stream,cycle_code FROM excellence_candidate
            WHERE campaign_id=? AND cycle_code=? AND active AND NOT needs_review AND position(? in search_key)>0
            ORDER BY last_name,first_name,class_name LIMIT 20
            """,id,selected,q);
    }
    // Called only inside the caller's transaction, after locking the shared voter row.
    void castVote(long id,long teacherId,String selected,UUID candidateId,String source,boolean disclosureAccepted) {
        valid(disclosureAccepted,"VOTE_DISCLOSURE_REQUIRED");
        require(exists("""
            SELECT EXISTS(SELECT 1 FROM excellence_candidate
            WHERE campaign_id=? AND id=? AND cycle_code=? AND active AND NOT needs_review)
            """,id,candidateId,selected),HttpStatus.BAD_REQUEST,"INVALID_CANDIDATE");
        int updated=db.update("""
            UPDATE excellence_voter SET used=true,vote_source=?,selected_candidate_id=?,vote_disclosure_accepted=true
            WHERE campaign_id=? AND teacher_id=? AND NOT used
            """,source,candidateId,id,teacherId);
        require(updated==1,HttpStatus.CONFLICT,"ALREADY_VOTED");
        // Ballot stays separate for aggregate ranking. The confidential explicit choice is visible only to ADMIN in excellence_voter.
        db.update("INSERT INTO excellence_ballot(id,campaign_id,candidate_id) VALUES(?,?,?)",UUID.randomUUID(),id,candidateId);
    }
    boolean exists(String sql,Object... args) { return Boolean.TRUE.equals(db.queryForObject(sql,Boolean.class,args)); }
}
