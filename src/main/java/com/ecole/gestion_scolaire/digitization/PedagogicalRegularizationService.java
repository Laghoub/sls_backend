package com.ecole.gestion_scolaire.digitization;

import com.ecole.gestion_scolaire.common.exception.BusinessRuleException;
import com.ecole.gestion_scolaire.common.exception.ResourceNotFoundException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.Year;
import java.util.*;

/** Administrative opt-in. The real enrollment and registration/finance services are never invoked here. */
@Service
public class PedagogicalRegularizationService {
    private final JdbcTemplate db;
    private final DigitizationService mapping;
    public PedagogicalRegularizationService(JdbcTemplate db,DigitizationService mapping){this.db=db;this.mapping=mapping;}

    private static final Set<String> STATES=Set.of("CLASS_UNMAPPED","MATRICULE_MISSING","UNLINKED","CONFLICT","REGULARIZED","WITHDRAWN","PROVISIONAL","LINKED_PENDING");
    private static BusinessRuleException conflict(String reason){return new BusinessRuleException(reason);}
    private static long id(Map<String,Object> row,String key){return ((Number)row.get(key)).longValue();}
    private static Long optionalId(Map<String,Object> row,String key){return row.get(key)==null?null:id(row,key);}
    private static String text(Map<String,Object> row,String key){return Objects.toString(row.get(key),null);}
    private static boolean yes(Object x){return Boolean.TRUE.equals(x);}
    private static LocalDate date(Map<String,Object> row,String key){Object d=row.get(key);return d==null?null:d instanceof LocalDate a?a:((java.sql.Date)d).toLocalDate();}
    private static boolean compatible(LocalDate a,LocalDate b){return a==null||b==null||a.equals(b);}
    private static Map<String,Object> page(List<Map<String,Object>> rows,long total,int page,int size){
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("content",rows);result.put("totalElements",total);result.put("page",page);result.put("size",size);return result;
    }
    private static void pagination(int page,int size){if(page<0||page>100000||size<1||size>100)throw conflict("Pagination invalide.");}
    private static String clean(String value,int max,String label,boolean required){
        try{return DigitizationFiles.clean(value,max,label,required);}catch(IllegalArgumentException ex){throw conflict(ex.getMessage());}
    }
    private Map<String,Object> one(String sql,Object... params){var rows=db.queryForList(sql,params);if(rows.size()!=1)throw new ResourceNotFoundException("Dossier de régularisation introuvable.");return rows.get(0);}
    private boolean exists(String sql,Object... params){return yes(db.queryForObject(sql,Boolean.class,params));}
    private void lock(){db.execute("LOCK TABLE digitization_identity IN SHARE ROW EXCLUSIVE MODE");}
    private void event(String type,long entity,Long before,Long after,String actor){
        db.update("INSERT INTO digitization_event(event_type,entity_id,previous_ref,new_ref,actor) VALUES(?,?,?,?,?)",type,entity,before,after,clean(actor,150,"Utilisateur",true));
    }
    private Map<String,Object> source(long roster){
        return one("""
          SELECT r.*,i.official_number,i.student_id,d.class_group_id,
                 cg.level_id,cg.status AS class_status,cg.school_year_id AS class_year
          FROM digitization_roster r JOIN digitization_identity i ON i.id=r.identity_id
          JOIN digitization_class d ON d.id=r.external_class_id
          LEFT JOIN class_group cg ON cg.id=d.class_group_id
          WHERE r.id=?
          """,roster);
    }
    private void checkSource(Map<String,Object> r){
        if(text(r,"official_number")==null && optionalId(r,"student_id")==null)throw conflict("Complétez le matricule officiel avant de créer un dossier manuel.");
        if(optionalId(r,"class_group_id")==null||!"ACTIVE".equals(text(r,"class_status"))||
                !Objects.equals(optionalId(r,"class_year"),optionalId(r,"school_year_id")))
            throw conflict("Associez une classe interne active de la même année scolaire.");
    }
    private static boolean confirmed(Boolean value){return Boolean.TRUE.equals(value);}
    private void requireConfirmation(Boolean value){if(!confirmed(value))throw conflict("Confirmez explicitement la vérification de l'identité et de la classe.");}

