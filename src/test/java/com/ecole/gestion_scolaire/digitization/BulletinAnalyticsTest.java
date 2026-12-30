package com.ecole.gestion_scolaire.digitization;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BulletinAnalyticsTest {
    private static BigDecimal n(String value){return new BigDecimal(value);}
    private static Map<String,Object> m(Object... kv){var r=new LinkedHashMap<String,Object>();for(int i=0;i<kv.length;i+=2)r.put(kv[i].toString(),kv[i+1]);return r;}
    private static Map<String,Object> cell(String mark,String max,String status){return m("score",n(mark),"max_score",n(max),"mark_status",status);}
    private static Map<String,Object> subject(String key,String avg,int coefficient){
        return m("key",key,"subject",key,"included",true,"exempt",false,"coefficient",coefficient,
            "average",avg==null?null:n(avg),"status",avg==null?"MISSING":"CALCULATED");
    }
    private static Map<String,Object> report(long year,int term,String profile,String avg,boolean complete,List<Map<String,Object>> subjects){
        return m("schoolYearId",year,"term",term,"profile",profile,"className","2AS","generalAverage",avg==null?null:n(avg),
            "complete",complete,"coefficientsConfirmed",true,"coefficientTotal",5,"subjects",subjects);
    }
    @SuppressWarnings("unchecked") private static Map<String,Object> row(Map<String,Object> r,String key){return (Map<String,Object>)r.get(key);}
    @SuppressWarnings("unchecked") private static List<Map<String,Object>> rows(Map<String,Object> r,String key){return (List<Map<String,Object>>)r.get(key);}

    @Test void confirmedAnalysisUsesPublishedAveragesWeightsScalesAndHistory(){
        var math=subject("math","8",4);math.put("exam",cell("6","20","GRADED"));math.put("controlContinuous",cell("7","10","GRADED"));
        math.put("tests",List.of(cell("0","10","GRADED"),cell("10","10","MISSING")));
        var french=subject("fr","16",1);
        var excluded=subject("sport","20",1);excluded.put("exempt",true);
        var bonus=subject("project","18",1);
        var current=report(1,2,"2AS-SE","9.60",true,List.of(math,french,excluded,bonus));
        var prev=report(1,1,"2AS-SE","9.00",true,List.of(subject("math","7",4),subject("fr","17",1)));
        var future=report(1,3,"2AS-SE","12.00",true,List.of(subject("math","10",4),subject("fr","20",1)));
        var otherYear=report(2,1,"2AS-SE","3.00",true,List.of(subject("math","3",4),subject("fr","3",1)));
        var a=BulletinAnalytics.analyze(current,List.of(prev,current,future,otherYear));
        assertEquals(n("9.60"),a.get("generalAverage"));
        assertEquals(n("0.60"),row(a,"trend").get("change"));
        assertEquals(2,rows(a,"history").size());
        var first=rows(a,"subjectScores").get(0);
        assertEquals(n("14.00"),first.get("controlContinuous"));
        assertEquals(n("0.00"),first.get("testsAverage"));
        assertEquals(n("-8.00"),first.get("examVsContinuous"));
        assertEquals(n("1.60"),first.get("estimatedGeneralGain"));
        assertEquals(n("1.00"),first.get("change"));
        assertEquals(n("10.00"),first.get("suggestedTarget"));
        assertEquals("math",rows(a,"progressBySubject").get(0).get("key"));
        assertEquals("fr",rows(a,"declineBySubject").get(0).get("key"));
        assertEquals(2,rows(rows(a,"subjectHistory").get(0),"points").size());
        assertEquals("math",rows(a,"priorities").get(0).get("key"));
        assertEquals("fr",rows(a,"strengths").get(0).get("key"));
        assertEquals(2,row(a,"coverage").get("availableSubjects"));
        assertEquals(1,row(a,"coverage").get("exemptSubjects"));
        assertEquals(1,row(a,"coverage").get("bonusSubjects"));
        assertTrue(rows(a,"recommendations").stream().anyMatch(x->"EXAM_GAP".equals(x.get("code"))));
        assertEquals(n("9.60"),current.get("generalAverage")); // Pure analysis, no mutation.
    }
    @Test void neverInventsAverageOrTrendForIncompleteOrUncomparableBulletin(){
        var incomplete=report(1,2,"2AS-SE",null,false,List.of(subject("math","0",4),subject("fr",null,1)));
        var a=BulletinAnalytics.analyze(incomplete,List.of(incomplete));
        assertEquals("PARTIAL",a.get("status"));
        assertNull(a.get("generalAverage"));
        assertEquals(n("0.00"),rows(a,"priorities").get(0).get("average"));
        assertEquals(1,row(a,"coverage").get("missingSubjects"));
        assertEquals(false,row(a,"scenario").get("available"));
        assertNull(rows(a,"subjectScores").get(0).get("estimatedGeneralGain"));
        var current=report(1,2,"2AS-SE","10.00",true,List.of(subject("math","10",4),subject("fr","10",1)));
        var prior=report(1,1,"2AS-SE","12.00",true,List.of(subject("math","12",3),subject("fr","12",2)));
        a=BulletinAnalytics.analyze(current,List.of(current,prior));
        assertNull(row(a,"trend").get("change"));
        assertEquals(false,row(a,"trend").get("comparable"));
        var duplicate=report(1,1,"2AS-SE","13.00",true,List.of(subject("math","13",4),subject("fr","13",1)));
        a=BulletinAnalytics.analyze(current,List.of(current,prior,duplicate));
        assertEquals(1,rows(a,"history").size());assertEquals(true,row(a,"trend").get("ambiguousHistory"));
    }
    @Test void descriptiveBulletinDoesNotGenerateNumericalAdvice(){
        var r=report(1,1,"1AP",null,false,List.of(subject("ar","6",1)));
        var a=BulletinAnalytics.analyze(r,List.of(r));
        assertEquals("DESCRIPTIVE",a.get("status"));assertEquals(0,rows(a,"priorities").size());
        assertNull(rows(a,"subjectScores").get(0).get("average"));assertEquals("DESCRIPTIVE",rows(a,"recommendations").get(0).get("code"));
    }
}
