package com.ecole.gestion_scolaire.digitization;

import com.ecole.gestion_scolaire.common.exception.BusinessRuleException;
import com.ecole.gestion_scolaire.common.exception.ResourceNotFoundException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.*;
import java.util.*;
import static com.ecole.gestion_scolaire.digitization.BulletinRules.*;

@Service
public class BulletinService {
 private final JdbcTemplate db;private final OfficialGradeService grades;
 public BulletinService(JdbcTemplate db,OfficialGradeService grades){this.db=db;this.grades=grades;}
 public record Configuration(String profile,Boolean roundSubject,Boolean includeBonus,Boolean bonusBlankZero,List<Rule> subjects,Boolean confirmed){}
 public record Dispense(String subjectKey,String choice,Boolean confirmed){}
 private record Config(String profile,boolean roundSubject,boolean includeBonus,boolean bonusBlankZero,boolean confirmed,Map<String,Rule> rules){}
 private static Map<String,Object> map(Object... args){var m=new LinkedHashMap<String,Object>();for(int i=0;i<args.length;i+=2)m.put((String)args[i],args[i+1]);return m;}
 private static String text(Map<String,Object> m,String k){return Objects.toString(m.get(k),null);}
 private static long id(Map<String,Object> m,String k){return ((Number)m.get(k)).longValue();}
 private static BigDecimal dec(Object x){return x==null?null:new BigDecimal(x.toString());}
 private static boolean yes(Object x){return Boolean.TRUE.equals(x);}
 private static final MathContext MC=MathContext.DECIMAL128;
 private static void term(int t){if(t<1||t>3)throw new BusinessRuleException("Trimestre invalide.");}
 private static void page(int p,int s){if(p<0||p>100000||s<1||s>100)throw new BusinessRuleException("Pagination invalide.");}
 private static String clean(String s,int max,String label){try{return DigitizationFiles.clean(s,max,label,true);}catch(IllegalArgumentException ex){throw new BusinessRuleException(ex.getMessage());}}
 private Map<String,Object> cls(long c){return db.queryForList("""
  SELECT d.id,d.school_year_id,d.class_label,d.stream_label,d.class_group_id,cg.name AS class_name
  FROM digitization_class d LEFT JOIN class_group cg ON cg.id=d.class_group_id WHERE d.id=?
  """,c).stream().findFirst().orElseThrow(()->new ResourceNotFoundException("Classe officielle introuvable."));}
 private List<Map<String,Object>> references(long c,int t){return db.queryForList("SELECT official_subject_code,subject_label FROM digitization_subject_ref WHERE external_class_id=? AND term=? ORDER BY subject_label,id",c,t);}
 private Config existing(long c,int t){
  var rows=db.queryForList("SELECT * FROM digitization_bulletin_config WHERE external_class_id=? AND term=?",c,t);if(rows.isEmpty())return null;
  var x=rows.get(0);var m=new LinkedHashMap<String,Rule>();
  for(var r:db.queryForList("SELECT * FROM digitization_bulletin_subject WHERE external_class_id=? AND term=? ORDER BY label,subject_key",c,t)){
   String key=text(r,"subject_key");m.put(key,new Rule(key,text(r,"label"),dec(r.get("coefficient")),yes(r.get("included")),yes(r.get("blank_exempt"))));
  }
  return new Config(text(x,"profile"),yes(x.get("round_subject")),yes(x.get("include_bonus")),yes(x.get("bonus_blank_zero")),true,m);
 }
 private Config defaults(String profile,Collection<String> labels){
  var rules=new LinkedHashMap<String,Rule>();
  for(var e:PROFILES.getOrDefault(profile,Map.of()).entrySet())rules.put(e.getKey(),new Rule(e.getKey(),LABELS.get(e.getKey()),e.getValue(),true,"sport".equals(e.getKey())));
  for(String raw:labels){String key=subject(raw);if(rules.containsKey(key))continue;
   BigDecimal coef=null;
   if(profile.contains("AS")){if(key.equals("art"))coef=BigDecimal.ONE;if(key.equals("tam"))coef=BigDecimal.valueOf(2);}
   if(profile.contains("AM")&&Set.of("art","music","tam").contains(key))coef=BigDecimal.ONE;
   if(profile.contains("AP")&&Set.of("sport","art","music","tam","fr","en","nat").contains(key))coef=BigDecimal.ONE;
   rules.put(key,new Rule(key,LABELS.getOrDefault(key,raw),coef,true,key.equals("sport")));
  }
  return new Config(profile,false,true,false,false,rules);
 }
 private Config config(Map<String,Object> c,int t,Collection<String> labels){
  Config saved=existing(id(c,"id"),t);
  if(saved!=null)return saved;
  return defaults(profile(text(c,"class_label")+" "+Objects.toString(c.get("stream_label"),"")),labels);
 }
 private Map<String,Object> configResponse(Config c){return map("profile",c.profile(),"roundSubject",c.roundSubject(),"includeBonus",c.includeBonus(),"bonusBlankZero",c.bonusBlankZero(),"confirmed",c.confirmed(),"subjects",c.rules().values(),"availableProfiles",PROFILES.keySet());}
 @Transactional(readOnly=true)
 public Map<String,Object> configuration(long c,int t,String selectedProfile){
  term(t);var cl=cls(c);var labels=references(c,t).stream().map(r->text(r,"subject_label")).toList();
  if(selectedProfile!=null){if(!PROFILES.containsKey(selectedProfile))throw new BusinessRuleException("Profil inconnu.");return configResponse(defaults(selectedProfile,labels));}
  var saved=config(cl,t,labels);
  if(saved.confirmed()){
   var expected=defaults(saved.profile(),labels);var extended=new LinkedHashMap<>(saved.rules());
   for(var e:expected.rules().entrySet())extended.putIfAbsent(e.getKey(),e.getValue());
   if(extended.size()!=saved.rules().size())return configResponse(new Config(saved.profile(),saved.roundSubject(),saved.includeBonus(),saved.bonusBlankZero(),false,extended));
  }
  return configResponse(saved);
 }
 @Transactional
 public Map<String,Object> configure(long c,int t,Configuration input,String actor){
  term(t);var cl=cls(c);
  if(input==null||!yes(input.confirmed())||!PROFILES.containsKey(input.profile())||input.subjects()==null||input.subjects().size()>150)throw new BusinessRuleException("Choisissez le niveau et la filière, puis confirmez les coefficients.");
  db.execute("LOCK TABLE digitization_identity IN SHARE ROW EXCLUSIVE MODE");
  var required=defaults(input.profile(),references(c,t).stream().map(r->text(r,"subject_label")).toList());
  var rules=new LinkedHashMap<String,Rule>();
  for(var r:input.subjects()){
   if(r==null||r.key()==null||!required.rules().containsKey(r.key()))throw new BusinessRuleException("Matière inconnue dans la configuration. Actualisez le référentiel.");
   if(r.included()&&!bonus(r.key())&&!input.profile().equals("1AP")&&(r.coefficient()==null||r.coefficient().signum()<=0||r.coefficient().compareTo(BigDecimal.valueOf(100))>0))throw new BusinessRuleException("Coefficient positif obligatoire pour "+r.label()+".");
   if(r.coefficient()!=null&&(r.coefficient().signum()<=0||r.coefficient().scale()>3||r.coefficient().compareTo(BigDecimal.valueOf(100))>0))throw new BusinessRuleException("Coefficient invalide.");
   if(rules.put(r.key(),r)!=null)throw new BusinessRuleException("Matière dupliquée.");
  }
  if(!rules.keySet().containsAll(required.rules().keySet()))throw new BusinessRuleException("Toutes les matières doivent être renseignées, même les matières exclues.");
  if(!input.profile().equals("1AP")&&rules.values().stream().noneMatch(r->r.included()&&!bonus(r.key())))throw new BusinessRuleException("Aucune matière incluse.");
  db.update("""
   INSERT INTO digitization_bulletin_config(external_class_id,term,profile,round_subject,include_bonus,bonus_blank_zero,confirmed_by)
   VALUES(?,?,?,?,?,?,?) ON CONFLICT(external_class_id,term) DO UPDATE SET profile=EXCLUDED.profile,round_subject=EXCLUDED.round_subject,
    include_bonus=EXCLUDED.include_bonus,bonus_blank_zero=EXCLUDED.bonus_blank_zero,confirmed_by=EXCLUDED.confirmed_by,confirmed_at=now()
   """,c,t,input.profile(),yes(input.roundSubject()),!Boolean.FALSE.equals(input.includeBonus()),yes(input.bonusBlankZero()),clean(actor,150,"Utilisateur"));
  for(var r:rules.values())db.update("""
   INSERT INTO digitization_bulletin_subject(external_class_id,term,subject_key,label,coefficient,included,blank_exempt)
    VALUES(?,?,?,?,?,?,?) ON CONFLICT(external_class_id,term,subject_key) DO UPDATE SET label=EXCLUDED.label,
    coefficient=EXCLUDED.coefficient,included=EXCLUDED.included,blank_exempt=EXCLUDED.blank_exempt
   """,c,t,r.key(),clean(r.label(),200,"Matière"),r.coefficient(),r.included(),r.blankExempt());
  for(var old:db.queryForList("SELECT subject_key FROM digitization_bulletin_subject WHERE external_class_id=? AND term=?",c,t)){
   String k=text(old,"subject_key");if(!rules.containsKey(k)){
    if(Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM digitization_bulletin_dispense WHERE external_class_id=? AND term=? AND subject_key=?)",Boolean.class,c,t,k)))throw new BusinessRuleException("Retirez les dispenses manuelles de la matière avant de changer de profil.");
    db.update("DELETE FROM digitization_bulletin_subject WHERE external_class_id=? AND term=? AND subject_key=?",c,t,k);
   }
  }
  db.update("INSERT INTO digitization_event(event_type,entity_id,actor,reason) VALUES('BULLETIN_CONFIG_CONFIRMED',?,?,?)",c,actor,"Trimestre "+t+" · "+input.profile());
  return configResponse(existing(c,t));
 }
 @Transactional
 public Map<String,Object> dispense(long roster,int t,Dispense req,String actor){
  term(t);if(req==null||!yes(req.confirmed())||req.choice()==null||!Set.of("AUTO","EXEMPT","REQUIRED").contains(req.choice())||req.subjectKey()==null||bonus(req.subjectKey()))throw new BusinessRuleException("Confirmez une dispense de matière valide.");
  db.execute("LOCK TABLE digitization_identity IN SHARE ROW EXCLUSIVE MODE");
  var r=db.queryForList("SELECT external_class_id,identity_id FROM digitization_roster WHERE id=?",roster).stream().findFirst().orElseThrow(()->new ResourceNotFoundException("Élève introuvable."));
  long c=id(r,"external_class_id"),identity=id(r,"identity_id");var cfg=existing(c,t);
  if(cfg==null||!cfg.rules().containsKey(req.subjectKey()))throw new BusinessRuleException("Confirmez d'abord les matières et coefficients de la classe.");
  if(req.choice().equals("AUTO"))db.update("DELETE FROM digitization_bulletin_dispense WHERE external_class_id=? AND term=? AND identity_id=? AND subject_key=?",c,t,identity,req.subjectKey());
  else db.update("""
   INSERT INTO digitization_bulletin_dispense(external_class_id,term,identity_id,subject_key,choice) VALUES(?,?,?,?,?)
   ON CONFLICT(external_class_id,term,identity_id,subject_key) DO UPDATE SET choice=EXCLUDED.choice
   """,c,t,identity,req.subjectKey(),req.choice());
  db.update("INSERT INTO digitization_event(event_type,entity_id,actor,reason) VALUES('BULLETIN_DISPENSE',?,?,?)",roster,clean(actor,150,"Utilisateur"),"T"+t+" "+req.subjectKey()+" "+req.choice());
  return map("rosterId",roster,"subjectKey",req.subjectKey(),"choice",req.choice());
 }
 private Map<Long,Map<String,String>> dispenses(long c,int t){
  var result=new HashMap<Long,Map<String,String>>();
  for(var r:db.queryForList("SELECT identity_id,subject_key,choice FROM digitization_bulletin_dispense WHERE external_class_id=? AND term=?",c,t))result.computeIfAbsent(id(r,"identity_id"),k->new HashMap<>()).put(text(r,"subject_key"),text(r,"choice"));
  return result;
 }
 @SuppressWarnings("unchecked")
 private static List<Map<String,Object>> cells(Map<String,Object> r){return (List<Map<String,Object>>)r.getOrDefault("components",List.of());}
 private static List<Mark> marks(Map<String,Object> r){return cells(r).stream().map(x->new Mark(text(x,"component_code"),text(x,"label"),dec(x.get("score")),dec(x.get("max_score")),text(x,"mark_status"))).toList();}
 // A parent gets only the published revisions already authorized by the existing grade service.
 // Missing required subjects are shown as missing, never read from a draft to complete the report.
 private Map<String,Object> report(Map<String,Object> cl,int t,Config cfg,List<Map<String,Object>> rows,Map<String,String> choices){
  var by=new LinkedHashMap<String,List<Map<String,Object>>>();
  for(var row:rows)by.computeIfAbsent(subject(text(row,"official_subject")),k->new ArrayList<>()).add(row);
  var rules=new LinkedHashMap<>(cfg.rules());boolean unknown=false;
  for(var e:by.entrySet())if(!rules.containsKey(e.getKey())){
   unknown=true;rules.put(e.getKey(),new Rule(e.getKey(),LABELS.getOrDefault(e.getKey(),text(e.getValue().get(0),"official_subject")),null,true,false));
  }
  List<Map<String,Object>> detail=new ArrayList<>();BigDecimal num=BigDecimal.ZERO,den=BigDecimal.ZERO,bon=BigDecimal.ZERO;int missing=0,included=0;boolean bonusPending=false;
  for(var rule:rules.values()){
   var matches=by.getOrDefault(rule.key(),List.of());var components=matches.isEmpty()?List.<Map<String,Object>>of():cells(matches.get(0));
   var r=matches.size()>1?new Result(null,"CONFLICT",false):subjectAverage(cfg.profile(),rule,matches.isEmpty()?List.of():marks(matches.get(0)),choices.get(rule.key()));
   if(rule.included()){
    if(bonus(rule.key())){
     if(cycle(cfg.profile()).equals("high")&&cfg.includeBonus()){
      bon=bon.add(bonusPoints(r),MC);
      if(r.average()==null&&!(cfg.bonusBlankZero()&&Set.of("MISSING","MISSING_SUBJECT").contains(r.status())))bonusPending=true;
     }
    }else if(!r.exempt()){
     included++;if(r.average()==null||rule.coefficient()==null){missing++;}
     else{BigDecimal value=cfg.roundSubject()?round(r.average()):r.average();num=num.add(value.multiply(rule.coefficient(),MC),MC);den=den.add(rule.coefficient());}
    }
   }
   Map<String,Object> raw=matches.size()==1?matches.get(0):Map.of();var testCells=components.stream().filter(m->Set.of("03","04").contains(text(m,"component_code"))).toList();
   detail.add(map("key",rule.key(),"subject",rule.label(),"officialSubject",raw.get("official_subject"),"coefficient",rule.coefficient(),"included",rule.included(),"status",r.status(),"exempt",r.exempt(),
    "average",round(r.average()),"controlContinuous",component(components,"01"),"practicalOrOral",component(components,"02"),"tests",testCells,
    "exam",component(components,"09"),"components",components,"observation",raw.get("observation"),"advice",raw.get("advice"),
    "dispenseChoice",choices.getOrDefault(rule.key(),"AUTO")));
  }
  boolean complete=!cfg.profile().equals("1AP")&&!cycle(cfg.profile()).equals("unknown")&&included>0&&missing==0&&den.signum()>0&&!bonusPending&&!unknown;
  BigDecimal calculated=complete?round(num.add(bon,MC).divide(den,MC)):null;
  return map("externalClassId",id(cl,"id"),"schoolYearId",id(cl,"school_year_id"),"className",Objects.toString(cl.get("class_name"),text(cl,"class_label")),"term",t,
    "profile",cfg.profile(),"coefficientsConfirmed",cfg.confirmed(),"complete",complete,"status",cfg.profile().equals("1AP")?"DESCRIPTIVE":!complete?"INCOMPLETE":cfg.confirmed()?"CONFIRMED":"TO_CONFIRM",
    "generalAverage",cfg.confirmed()?calculated:null,"calculatedAverage",calculated,"partialAverage",den.signum()>0?round(num.divide(den,MC)):null,
    "coefficientTotal",den,"bonusPoints",round(bon),"missingSubjects",missing,"subjects",detail);
 }
 private static Map<String,Object> component(List<Map<String,Object>> rows,String code){return rows.stream().filter(r->code.equals(text(r,"component_code"))).findFirst().orElse(null);}
 @Transactional(readOnly=true)
 public List<Map<String,Object>> parent(String username,long student,Long year,Integer requestedTerm){
  if(requestedTerm!=null)term(requestedTerm);var published=grades.bulletinRowsForParent(username,student,year);
  var groups=new LinkedHashMap<String,List<Map<String,Object>>>();
  for(var row:published){int t=((Number)row.get("term")).intValue();groups.computeIfAbsent(id(row,"external_class_id")+":"+t,k->new ArrayList<>()).add(row);}
  var result=new ArrayList<Map<String,Object>>();
  for(var rows:groups.values()){
   var first=rows.get(0);long c=id(first,"external_class_id"),identity=id(first,"identity_id");int t=((Number)first.get("term")).intValue();
   var cl=cls(c);var cfg=config(cl,t,rows.stream().map(r->text(r,"official_subject")).toList());
   var report=report(cl,t,cfg,rows,dispenses(c,t).getOrDefault(identity,Map.of()));report.put("schoolYear",first.get("school_year"));
   // No unconfirmed computed general average is represented as official.
   report.remove("calculatedAverage");
   // Formula flags are used only for comparing previous confirmed reports.
   report.put("_analysisFormula",List.of(cfg.roundSubject(),cfg.includeBonus(),cfg.bonusBlankZero()));
   result.add(report);
  }
  // Enrich only the requested published bulletins. The other already-authorized
  // terms supply historical context, without reading draft grades or other children.
  var selected=result.stream().filter(r->requestedTerm==null||((Number)r.get("term")).intValue()==requestedTerm).toList();
  for(var r:selected)r.put("analysis",BulletinAnalytics.analyze(r,result));
  result.forEach(r->r.remove("_analysisFormula"));
  return selected;
 }
 private static final String ADMIN_ROWS="""
   SELECT r.id AS roster_id,r.identity_id,i.student_id,i.official_number,r.last_name_ar,r.first_name_ar,
    p.last_name,p.first_name FROM digitization_roster r JOIN digitization_identity i ON i.id=r.identity_id
    LEFT JOIN student s ON s.id=i.student_id LEFT JOIN person p ON p.id=s.person_id WHERE r.external_class_id=? ORDER BY r.last_name_ar,r.first_name_ar,r.id
   """;
 @SuppressWarnings("unchecked")
 private List<Map<String,Object>> computeClass(long c,int t,boolean published){
  term(t);var cl=cls(c);var students=db.queryForList(ADMIN_ROWS,c);
  var cfg=config(cl,t,references(c,t).stream().map(r->text(r,"subject_label")).toList());
  var choices=dispenses(c,t);var all=new HashMap<Long,Map<Long,Map<String,Object>>>();
  var marks=db.queryForList("""
    SELECT r.identity_id,v.id AS revision_id,ref.subject_label AS official_subject,v.observation,v.advice,
      cell.id,cell.component_code,cell.label,cell.display_order,cell.max_score,cell.score,cell.mark_status
    FROM digitization_roster r JOIN digitization_grade_revision v ON v.roster_id=r.id
    JOIN digitization_official_grade g ON g.id=v.grade_id AND g.term=?
    JOIN digitization_grade_valid_revision ok ON ok.revision_id=v.id
    JOIN digitization_subject_ref ref ON ref.id=v.subject_ref_id
    LEFT JOIN digitization_grade_cell cell ON cell.revision_id=v.id
    WHERE r.external_class_id=? AND v.id=
    """+(published?"g.published_revision_id":"g.current_revision_id")+" ORDER BY v.id,cell.display_order",t,c);
  for(var cell:marks){
   long identity=id(cell,"identity_id"),revision=id(cell,"revision_id");
   var row=all.computeIfAbsent(identity,k->new LinkedHashMap<>()).computeIfAbsent(revision,k->map("official_subject",cell.get("official_subject"),"observation",cell.get("observation"),"advice",cell.get("advice"),"components",new ArrayList<Map<String,Object>>()));
   if(cell.get("id")!=null)((List<Map<String,Object>>)row.get("components")).add(map("id",cell.get("id"),"component_code",cell.get("component_code"),"label",cell.get("label"),"display_order",cell.get("display_order"),"max_score",cell.get("max_score"),"score",cell.get("score"),"mark_status",cell.get("mark_status")));
  }
  var result=new ArrayList<Map<String,Object>>();
  for(var st:students){long i=id(st,"identity_id");var rows=new ArrayList<>(all.getOrDefault(i,Map.of()).values());var r=report(cl,t,cfg,rows,choices.getOrDefault(i,Map.of()));r.putAll(st);result.add(r);}
  return result;
 }
 @Transactional(readOnly=true)
 public Map<String,Object> admin(long c,int t,boolean published,int p,int size){
  page(p,size);var rows=computeClass(c,t,published);int from=(int)Math.min((long)p*size,rows.size());return map("content",rows.subList(from,Math.min(from+size,rows.size())),"totalElements",rows.size(),"page",p,"size",size);
 }
 @Transactional(readOnly=true)
 public Map<String,Object> statistics(long year,int t,String cycleCode,Long classId,boolean published,int p,int size){
  term(t);page(p,size);
  var args=new ArrayList<Object>(List.of(year));String sql="""
   SELECT d.id,d.class_label,cg.name AS class_name,cy.code AS cycle_code
    FROM digitization_class d LEFT JOIN class_group cg ON cg.id=d.class_group_id
    LEFT JOIN level l ON l.id=cg.level_id LEFT JOIN cycle cy ON cy.id=l.cycle_id WHERE d.school_year_id=?
   """;
  if(cycleCode!=null&&!cycleCode.isBlank()){if(!Set.of("PR","CO","LY").contains(cycleCode))throw new BusinessRuleException("Cycle invalide.");sql+=" AND cy.code=?";args.add(cycleCode);}
  if(classId!=null){sql+=" AND d.class_group_id=?";args.add(classId);}
  var classes=db.queryForList(sql+" ORDER BY d.class_label,d.id",args.toArray());int from=(int)Math.min((long)p*size,classes.size());var stats=new ArrayList<Map<String,Object>>();
  for(var c:classes.subList(from,Math.min(from+size,classes.size()))){
   var rows=computeClass(id(c,"id"),t,published);var validated=rows.stream().map(r->dec(r.get("generalAverage"))).filter(Objects::nonNull).toList();
   BigDecimal avg=validated.isEmpty()?null:round(validated.stream().reduce(BigDecimal.ZERO,BigDecimal::add).divide(BigDecimal.valueOf(validated.size()),MC));
   var subjects=new LinkedHashMap<String,List<BigDecimal>>();
   for(var r:rows)for(Object x:(List<?>)r.get("subjects"))if(x instanceof Map<?,?> m&&Boolean.TRUE.equals(m.get("included"))){var a=dec(m.get("average"));if(a!=null)subjects.computeIfAbsent(m.get("subject").toString(),k->new ArrayList<>()).add(a);}
   var bySubject=new ArrayList<Map<String,Object>>();
   for(var e:subjects.entrySet())bySubject.add(map("subject",e.getKey(),"count",e.getValue().size(),"average",round(e.getValue().stream().reduce(BigDecimal.ZERO,BigDecimal::add).divide(BigDecimal.valueOf(e.getValue().size()),MC))));
   var row=new LinkedHashMap<>(c);row.putAll(map("studentCount",rows.size(),"validatedCount",validated.size(),"incompleteCount",rows.size()-validated.size(),"average",avg,"passedCount",validated.stream().filter(v->v.compareTo(BigDecimal.TEN)>=0).count(),"subjects",bySubject));stats.add(row);
  }
  return map("content",stats,"totalElements",classes.size(),"page",p,"size",size);
 }
}