    @Transactional(readOnly=true)
    public Map<String,Object> list(long year,Long externalClass,String status,String query,int page,int size){
        pagination(page,size);one("SELECT id FROM school_year WHERE id=?",year);
        var where=new StringBuilder(" WHERE school_year_id=?");var args=new ArrayList<Object>(List.of(year));
        if(externalClass!=null){where.append(" AND external_class_id=?");args.add(externalClass);}
        if(status!=null&&!status.isBlank()){
            if(!STATES.contains(status))throw conflict("État de régularisation invalide.");
            where.append(" AND regularization_status=?");args.add(status);
        }
        String q=clean(query,100,"Recherche",false);
        if(!q.isBlank()){
            where.append(" AND lower(concat_ws(' ',official_number,student_number,last_name_ar,first_name_ar,last_name,first_name,class_label,class_name)) LIKE ?");
            args.add("%"+q.toLowerCase(Locale.ROOT)+"%");
        }
        long total=db.queryForObject("SELECT count(*) FROM digitization_regularization"+where,Long.class,args.toArray());
        var counts=new LinkedHashMap<String,Object>();
        for(var state:List.of("CLASS_UNMAPPED","MATRICULE_MISSING","UNLINKED","CONFLICT","REGULARIZED","WITHDRAWN","PROVISIONAL","LINKED_PENDING"))counts.put(state,0L);
        for(var row:db.queryForList("SELECT regularization_status,count(*) AS total FROM digitization_regularization WHERE school_year_id=? GROUP BY regularization_status",year))
            counts.put(text(row,"regularization_status"),id(row,"total"));
        args.add(size);args.add((long)page*size);
        var rows=db.queryForList("SELECT dr.*, EXISTS(SELECT 1 FROM digitization_auto_profile ap WHERE ap.student_id=dr.student_id AND ap.merged_into IS NULL AND NOT EXISTS(SELECT 1 FROM student_enrollment en WHERE en.student_id=ap.student_id) AND NOT EXISTS(SELECT 1 FROM registration_case rc WHERE rc.student_id=ap.student_id)) AS automatic_profile FROM digitization_regularization dr"+where+" ORDER BY class_label,last_name_ar,first_name_ar,roster_id LIMIT ? OFFSET ?",args.toArray());
        var result=page(rows,total,page,size);result.put("counts",counts);result.put("schoolYearId",year);
        return result;
    }
    @Transactional(readOnly=true)
    public Map<String,Object> detail(long roster){return one("SELECT dr.*, EXISTS(SELECT 1 FROM digitization_auto_profile ap WHERE ap.student_id=dr.student_id AND ap.merged_into IS NULL AND NOT EXISTS(SELECT 1 FROM student_enrollment en WHERE en.student_id=ap.student_id) AND NOT EXISTS(SELECT 1 FROM registration_case rc WHERE rc.student_id=ap.student_id)) AS automatic_profile FROM digitization_regularization dr WHERE roster_id=?",roster);}

