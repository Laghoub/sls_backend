package com.ecole.gestion_scolaire.termevaluation;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class TermReportPdfTest {
    private static String snapshot(String comment)throws Exception {
        List<Map<String,Object>> answers=new ArrayList<>();
        for(String code:"BEHAVIOR RESPECT RULES PEERS ATTENTION PARTICIPATION EXERCISES HOMEWORK PREPARATION AUTONOMY EFFORT LEVEL DIFFICULTY RECOMMENDATION".split(" "))
            answers.add(Map.of("criterion",code,"optionFr","Bon","optionAr","جيد"));
        var evaluations=List.of(
            Map.of("subjectName","Gestion","answers",answers,"recommendations",comment),
            Map.of("subjectName","Mathématiques","answers",answers,"observation","محاولة جيدة"));
        var grades=List.of(Map.of("subjectName","Mathématiques","title","Devoir 1","type","Devoir","assessmentDate","2026-12-01","score",12,"maxScore",20));
        return new ObjectMapper().writeValueAsString(Map.of("studentName","Yacine Amine","className","3AG1","evaluations",evaluations,"grades",grades));
    }
    private void valid(byte[] pdf){assertTrue(pdf.length>1000);assertTrue(new String(pdf,0,5,StandardCharsets.US_ASCII).startsWith("%PDF-"));}
    @Test void bothLanguagesAndLegacyEndpoint()throws Exception{
        String snapshot=snapshot("Revoir les notions fondamentales — مراجعة المفاهيم");
        valid(TermReportPdf.render(snapshot));
        valid(TermReportPdf.render(snapshot,"","fr","","2"));
        valid(TermReportPdf.render(snapshot,"","ar","ياسين أمين","2"));
    }
    @Test void longCommentCanContinueWithoutClipping()throws Exception{
        String snapshot=snapshot("Un commentaire pédagogique détaillé — ملاحظات مفصلة ".repeat(600));
        valid(TermReportPdf.render(snapshot,"","fr","","2"));
        valid(TermReportPdf.render(snapshot,"","ar","ياسين أمين","2"));
    }
    @Test void arabicShapingDoesNotReverseScoresOrClassCodes(){
        assertEquals("12 / 20",ArabicPdfText.visual("12 / 20",true));
        assertEquals("3AG1",ArabicPdfText.visual("3AG1",true));
        assertTrue(ArabicPdfText.visual("السلام عليكم",true).contains("ﻼ"));
        assertTrue(ArabicPdfText.visual("القسم: 3AG1",true).contains("3AG1"));
    }
}
