package com.ecole.gestion_scolaire.excellence;

import static org.junit.jupiter.api.Assertions.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class ExcellencePodiumTest {
    private static Map<String,Object> candidate(long id,long rank,String cycle) {
        return Map.of("teacher_id",id,"rank",rank,"cycle_code",cycle);
    }
    private final List<Map<String,Object>> ranking=List.of(candidate(1,1,"CO"),candidate(2,1,"CO"),
        candidate(3,2,"CO"),candidate(4,3,"CO"),candidate(5,1,"LY"),
        Map.of("teacher_id",6L,"cycle_code","CO"));
    @Test void letsAdminResolveTiesButDoesNotSkipBetterCandidates() {
        Set<Object> chosen=new HashSet<>();
        assertThrows(ResponseStatusException.class,()->ExcellencePodium.select(ranking,"CO","teacher_id",3L,chosen));
        assertEquals(2L,ExcellencePodium.select(ranking,"CO","teacher_id",2L,chosen).get("teacher_id"));
        assertThrows(ResponseStatusException.class,()->ExcellencePodium.select(ranking,"CO","teacher_id",2L,chosen));
        assertThrows(ResponseStatusException.class,()->ExcellencePodium.select(ranking,"CO","teacher_id",3L,chosen));
        assertEquals(1L,ExcellencePodium.select(ranking,"CO","teacher_id",1L,chosen).get("teacher_id"));
        assertEquals(3L,ExcellencePodium.select(ranking,"CO","teacher_id",3L,chosen).get("teacher_id"));
    }
    @Test void rejectsAnotherCycleAndIneligibleCandidates() {
        assertThrows(ResponseStatusException.class,()->ExcellencePodium.select(ranking,"CO","teacher_id",5L,new HashSet<>()));
        assertThrows(ResponseStatusException.class,()->ExcellencePodium.select(ranking,"CO","teacher_id",6L,new HashSet<>()));
    }
}
