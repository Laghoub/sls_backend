package com.ecole.gestion_scolaire.excellence;

import static com.ecole.gestion_scolaire.excellence.ExcellenceSupport.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.Semaphore;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/** Access credentials are independent from responses: no token, IP or code is associated with a questionnaire. */
@Service
public class ExcellenceSurveyAccess {
    static final String TOKEN_HEADER="X-Excellence-Survey-Token";
    private static final int MAX_FAILURES=12;
    private static final long WINDOW_SECONDS=60;
    private static final int MAX_BUCKETS=4096;
    private final JdbcTemplate db;
    private final PasswordEncoder encoder;
    private final ExcellenceSurveyTokens tokens=new ExcellenceSurveyTokens();
    private final Semaphore checks=new Semaphore(4);
    // Bounded, temporary, per-requester failure counter; no raw IP is retained.
    private final Map<String,Failures> failures=new LinkedHashMap<>();
    private record Failures(long until,int count) {}
    private record Credential(String hash,UUID revision,OffsetDateTime generatedAt) {}

    public ExcellenceSurveyAccess(JdbcTemplate db,PasswordEncoder encoder){this.db=db;this.encoder=encoder;}

    private Optional<Credential> credential(long id){
        return db.query("""
            SELECT code_hash,revision,generated_at FROM excellence_survey_access WHERE campaign_id=?
            """,(rs,n)->new Credential(rs.getString("code_hash"),rs.getObject("revision",UUID.class),
                rs.getObject("generated_at",OffsetDateTime.class)),id).stream().findFirst();
    }
    boolean configured(long id){return Boolean.TRUE.equals(db.queryForObject(
        "SELECT EXISTS(SELECT 1 FROM excellence_survey_access WHERE campaign_id=?)",Boolean.class,id));}
    Map<String,Object> status(long id){
        var c=credential(id);
        Map<String,Object> status=new LinkedHashMap<>();
        status.put("configured",c.isPresent());
        status.put("generatedAt",c.map(Credential::generatedAt).orElse(null));
        return status;
    }
    // Called with campaign FOR UPDATE. Existing access tokens become invalid immediately.
    Map<String,Object> generate(long id){
        var old=credential(id);
        String raw=ExcellenceSurveyTokens.newCode();
        // Ensure even an accidental random reroll cannot leave the previous shared code valid.
        while(old.isPresent()&&encoder.matches(raw,old.get().hash()))raw=ExcellenceSurveyTokens.newCode();
        UUID revision=UUID.randomUUID();
        OffsetDateTime generated=OffsetDateTime.now(ZoneOffset.UTC);
        db.update("""
            INSERT INTO excellence_survey_access(campaign_id,code_hash,revision,generated_at) VALUES(?,?,?,?)
            ON CONFLICT(campaign_id) DO UPDATE SET code_hash=excluded.code_hash,revision=excluded.revision,generated_at=excluded.generated_at
            """,id,encoder.encode(raw),revision,generated);
        return Map.of("configured",true,"code",raw,"generatedAt",generated);
    }
    void revoke(long id){db.update("DELETE FROM excellence_survey_access WHERE campaign_id=?",id);}
    private synchronized void enforceLimit(String key,long now){
        failures.entrySet().removeIf(e->e.getValue().until()<=now);
        Failures f=failures.get(key);
        require(f==null||f.count()<MAX_FAILURES,HttpStatus.TOO_MANY_REQUESTS,"SURVEY_CODE_RATE_LIMITED");
        require(f!=null||failures.size()<MAX_BUCKETS,HttpStatus.TOO_MANY_REQUESTS,"SURVEY_CODE_RATE_LIMITED");
    }
    private synchronized void failure(String key,long now){
        Failures f=failures.get(key);
        if(f==null||f.until()<=now){
            if(failures.size()<MAX_BUCKETS||f!=null)failures.put(key,new Failures(now+WINDOW_SECONDS,1));
        }else failures.put(key,new Failures(f.until(),Math.min(MAX_FAILURES,f.count()+1)));
    }
    Map<String,Object> authorize(Campaign c,String raw,String remoteAddress){
        open(c);
        Credential found=credential(c.id()).orElseThrow(()->error(HttpStatus.CONFLICT,"SURVEY_CODE_NOT_CONFIGURED"));
        String key=tokens.requesterKey(remoteAddress)+":"+c.id();
        long now=Instant.now().getEpochSecond();
        enforceLimit(key,now);
        String normalized=ExcellenceSurveyTokens.normalizeCode(raw);
        if(normalized.isEmpty()){
            failure(key,now);
            throw error(HttpStatus.FORBIDDEN,"INVALID_SURVEY_CODE");
        }
        // Argon2 is deliberately expensive. Limit concurrent checks rather than overload the small production VPS.
        require(checks.tryAcquire(),HttpStatus.TOO_MANY_REQUESTS,"SURVEY_CODE_BUSY");
        boolean valid;
        try{valid=encoder.matches(normalized,found.hash());}finally{checks.release();}
        if(!valid){failure(key,Instant.now().getEpochSecond());throw error(HttpStatus.FORBIDDEN,"INVALID_SURVEY_CODE");}
        Instant expires=Instant.now().plus(Duration.ofHours(2));
        if(c.closesAt().toInstant().isBefore(expires))expires=c.closesAt().toInstant();
        return Map.of("accepted",true,"accessToken",tokens.issue(c.id(),found.revision(),expires),"expiresAt",expires);
    }
    /** Required on every questionnaire read and submission. A regenerated or revoked code invalidates every old token. */
    void requireAccess(Campaign c,String token){
        open(c);
        var found=credential(c.id());
        require(found.isPresent()&&tokens.valid(token,c.id(),found.get().revision(),Instant.now()),
            HttpStatus.FORBIDDEN,"SURVEY_ACCESS_REQUIRED");
    }
}
