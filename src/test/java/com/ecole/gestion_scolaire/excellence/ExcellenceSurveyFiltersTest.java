package com.ecole.gestion_scolaire.excellence;
import org.junit.jupiter.api.Test;
import java.util.*;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class ExcellenceSurveyFiltersTest {
    @Test void validatesAndBindsSnapshotFilters(){
        var f=new ExcellenceSurveyFilters("CO",3L,19L,2L,"ALL","PARENT");
        assertEquals("TEACHING",f.category());assertEquals(true,f.teaching());assertEquals(false,f.services());
        var args=new ArrayList<Object>();
        assertEquals(" AND ec.cycle_code=? AND ec.class_id=?",f.classWhere(args));
        assertEquals(" AND q.teacher_id=? AND q.subject_id=?",f.questionWhere(args));
        assertEquals(" AND m.question_id IS NOT NULL",f.categoryWhere(args));
        assertEquals(List.of("CO",3L,19L,2L),args);
    }
    @Test void serviceFiltersAreBoundAndDoNotIncludeTeaching(){
        var f=new ExcellenceSurveyFilters(null,null,null,null,"CANTEEN",null);
        assertEquals(false,f.teaching());assertEquals(true,f.services());
        var args=new ArrayList<Object>();
        assertEquals(" AND m.service_code=?",f.categoryWhere(args));assertEquals(List.of("CANTEEN"),args);
    }
    @Test void rejectsConflictingOrUnknownFilters(){
        assertThrows(ResponseStatusException.class,()->new ExcellenceSurveyFilters(null,null,1L,null,"CANTEEN",null));
        assertThrows(ResponseStatusException.class,()->new ExcellenceSurveyFilters(null,null,null,null,"BAD",null));
        assertThrows(ResponseStatusException.class,()->new ExcellenceSurveyFilters(null,null,null,null,"ALL","ADMIN"));
        assertThrows(ResponseStatusException.class,()->new ExcellenceSurveyFilters("BAD",null,null,null,null,null));
    }
}