    private static final String CANDIDATES="""
      SELECT s.id,s.student_number,s.status AS student_status,p.last_name,p.first_name,p.birth_date,
             i.id AS other_identity_id,i.official_number AS other_official_number,
             en.id AS enrollment_id,en.status AS enrollment_status,en.current_class_group_id AS enrollment_class_id,
             rc.id AS registration_case_id,rc.status AS registration_status,rc.requested_level_id,rc.requested_class_group_id,
             pe.roster_id AS provisional_roster_id,pe.class_group_id AS provisional_class_id
      FROM student s JOIN person p ON p.id=s.person_id
      LEFT JOIN digitization_identity i ON i.student_id=s.id
      LEFT JOIN student_enrollment en ON en.student_id=s.id AND en.school_year_id=?
      LEFT JOIN registration_case rc ON rc.student_id=s.id AND rc.school_year_id=?
      LEFT JOIN provisional_pedagogical_enrollment pe ON pe.student_id=s.id AND pe.school_year_id=?
      """;
    private List<Map<String,Object>> allCandidates(Map<String,Object> r){
        long year=id(r,"school_year_id");
        return db.queryForList(CANDIDATES+" WHERE s.status<>'MERGED_PEDAGOGICAL'",year,year,year);
    }
    private boolean mergeable(Map<String,Object> r){
        Long linked=optionalId(r,"student_id");
        return linked!=null && exists("""
            SELECT EXISTS(SELECT 1 FROM digitization_auto_profile ap WHERE ap.student_id=? AND ap.merged_into IS NULL
              AND NOT EXISTS(SELECT 1 FROM student_enrollment en WHERE en.student_id=ap.student_id)
              AND NOT EXISTS(SELECT 1 FROM registration_case rc WHERE rc.student_id=ap.student_id))
            """,linked);
    }
    private String candidateState(Map<String,Object> r,Map<String,Object> c){
        long student=id(c,"id"),roster=id(r,"id"),identity=id(r,"identity_id");
        Long clazz=optionalId(r,"class_group_id");
        if(optionalId(r,"student_id")!=null&&!Objects.equals(optionalId(r,"student_id"),student)&&!(r.containsKey("mergeable")?yes(r.get("mergeable")):mergeable(r)))return "ROSTER_ALREADY_LINKED";
        if(!compatible(date(r,"birth_date"),date(c,"birth_date")))return "BIRTH_CONFLICT";
        if(optionalId(c,"other_identity_id")!=null&&!Objects.equals(optionalId(c,"other_identity_id"),identity))return "OTHER_IDENTITY";
        if(!"ACTIVE".equals(text(c,"student_status")))return "INACTIVE_STUDENT";
        if(optionalId(c,"enrollment_id")!=null){
            if(!Objects.equals(optionalId(c,"enrollment_class_id"),clazz))return "OTHER_CLASS";
            return "ACTIVE".equals(text(c,"enrollment_status"))?"ELIGIBLE_FINAL":"INACTIVE_ENROLLMENT";
        }
        if(optionalId(c,"provisional_roster_id")!=null&&(!Objects.equals(optionalId(c,"provisional_roster_id"),roster)||!Objects.equals(optionalId(c,"provisional_class_id"),clazz)))return "OTHER_PROVISIONAL";
        if(optionalId(c,"registration_case_id")!=null&&
             (Set.of("ANNULE","FINALISE").contains(text(c,"registration_status"))
             ||!Objects.equals(optionalId(c,"requested_level_id"),optionalId(r,"level_id"))
             ||optionalId(c,"requested_class_group_id")!=null&&!Objects.equals(optionalId(c,"requested_class_group_id"),clazz)))return "REGISTRATION_CONFLICT";
        return "ELIGIBLE_PROVISIONAL";
    }
    private Map<String,Object> candidateView(Map<String,Object> r,Map<String,Object> c){
        var m=new LinkedHashMap<>(c);LocalDate b=date(c,"birth_date"),official=date(r,"birth_date");
        boolean match=b!=null&&b.equals(official),birthConflict=!compatible(b,official);
        m.put("birth_match",match);m.put("birth_conflict",birthConflict);
        m.put("suggestion_score",DigitizationMatching.score(text(r,"last_name_ar"),text(r,"first_name_ar"),text(c,"last_name"),text(c,"first_name"),match,birthConflict));
        String state=candidateState(r,c);m.put("candidate_status",state);m.put("eligible",state.startsWith("ELIGIBLE_"));
        return m;
    }
    private static String normalized(String text){return DigitizationFiles.normalized(text);}
    @Transactional(readOnly=true)
    public Map<String,Object> candidates(long roster,String query,int page,int size){
        pagination(page,size);var r=source(roster);checkSource(r);
        r.put("mergeable",mergeable(r));
        String q=normalized(clean(query,100,"Recherche",false));
        var result=new ArrayList<Map<String,Object>>();
        for(var c:allCandidates(r)){
            String name=normalized(text(c,"last_name")+" "+text(c,"first_name")+" "+text(c,"student_number")+" "+Objects.toString(c.get("other_official_number"),""));
            String reverse=normalized(text(c,"first_name")+" "+text(c,"last_name"));
            if(!q.isBlank()&&!name.contains(q)&&!reverse.contains(q))continue;
            result.add(candidateView(r,c));
        }
        // A likely duplicate in another class or status must remain visible among the first results.
        result.sort(Comparator.comparingLong((Map<String,Object> c)->id(c,"suggestion_score")).reversed()
            .thenComparing(c->yes(c.get("eligible")),Comparator.reverseOrder())
            .thenComparing(c->text(c,"last_name")).thenComparing(c->text(c,"first_name")).thenComparingLong(c->id(c,"id")));
        int from=(int)Math.min((long)page*size,result.size()),to=Math.min(from+size,result.size());
        return page(result.subList(from,to),result.size(),page,size);
    }

