package com.ecole.gestion_scolaire.excellence;

import static com.ecole.gestion_scolaire.excellence.ExcellenceSupport.*;
import java.time.Instant;
import java.util.Map;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/excellence/admin/campaigns/{id}/survey-code")
@PreAuthorize("hasRole('ADMIN')")
public class ExcellenceSurveyAdminController {
    private final ExcellenceSupport support;
    private final ExcellenceSurveyAccess access;
    public ExcellenceSurveyAdminController(ExcellenceSupport support,ExcellenceSurveyAccess access){this.support=support;this.access=access;}
    private void mutable(Campaign c){
        require(("DRAFT".equals(c.state())||"OPEN".equals(c.state()))&&Instant.now().isBefore(c.closesAt().toInstant()),
            HttpStatus.CONFLICT,"CAMPAIGN_CLOSED");
    }
    @GetMapping
    @Transactional(readOnly=true)
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'EXCELLENCE_CAMPAGNES_CONSULTER', 'EXCELLENCE_CAMPAGNES_GERER', 'EXCELLENCE_CODE_ENQUETE_CONSULTER', 'EXCELLENCE_CODE_ENQUETE_GERER')")
    public ResponseEntity<Map<String,Object>> status(@PathVariable long id){
        support.campaign(id,"");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(access.status(id));
    }
    @PostMapping
    @Transactional
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'EXCELLENCE_CODE_ENQUETE_GERER')")
    public ResponseEntity<Map<String,Object>> generate(@PathVariable long id){
        mutable(support.campaign(id,"FOR UPDATE"));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(access.generate(id));
    }
    @PostMapping("/revoke")
    @Transactional
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'EXCELLENCE_CODE_ENQUETE_GERER')")
    public Map<String,Object> revoke(@PathVariable long id){
        mutable(support.campaign(id,"FOR UPDATE"));
        access.revoke(id);
        return Map.of("configured",false);
    }
}
