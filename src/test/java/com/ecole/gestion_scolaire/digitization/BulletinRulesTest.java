package com.ecole.gestion_scolaire.digitization;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.ecole.gestion_scolaire.digitization.BulletinRules.*;

class BulletinRulesTest {
 private static Mark mark(String c,String v){return new Mark(c,c,new BigDecimal(v),new BigDecimal("20"),"GRADED");}
 private static Rule rule(String k){return new Rule(k,k,BigDecimal.ONE,true,k.equals("sport"));}
 @Test void formulaeMatchCalculator(){
  var core=List.of(mark("01","12"),mark("03","14"),mark("09","16"));
  assertEquals(new BigDecimal("15.00"),round(subjectAverage("2AM",rule("math"),core,"AUTO").average()));
  assertEquals(new BigDecimal("14.50"),round(subjectAverage("2AS-SE",rule("math"),core,"AUTO").average()));
  var tp=new ArrayList<>(core);tp.add(mark("02","18"));tp.add(mark("04","10"));
  assertEquals(new BigDecimal("14.80"),round(subjectAverage("2AS-SE",rule("math"),tp,"AUTO").average()));
  assertEquals(new BigDecimal("14.00"),round(subjectAverage("3AP",rule("fr"),core,"AUTO").average()));
  assertEquals(new BigDecimal("16.00"),round(subjectAverage("3AP",rule("math"),core,"AUTO").average()));
 }
 @Test void missingZeroAbsenceExemptionAndScale(){
  var zero=List.of(mark("01","0"),mark("03","0"),mark("09","0"));
  assertEquals(new BigDecimal("0.00"),round(subjectAverage("2AM",rule("math"),zero,"AUTO").average()));
  var missing=List.of(mark("01","12"),mark("03","14"),new Mark("09","",null,new BigDecimal("20"),"MISSING"));
  assertEquals("MISSING_MARK",subjectAverage("2AM",rule("math"),missing,"AUTO").status());
  var absent=List.of(mark("01","12"),mark("03","14"),new Mark("09","",null,new BigDecimal("20"),"ABSENT"));
  assertEquals("ABSENT",subjectAverage("2AM",rule("math"),absent,"AUTO").status());
  var exempt=List.of(new Mark("09","",null,new BigDecimal("20"),"EXEMPT"));
  assertTrue(subjectAverage("2AM",rule("sport"),exempt,"AUTO").exempt());
  assertTrue(!subjectAverage("2AM",rule("sport"),exempt,"REQUIRED").exempt());
  assertEquals("DESCRIPTIVE",subjectAverage("1AP",rule("ar"),zero,"AUTO").status());
  var scaled=List.of(new Mark("09","",new BigDecimal("7.5"),BigDecimal.TEN,"GRADED"));
  assertEquals(new BigDecimal("15.00"),round(subjectAverage("3AP",rule("math"),scaled,"AUTO").average()));
  assertTrue(subjectAverage("2AM",rule("math"),List.of(),"EXEMPT").exempt());
 }
 @Test void profileAndLabels(){
  assertEquals("3AS-GE",profile("ثالثة ثانوي تسيير واقتصاد"));
  assertEquals("1AS-S",profile("أولى ثانوي علوم وتكنولوجيا"));
  assertEquals("sport",subject("التربية البدنية والرياضية"));
  assertEquals("art",subject("الرسم"));
  assertEquals("phys",subject("العلوم الفيزيائية"));
  assertEquals(new BigDecimal("6"),PROFILES.get("3AS-GE").get("account"));
  assertEquals(new BigDecimal("3"),bonusPoints(new Result(new BigDecimal("13"),"BONUS",false)));
 }
}