    /** Explicitly link an existing student; existing administrative cases are reused unchanged. */
    @Transactional
    public Map<String,Object> activate(long roster,Long studentId,Boolean accepted,String actor){
        requireConfirmation(accepted);lock();var r=source(roster);checkSource(r);
        Long linked=optionalId(r,"student_id");Long student=studentId==null?linked:studentId;
        if(student==null||student<=0)throw conflict("Sélectionnez un élève existant ou utilisez la création contrôlée.");
        if(linked!=null&&!linked.equals(student)){
            if(!mergeable(r))throw conflict("Ce dossier est déjà associé à un dossier administratif.");
            var candidate=one(CANDIDATES+" WHERE s.id=?",id(r,"school_year_id"),id(r,"school_year_id"),id(r,"school_year_id"),student);
            if(!candidateState(r,candidate).startsWith("ELIGIBLE_"))throw conflict("Dossier cible incompatible.");
            // Database function validates all years and transfers only without collisions.
            try {
                db.queryForObject("SELECT digitization_merge_auto_profile(?,?,?)",Long.class,id(r,"identity_id"),student,clean(actor,150,"Utilisateur",true));
            } catch(org.springframework.dao.DataAccessException ex) {
                var cause=ex.getMostSpecificCause();
                String message=cause.getMessage();
                if(message!=null && message.startsWith("ERROR: "))message=message.substring(7).split("\\R",2)[0];
                else message="Rapprochement refusé. Vérifiez les données des deux profils.";
                throw conflict(message);
            }
            return detail(roster);
        }
        return activateExisting(r,student,false,actor);
    }
    private Map<String,Object> activateExisting(Map<String,Object> r,long student,boolean created,String actor){
        long roster=id(r,"id"),year=id(r,"school_year_id"),clazz=id(r,"class_group_id"),identity=id(r,"identity_id");
        if(optionalId(r,"student_id")!=null&&!Objects.equals(optionalId(r,"student_id"),student))throw conflict("La ligne officielle est déjà associée à un autre élève.");
        // Serialize against a concurrent FK insert on this particular student; a real enrollment always wins in the view.
        one("SELECT id FROM student WHERE id=? FOR UPDATE",student);
        var candidate=one(CANDIDATES+" WHERE s.id=?",year,year,year,student);
        String state=candidateState(r,candidate);
        if(!state.startsWith("ELIGIBLE_"))throw conflict(switch(state){
            case "ROSTER_ALREADY_LINKED" -> "Cette ligne officielle est déjà associée à un autre élève.";
            case "BIRTH_CONFLICT" -> "Les dates de naissance ne correspondent pas.";
            case "OTHER_IDENTITY" -> "Cet élève possède déjà une autre identité de numérisation. Vérifiez le matricule ou rapprochez les lignes provisoires.";
            case "INACTIVE_STUDENT" -> "Ce profil élève est inactif.";
            case "OTHER_CLASS" -> "Cet élève possède une scolarisation dans une autre classe pour cette année.";
            case "INACTIVE_ENROLLMENT" -> "La scolarisation de cet élève n'est pas active.";
            case "OTHER_PROVISIONAL" -> "Cet élève possède déjà une inscription pédagogique provisoire pour cette année dans un autre dossier ou une autre classe.";
            case "REGISTRATION_CONFLICT" -> "Le dossier administratif est annulé, incohérent ou demande une autre classe ou un autre niveau.";
            default -> "Association non autorisée. Vérifiez le dossier.";
        });
        LocalDate birth=date(candidate,"birth_date");
        if(birth!=null&&exists("SELECT EXISTS(SELECT 1 FROM digitization_roster WHERE identity_id=? AND birth_date IS NOT NULL AND birth_date<>?)",identity,birth))
            throw conflict("Date de naissance incompatible avec une autre année de ce matricule officiel.");
        if("ELIGIBLE_FINAL".equals(state)){
            // Normal phase-1 association; never create a second membership for a real enrollment.
            mapping.associate(roster,student,actor);return detail(roster);
        }
        var previous=db.queryForList("SELECT * FROM provisional_pedagogical_enrollment WHERE roster_id=?",roster);
        String user=clean(actor,150,"Utilisateur",true);
        if(optionalId(r,"student_id")==null){
            db.update("UPDATE digitization_identity SET student_id=?,linked_by=?,linked_at=now() WHERE id=?",student,user,identity);
            event("STUDENT_ASSOCIATED",identity,null,student,actor);
        }
        if(!previous.isEmpty()){
            var old=previous.get(0);
            if(id(old,"student_id")!=student||id(old,"class_group_id")!=clazz||id(old,"school_year_id")!=year)
                throw conflict("Une inscription provisoire historique existe avec une autre classe ou un autre élève. Aucune note ne sera déplacée automatiquement.");
            if(!yes(old.get("active"))){
                db.update("UPDATE provisional_pedagogical_enrollment SET active=TRUE,withdrawal_reason=NULL,updated_by=?,updated_at=now() WHERE id=?",user,id(old,"id"));
                event("PEDAGOGICAL_REACTIVATED",roster,student,student,actor);
            }
        }else{
            db.update("""
              INSERT INTO provisional_pedagogical_enrollment(roster_id,student_id,school_year_id,class_group_id,created_student,created_by,updated_by)
              VALUES(?,?,?,?,?,?,?)
              """,roster,student,year,clazz,created,user,user);
            event("PEDAGOGICAL_ACTIVATED",roster,null,student,actor);
        }
        var current=detail(roster);
        if(!Set.of("PROVISIONAL","REGULARIZED").contains(text(current,"regularization_status")))
            throw conflict("Le dossier ou l'affectation a changé. Vérifiez les données avant de recommencer.");
        return current;
    }

