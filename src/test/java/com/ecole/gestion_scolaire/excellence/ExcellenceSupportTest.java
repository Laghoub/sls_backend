package com.ecole.gestion_scolaire.excellence;

import static org.junit.jupiter.api.Assertions.*;
import static com.ecole.gestion_scolaire.excellence.ExcellenceSupport.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class ExcellenceSupportTest {
    @Test void normalizesArabicAndFrenchNames() {
        assertEquals(nameKey("بُوحجر"," فاطمة الزهراء "),nameKey("بوحجر","فاطمة  الزهراء"));
        assertEquals(nameKey("Éléonore","Jean"),nameKey("ELEONORE"," jean "));
        assertNotEquals(nameKey("Nom","Prénom"),nameKey("Prénom","Nom"));
        assertThrows(ResponseStatusException.class,()->name("123"));
    }
    @Test void highEntropyCodesAndHash() {
        Set<String> seen=new HashSet<>();
        for(int i=0;i<100;i++){
            String c=code();
            assertTrue(c.matches("[A-Za-z0-9_-]{24}"));
            assertTrue(seen.add(c));
            assertTrue(hash(c).matches("[a-f0-9]{64}"));
            assertEquals(hash(c),hash(c));
            assertNotEquals(c,hash(c));
        }
    }
    @Test void opensAndPublishesOnlyAtAllowedTimes() {
        OffsetDateTime now=OffsetDateTime.now(ZoneOffset.UTC);
        Campaign open=new Campaign(1,1,"fr","ar",1,now.minusHours(1),now.plusHours(1),now.plusDays(1),"OPEN",5);
        assertTrue(open.isOpen());assertFalse(open.isPublic());
        Campaign future=new Campaign(1,1,"fr","ar",1,now.plusHours(1),now.plusHours(2),now.plusDays(1),"OPEN",5);
        assertFalse(future.isOpen());
        Campaign expired=new Campaign(1,1,"fr","ar",1,now.minusHours(2),now.minusHours(1),now.plusDays(1),"OPEN",5);
        assertFalse(expired.isOpen());assertTrue(expired.isEnded());
        Campaign scheduled=new Campaign(1,1,"fr","ar",1,now.minusHours(2),now.minusHours(1),now.plusDays(1),"PUBLISHED",5);
        assertFalse(scheduled.isPublic());
        Campaign published=new Campaign(1,1,"fr","ar",1,now.minusHours(3),now.minusHours(2),now.minusHours(1),"PUBLISHED",5);
        assertTrue(published.isPublic());
        assertEquals(OffsetDateTime.parse("2026-12-31T00:00:00+01:00"),DEFAULT_RESULTS);
    }
}
