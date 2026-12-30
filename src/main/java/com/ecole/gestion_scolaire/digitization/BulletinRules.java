package com.ecole.gestion_scolaire.digitization;

import java.math.*;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

/** Rules ported from the user's validated Sciences et Lettres calculator, not a new official regulatory claim. */
public final class BulletinRules {
 private BulletinRules() {}
 public static final Map<String,Map<String,BigDecimal>> PROFILES;
 public static final Map<String,String> LABELS;
 static {
  var profiles=new LinkedHashMap<String,Map<String,BigDecimal>>();
  profiles.put("1AS-S", coefficients("ar:3","math:5","nat:4","phys:4","fr:2","en:2","hist:2","islam:2","it:2","tech:2","sport:1"));
  profiles.put("1AS-L", coefficients("ar:5","math:2","nat:2","phys:2","fr:3","en:3","hist:3","islam:2","it:1","sport:1"));
  profiles.put("2AS-SE", coefficients("ar:2","fr:2","en:2","hist:2","islam:2","sport:1","math:5","nat:6","phys:5"));
  profiles.put("2AS-M", coefficients("ar:2","fr:2","en:2","hist:2","islam:2","sport:1","math:7","nat:2","phys:6"));
  profiles.put("2AS-TM", coefficients("ar:2","fr:2","en:2","hist:2","islam:2","sport:1","math:6","phys:5","tech:6"));
  profiles.put("2AS-GE", coefficients("ar:2","fr:2","en:2","hist:3","islam:2","sport:1","math:3","account:5","eco:4","law:2"));
  profiles.put("2AS-LP", coefficients("ar:5","math:2","nat:2","phys:2","fr:3","en:3","hist:4","islam:2","philo:5","sport:1"));
  profiles.put("2AS-LE", coefficients("ar:4","math:2","fr:4","en:4","lang3:4","hist:4","islam:2","sport:1"));
  profiles.put("3AS-SE", coefficients("ar:3","fr:2","en:2","hist:2","islam:2","sport:1","math:5","nat:6","phys:5","philo:2"));
  profiles.put("3AS-M", coefficients("ar:3","fr:2","en:2","hist:2","islam:2","sport:1","math:7","nat:2","phys:6","philo:2"));
  profiles.put("3AS-TM", coefficients("ar:3","fr:2","en:2","hist:2","islam:2","sport:1","math:6","phys:6","tech:7","philo:2"));
  profiles.put("3AS-GE", coefficients("ar:3","fr:2","en:2","hist:4","islam:2","sport:1","math:5","account:6","eco:5","law:2","philo:2"));
  profiles.put("3AS-LP", coefficients("ar:6","math:2","fr:3","en:3","hist:4","islam:2","philo:6","sport:1"));
  profiles.put("3AS-LE", coefficients("ar:5","math:2","fr:5","en:5","lang3:4","hist:2","islam:2","philo:2","sport:1"));
  profiles.put("1AM", coefficients("ar:3","math:2","fr:1","en:1","nat:1","phys:1","hist:2","islam:1","civil:1","it:1","sport:1"));
  profiles.put("2AM", coefficients("ar:3","math:3","fr:2","en:2","nat:2","phys:2","hist:2","islam:1","civil:1","it:1","sport:1"));
  profiles.put("3AM", coefficients("ar:3","math:3","fr:2","en:2","nat:2","phys:2","hist:2","islam:1","civil:1","it:1","sport:1"));
  profiles.put("4AM", coefficients("ar:5","math:4","fr:3","en:3","nat:2","phys:1","hist:3","islam:1","civil:1","it:1","sport:1"));
  profiles.put("1AP", coefficients());
  profiles.put("2AP", coefficients("ar:1","math:1","islam:1","civil:1"));
  profiles.put("3AP", coefficients("ar:1","math:1","fr:1","nat:1","islam:1","civil:1"));
  profiles.put("4AP", coefficients("ar:1","math:1","en:1","nat:1","islam:1","civil:1","hist:1"));
  profiles.put("5AP", coefficients("ar:1","math:1","fr:1","en:1","nat:1","islam:1","civil:1","hist:1"));
  PROFILES=Collections.unmodifiableMap(profiles);
  var labels=new LinkedHashMap<String,String>();
  labels.put("ar","Langue arabe");
  labels.put("fr","Français");
  labels.put("en","Anglais");
  labels.put("math","Mathématiques");
  labels.put("nat","Sciences naturelles");
  labels.put("phys","Physique");
  labels.put("hist","Histoire-géographie");
  labels.put("islam","Sciences islamiques");
  labels.put("civil","Éducation civique");
  labels.put("it","Informatique");
  labels.put("tech","Technologie / Génie");
  labels.put("sport","Éducation physique");
  labels.put("art","Arts plastiques");
  labels.put("music","Éducation musicale");
  labels.put("tam","Tamazight");
  labels.put("philo","Philosophie");
  labels.put("account","Comptabilité et finance");
  labels.put("eco","Économie et management");
  labels.put("law","Droit");
  labels.put("lang3","3e langue étrangère");
  labels.put("project","Valorisation des projets");
  labels.put("read","Lecture");
  LABELS=Collections.unmodifiableMap(labels);
 }
 private static Map<String,BigDecimal> coefficients(String... entries){
  var m=new LinkedHashMap<String,BigDecimal>();for(String s:entries){var p=s.split(":");m.put(p[0],new BigDecimal(p[1]));}return Collections.unmodifiableMap(m);
 }
 private static final MathContext MC=MathContext.DECIMAL128;
 private static final BigDecimal TWO=BigDecimal.valueOf(2),TEN=BigDecimal.TEN,TWENTY=BigDecimal.valueOf(20);
 public static BigDecimal round(BigDecimal x){return x==null?null:x.setScale(2,RoundingMode.HALF_UP);}
 public static String norm(String text){
  return Normalizer.normalize(Objects.toString(text,""),Normalizer.Form.NFKD).toLowerCase(Locale.ROOT)
   .replaceAll("\\p{M}","").replace("ـ","").replaceAll("[أإآٱ]","ا").replace('ى','ي').replace('ة','ه')
   .replaceAll("[^\\p{L}\\p{N}]+"," ").trim();
 }
 private static final Map<String,Pattern> SUBJECTS;
 static {
  var p=new LinkedHashMap<String,Pattern>();
  p.put("project",Pattern.compile("مشاريع|مشروع|projet"));
  p.put("read",Pattern.compile("مطالع|قراءه|lecture"));
  p.put("account",Pattern.compile("محاسب|comptab"));
  p.put("eco",Pattern.compile("اقتصاد|مناجمنت|ماناجمنت|management|economie"));
  p.put("law",Pattern.compile("قانون|droit"));
  p.put("philo",Pattern.compile("فلسف|philosoph"));
  p.put("lang3",Pattern.compile("اسباني|الماني|ايطالي|اجنبيه\\s+(?:ال)?ثالث|(?:3e|3eme|troisieme)\\s+langue\\s+etrangere|espagnol|allemand|italien"));
  p.put("ar",Pattern.compile("عربي|ادب عربي|arabe"));p.put("fr",Pattern.compile("فرنسي|francais"));p.put("en",Pattern.compile("انجليز|انقليز|انكليز|anglais"));
  p.put("tam",Pattern.compile("امازيغي|tamazight"));p.put("math",Pattern.compile("رياضيات|mathematique"));
  p.put("nat",Pattern.compile("طبيعه|طبيعي|علوم الحياه|sciences naturelles"));
  p.put("phys",Pattern.compile("فيزيا|physique"));p.put("hist",Pattern.compile("تاريخ|جغراف|histoire|geographie"));
  p.put("islam",Pattern.compile("اسلام|islam"));p.put("civil",Pattern.compile("مدني|civique"));
  p.put("it",Pattern.compile("اعلام الي|معلوماتي|informatique"));p.put("tech",Pattern.compile("تكنولوج|هندسه|genie|technologie"));
  p.put("sport",Pattern.compile("بدني|رياضيه|physique et sportive|sport"));
  p.put("music",Pattern.compile("موسيق|musique"));p.put("art",Pattern.compile("تشكيلي|فني|رسم|art plastique|dessin"));
  SUBJECTS=Collections.unmodifiableMap(p);
 }
 public static String subject(String label){
  String n=norm(label);
  // PE is checked first so that French "éducation physique" is never classified as physics.
  if(SUBJECTS.get("sport").matcher(n).find() && !n.contains("رياضيات"))return "sport";
  for(var p:SUBJECTS.entrySet())if(p.getValue().matcher(n).find())return p.getKey();
  return "unknown:"+n;
 }
 public static String profile(String label){
  String n=norm(label);int i=n.contains("اول")?1:n.contains("ثاني")?2:n.contains("ثالث")?3:n.contains("رابع")?4:n.contains("خامس")?5:0;
  if(i==0){var m=Pattern.compile("^([1-5])(?:\\s|a)").matcher(n);if(m.find())i=Integer.parseInt(m.group(1));}
  if(i==0)return "custom";
  if(n.contains("متوسط")||n.matches(".*\\bam\\b.*"))return i+"AM";
  if(n.contains("ابتداي")||n.contains("ابتدائي")||n.matches(".*\\bap\\b.*"))return i+"AP";
  if(n.contains("ثانوي")||n.matches(".*\\bas\\b.*")){
   String f=n.matches(".*(تسيير|اقتصاد|gestion).*")?"GE":n.matches(".*(تقني|technique).*")?"TM":n.matches(".*(لغات|langues).*")?"LE":n.matches(".*(فلسف|philo).*")?"LP":n.matches(".*(علوم تجريبي|experimentales).*")?"SE":n.matches(".*(رياضيات|math).*")?"M":n.matches(".*(اداب|lettres).*")?(i==1?"L":"LP"):n.matches(".*(علوم|scienc).*")?(i==1?"S":"SE"):null;
   if(f!=null)return i+"AS-"+f;
  }
  return "custom";
 }
 public static String cycle(String profile){return profile.contains("AS")?"high":profile.contains("AM")?"middle":profile.contains("AP")?"primary":"unknown";}
 public static boolean bonus(String key){return "project".equals(key)||"read".equals(key);}
 public record Mark(String code,String label,BigDecimal score,BigDecimal maxScore,String status){
  BigDecimal normalized(){return score!=null&&maxScore!=null&&maxScore.signum()>0&&score.signum()>=0&&score.compareTo(maxScore)<=0&&"GRADED".equals(status)?score.multiply(TWENTY,MC).divide(maxScore,MC):null;}
 }
 public record Rule(String key,String label,BigDecimal coefficient,boolean included,boolean blankExempt){}
 public record Result(BigDecimal average,String status,boolean exempt){}
 public static Result subjectAverage(String profile,Rule rule,List<Mark> marks,String choice){
  if("1AP".equals(profile))return new Result(null,"DESCRIPTIVE",false);
  if(!rule.included())return new Result(null,"NOT_INCLUDED",false);
  if("EXEMPT".equals(choice)&&!bonus(rule.key()))return new Result(null,"EXEMPT",true);
  if(marks==null||marks.isEmpty())return new Result(null,"MISSING_SUBJECT",false);
  Map<String,Mark> by=new LinkedHashMap<>();for(var mark:marks){if(by.put(mark.code(),mark)!=null)return new Result(null,"CONFLICT",false);}
  if(bonus(rule.key())){
   Mark m=marks.stream().filter(x->!"MISSING".equals(x.status())).findFirst().orElse(marks.get(0));
   return new Result(m.normalized(),m.normalized()!=null?"BONUS":m.status(),false);
  }
  var nonblank=marks.stream().filter(m->!"MISSING".equals(m.status())).toList();
  if(!"REQUIRED".equals(choice)&&((!nonblank.isEmpty()&&nonblank.stream().allMatch(m->"EXEMPT".equals(m.status())))||(nonblank.isEmpty()&&rule.blankExempt())))return new Result(null,"EXEMPT",true);
  String cycle=cycle(profile);if("unknown".equals(cycle))return new Result(null,"UNKNOWN_CYCLE",false);
  var codes=new ArrayList<String>();boolean languages=Set.of("ar","fr","en","tam").contains(rule.key());
  var tests=List.of("03","04").stream().filter(by::containsKey).toList();
  if(cycle.equals("primary")){if(languages)codes.add("01");codes.add("09");}
  else {if(tests.isEmpty())return new Result(null,"MISSING_TEST_COLUMN",false);codes.add("01");codes.addAll(tests);codes.add("09");if(by.containsKey("02"))codes.add("02");}
  if(codes.stream().anyMatch(k->by.containsKey(k)&&"ABSENT".equals(by.get(k).status())))return new Result(null,"ABSENT",false);
  if(codes.stream().anyMatch(k->by.containsKey(k)&&"EXEMPT".equals(by.get(k).status())))return new Result(null,"PARTIAL_EXEMPTION",false);
  if(codes.stream().anyMatch(k->!by.containsKey(k)||by.get(k).normalized()==null))return new Result(null,"MISSING_MARK",false);
  BigDecimal exam=by.get("09").normalized();
  if(cycle.equals("primary"))return new Result(languages?by.get("01").normalized().add(exam,MC).divide(TWO,MC):exam,"CALCULATED",false);
  BigDecimal cc=by.get("01").normalized(),test=tests.stream().map(k->by.get(k).normalized()).reduce(BigDecimal.ZERO,(a,b)->a.add(b,MC)).divide(BigDecimal.valueOf(tests.size()),MC);
  BigDecimal average;
  if(cycle.equals("middle"))average=cc.add(test,MC).divide(TWO,MC).add(exam.multiply(TWO,MC),MC).divide(BigDecimal.valueOf(3),MC);
  else {BigDecimal num=cc.add(test,MC).add(exam.multiply(TWO,MC),MC);if(by.containsKey("02"))num=num.add(by.get("02").normalized(),MC);average=num.divide(BigDecimal.valueOf(by.containsKey("02")?5:4),MC);}
  return new Result(average,"CALCULATED",false);
 }
 public static BigDecimal bonusPoints(Result r){return r.average()==null?BigDecimal.ZERO:r.average().subtract(TEN).max(BigDecimal.ZERO);}
}