    /** Create only a real student/person, not a financial or administrative enrollment. */
    @Transactional
    public Map<String,Object> create(long roster,String lastName,String firstName,Boolean accepted,Boolean noExistingStudent,String actor){
        requireConfirmation(accepted);
        if(!confirmed(noExistingStudent))throw conflict("Confirmez d'abord avoir recherché cet élève dans les dossiers existants.");
        lock();var r=source(roster);checkSource(r);
        // Idempotence: a retry cannot allocate a second student after the first association.
        Long linked=optionalId(r,"student_id");
        if(linked!=null)throw conflict("Cet élève est déjà associé. Utilisez son dossier existant.");
        String last=clean(lastName==null||lastName.isBlank()?text(r,"last_name_ar"):lastName,100,"Nom",true);
        String first=clean(firstName==null||firstName.isBlank()?text(r,"first_name_ar"):firstName,100,"Prénom",true);
        LocalDate birth=date(r,"birth_date");
        for(var c:allCandidates(r)){
            if(!compatible(birth,date(c,"birth_date")))continue;
            String candidateLast=normalized(text(c,"last_name")),candidateFirst=normalized(text(c,"first_name"));
            boolean exactOfficial=candidateLast.equals(normalized(text(r,"last_name_ar")))&&candidateFirst.equals(normalized(text(r,"first_name_ar")));
            boolean exactProvided=candidateLast.equals(normalized(last))&&candidateFirst.equals(normalized(first));
            boolean probableDuplicate=birth!=null&&birth.equals(date(c,"birth_date"))&&text(c,"other_official_number")==null
                &&DigitizationMatching.score(text(r,"last_name_ar"),text(r,"first_name_ar"),text(c,"last_name"),text(c,"first_name"),true,false)>=90;
            if(exactOfficial||exactProvided||probableDuplicate)throw conflict("Un dossier existant semble correspondre à cet élève (nom et date de naissance). Vérifiez-le avant toute création. En cas d'homonymie avérée, créez le dossier par la procédure normale puis associez-le.");
        }
        // Same sequence and format as StudentNumberGenerator. Do not invent personal data.
        long person=db.queryForObject("INSERT INTO person(last_name,first_name,birth_date,created_at,updated_at) VALUES(?,?,?,now(),now()) RETURNING id",Long.class,last,first,birth);
        long seq=db.queryForObject("SELECT nextval('student_number_seq')",Long.class);
        String number=String.format(Locale.ROOT,"ELV-%d-%06d",Year.now().getValue(),seq);
        long student=db.queryForObject("INSERT INTO student(person_id,student_number,status,created_at,updated_at) VALUES(?,?,'ACTIVE',now(),now()) RETURNING id",Long.class,person,number);
        event("PEDAGOGICAL_STUDENT_CREATED",roster,null,student,actor);
        return activateExisting(r,student,true,actor);
    }

