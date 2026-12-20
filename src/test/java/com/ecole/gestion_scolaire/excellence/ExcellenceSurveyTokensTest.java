package com.ecole.gestion_scolaire.excellence;

import static org.junit.jupiter.api.Assertions.*;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ExcellenceSurveyTokensTest {
    @Test void generatesSixReadableCharactersAndNormalizesInput(){
        for(int i=0;i<100;i++){
            String code=ExcellenceSurveyTokens.newCode();
            assertTrue(code.matches("[A-HJ-NP-Z2-9]{6}"));
            assertEquals(code,ExcellenceSurveyTokens.normalizeCode(" "+code.toLowerCase(java.util.Locale.ROOT)+" "));
        }
        assertEquals("",ExcellenceSurveyTokens.normalizeCode("ABC123"));
        assertEquals("",ExcellenceSurveyTokens.normalizeCode(null));
        assertEquals("",ExcellenceSurveyTokens.normalizeCode("AAAAAAA"));
    }
    @Test void signsTokensAndRejectsExpiryWrongCampaignRotationOrForgery(){
        var service=new ExcellenceSurveyTokens();
        UUID rev=UUID.randomUUID();
        Instant now=Instant.parse("2026-12-20T17:00:00Z");
        String token=service.issue(5,rev,now.plusSeconds(60));
        assertTrue(service.valid(token,5,rev,now));
        assertFalse(service.valid(token,6,rev,now));
        assertFalse(service.valid(token,5,UUID.randomUUID(),now));
        assertFalse(service.valid(token,5,rev,now.plusSeconds(60)));
        assertFalse(service.valid("invalid",5,rev,now));
        assertFalse(service.valid(null,5,rev,now));
        String tampered=(token.charAt(0)=='A'?"B":"A")+token.substring(1);
        assertFalse(service.valid(tampered,5,rev,now));
        assertFalse(new ExcellenceSurveyTokens().valid(token,5,rev,now));
    }
}