    /** Never delete a pupil/identity/grade; explicit withdrawal only changes provisional visibility. */
    @Transactional
    public Map<String,Object> withdraw(long roster,String reason,Boolean accepted,String actor){
        requireConfirmation(accepted);lock();String why=clean(reason,500,"Motif",true);
        var pe=one("SELECT * FROM provisional_pedagogical_enrollment WHERE roster_id=?",roster);
        long student=id(pe,"student_id"),year=id(pe,"school_year_id");
        one("SELECT id FROM student WHERE id=? FOR UPDATE",student);
        if(exists("SELECT EXISTS(SELECT 1 FROM student_enrollment WHERE student_id=? AND school_year_id=?)",student,year))
            throw conflict("Ce dossier possède déjà une scolarisation administrative. Gérez-la depuis les inscriptions.");
        if(yes(pe.get("active"))){
            db.update("UPDATE provisional_pedagogical_enrollment SET active=FALSE,withdrawal_reason=?,updated_by=?,updated_at=now() WHERE id=?",why,clean(actor,150,"Utilisateur",true),id(pe,"id"));
            db.update("INSERT INTO digitization_event(event_type,entity_id,previous_ref,new_ref,actor,reason) VALUES(?,?,?,?,?,?)","PEDAGOGICAL_WITHDRAWN",roster,student,null,clean(actor,150,"Utilisateur",true),why);
        }
        return detail(roster);
    }
    @Transactional(readOnly=true)
    public Map<String,Object> history(long roster,int page,int size){
        pagination(page,size);source(roster);
        String where=" WHERE entity_id=? AND event_type IN ('PEDAGOGICAL_ACTIVATED','PEDAGOGICAL_STUDENT_CREATED','PEDAGOGICAL_REACTIVATED','PEDAGOGICAL_WITHDRAWN','PEDAGOGICAL_RECONCILED')";
        long total=db.queryForObject("SELECT count(*) FROM digitization_event"+where,Long.class,roster);
        return page(db.queryForList("SELECT * FROM digitization_event"+where+" ORDER BY id DESC LIMIT ? OFFSET ?",roster,size,(long)page*size),total,page,size);
    }
}
