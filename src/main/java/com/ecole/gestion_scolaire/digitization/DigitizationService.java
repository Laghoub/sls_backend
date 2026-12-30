package com.ecole.gestion_scolaire.digitization;

import com.ecole.gestion_scolaire.common.exception.BusinessRuleException;
import com.ecole.gestion_scolaire.common.exception.ResourceNotFoundException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Path;
import java.security.*;
import java.time.LocalDate;
import java.util.*;

@Service
public class DigitizationService {
    private final JdbcTemplate db;
    public DigitizationService(JdbcTemplate db){this.db=db;}

    private record Identity(long id,String number,Long studentId) {}
    private record Roster(long id,long year,long group,Identity identity,String nameKey,LocalDate birth) {}
    private record Change(boolean created,boolean enriched) {}

    private static BusinessRuleException conflict(String message){return new BusinessRuleException(message);}
    private static long id(Map<String,Object> r,String column){return ((Number)r.get(column)).longValue();}
    private static Long nullableId(Map<String,Object> r,String column){return r.get(column)==null?null:id(r,column);}
    private static String str(Map<String,Object> r,String column){return Objects.toString(r.get(column),null);}
    private static LocalDate date(Map<String,Object> r,String column){
        Object d=r.get(column);return d==null?null:d instanceof LocalDate a?a:((java.sql.Date)d).toLocalDate();
    }
    private Map<String,Object> one(String sql,Object... params){
        var rows=db.queryForList(sql,params);
        if(rows.isEmpty())throw new ResourceNotFoundException("Enregistrement de numérisation introuvable.");
        return rows.get(0);
    }
    private Map<String,Object> optional(String sql,Object... params){
        var rows=db.queryForList(sql,params);return rows.isEmpty()?null:rows.get(0);
    }
    private boolean exists(String sql,Object... params){return Boolean.TRUE.equals(db.queryForObject(sql,Boolean.class,params));}
    private void lock(){
        // All module mutations serialize on this small table, preventing concurrent identity merges/import races.
        // No locks on student, person, teaching_assignment or on the existing grade tables.
        db.execute("LOCK TABLE digitization_identity IN SHARE ROW EXCLUSIVE MODE");
    }
    private Map<String,Object> year(long year){return one("SELECT id,label,start_date,end_date FROM school_year WHERE id=?",year);}
    private void verifyYear(long year,DigitizationFiles.Parsed p){
        var y=year(year);
        if(p.startYear()!=null&&p.startYear()!=date(y,"start_date").getYear())
            throw conflict("L'année scolaire du fichier ne correspond pas à l'année sélectionnée.");
    }
    private String actor(String user){return DigitizationFiles.clean(user,150,"Utilisateur",true);}
    private void event(String type,long entity,Long previous,Long next,String user){
        db.update("INSERT INTO digitization_event(event_type,entity_id,previous_ref,new_ref,actor) VALUES(?,?,?,?,?)",type,entity,previous,next,actor(user));
    }

    @Transactional(readOnly=true)
    public Map<String,Object> preview(long year,DigitizationFiles.Parsed p){
        verifyYear(year,p);
        var groups=p.groups().stream().map(g->{
            var row=new LinkedHashMap<String,Object>();
            row.put("label",g.label());row.put("stream",g.stream());row.put("officialCode",g.code());
            row.put("students",p.pupils().stream().filter(x->x.group().key().equals(g.key())).count());
            row.put("officialIdentifiers",p.pupils().stream().filter(x->x.group().key().equals(g.key())&&x.number()!=null).count());
            return row;
        }).toList();
        long identifiers=p.pupils().stream().filter(x->x.number()!=null).count();
        return Map.of("type",p.type(),"schoolYearId",year,"classes",groups,"studentCount",p.pupils().size(),
            "officialIdentifierCount",identifiers,"missingOfficialIdentifierCount",p.pupils().size()-identifiers,
            "subjectReferences",p.sheets().size(),"warnings",p.warnings(),
            "previewOnly",true,"gradesImported",false);
    }

    @Transactional
    public Map<String,Object> importFile(long year,String filename,byte[] content,DigitizationFiles.Parsed p,String user){
        verifyYear(year,p);lock();
        String hash=hash(content);
        var existing=optional("SELECT * FROM digitization_import WHERE school_year_id=? AND sha256=?",year,hash);
        if(existing!=null){preparePedagogy(year,user);return Map.of("duplicate",true,"import",existing,"gradesImported",false);}
        Map<String,Long> groups=new HashMap<>();
        for(var g:p.groups())groups.put(g.key(),ensureClass(year,g));
        // Do not enrich an identifier-less provisional row by name if the current
        // source contains multiple official pupils with that same class/name.
        Map<String,List<DigitizationFiles.Pupil>> named=new HashMap<>();
        for(var pupil:p.pupils())if(pupil.number()!=null)
            named.computeIfAbsent(pupil.group().key()+"\u0000"+pupil.nameKey(),k->new ArrayList<>()).add(pupil);
        for(var same:named.values())if(same.size()>1){
            var candidate=same.get(0);
            if(exists("""
                SELECT EXISTS(SELECT 1 FROM digitization_roster r JOIN digitization_identity i ON i.id=r.identity_id
                WHERE r.external_class_id=? AND r.name_key=? AND i.official_number IS NULL)
                """,groups.get(candidate.group().key()),candidate.nameKey()))
                throw conflict("Homonymes avec matricules différents et ligne provisoire : rapprochement manuel nécessaire avant l'import.");
        }
        int created=0,enriched=0;
        for(var pupil:p.pupils()){
            Change c=importPupil(year,groups.get(pupil.group().key()),pupil,user);
            if(c.created())created++;
            if(c.enriched())enriched++;
        }
        for(var ref:p.sheets()){
            long group=groups.get(ref.group().key());
            var old=optional("SELECT * FROM digitization_subject_ref WHERE external_class_id=? AND term=? AND official_subject_code=?",
                group,ref.term(),ref.subjectCode());
            if(old==null)db.update("""
                INSERT INTO digitization_subject_ref(external_class_id,term,official_subject_code,subject_label)
                VALUES(?,?,?,?)
                """,group,ref.term(),ref.subjectCode(),ref.subjectLabel());
            else if(!DigitizationFiles.normalized(str(old,"subject_label")).equals(DigitizationFiles.normalized(ref.subjectLabel())))
                throw conflict("Libellé matière en conflit avec un import précédent. Vérifiez le fichier officiel.");
        }
        String safe;
        try {safe=DigitizationFiles.clean(filename.replace('\\','/').replaceAll("^.*/",""),255,"Nom de fichier",true);}
        catch(IllegalArgumentException ex){throw conflict(ex.getMessage());}
        Long importId=db.queryForObject("""
            INSERT INTO digitization_import(school_year_id,file_name,sha256,source_type,class_count,student_count,new_count,enriched_count,sheet_count,imported_by)
            VALUES(?,?,?,?,?,?,?,?,?,?) RETURNING id
            """,Long.class,year,safe,hash,p.type(),p.groups().size(),p.pupils().size(),created,enriched,p.sheets().size(),actor(user));
        int pedagogicalCount=preparePedagogy(year,user);
        return Map.of("pedagogicalCount",pedagogicalCount,"duplicate",false,"import",one("SELECT * FROM digitization_import WHERE id=?",importId),"gradesImported",false,"warnings",p.warnings());
    }
    private int preparePedagogy(long year,String user){
        return db.queryForObject("SELECT digitization_prepare_pedagogy(?,?)",Integer.class,year,actor(user));
    }
    private static String hash(byte[] b){
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));}
        catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    private long ensureClass(long year,DigitizationFiles.Group g){
        var byName=optional("SELECT * FROM digitization_class WHERE school_year_id=? AND class_key=?",year,g.key());
        var byCode=g.code()==null?null:optional("SELECT * FROM digitization_class WHERE school_year_id=? AND official_code=?",year,g.code());
        if(byCode!=null&&(byName==null||id(byName,"id")!=id(byCode,"id")))
            throw conflict("Le code officiel de classe est déjà associé à un autre libellé. Vérifiez les intitulés.");
        if(byName==null)return db.queryForObject("""
            INSERT INTO digitization_class(school_year_id,class_label,class_key,stream_label,official_code)
            VALUES(?,?,?,?,?) RETURNING id
            """,Long.class,year,g.label(),g.key(),blankNull(g.stream()),g.code());
        String code=str(byName,"official_code"),stream=str(byName,"stream_label");
        if(code!=null&&g.code()!=null&&!code.equals(g.code()))throw conflict("Deux codes officiels différents pour une même classe.");
        if(stream!=null&&blankNull(g.stream())!=null&&!DigitizationFiles.streamKey(stream).equals(DigitizationFiles.streamKey(g.stream())))
            throw conflict("Deux filières différentes pour une même classe.");
        long id=id(byName,"id");
        db.update("""
            UPDATE digitization_class SET official_code=COALESCE(official_code,?),stream_label=COALESCE(stream_label,?),updated_at=now()
            WHERE id=? AND ((official_code IS NULL AND CAST(? AS varchar) IS NOT NULL) OR (stream_label IS NULL AND CAST(? AS varchar) IS NOT NULL))
            """,g.code(),blankNull(g.stream()),id,g.code(),blankNull(g.stream()));
        return id;
    }
    private static String blankNull(String s){return s==null||s.isBlank()?null:s;}
    private Identity identity(Map<String,Object> m){return new Identity(id(m,"identity_id"),str(m,"official_number"),nullableId(m,"student_id"));}
    private Identity getIdentity(long id){return identity(one("SELECT id AS identity_id,official_number,student_id FROM digitization_identity WHERE id=?",id));}
    private Identity byNumber(String number){
        if(number==null)return null;
        var m=optional("SELECT id AS identity_id,official_number,student_id FROM digitization_identity WHERE official_number=?",number);
        return m==null?null:identity(m);
    }
    private Identity byStudent(long student){
        var m=optional("SELECT id AS identity_id,official_number,student_id FROM digitization_identity WHERE student_id=?",student);
        return m==null?null:identity(m);
    }
    private static final String ROSTER="SELECT r.*,i.official_number,i.student_id FROM digitization_roster r JOIN digitization_identity i ON i.id=r.identity_id ";
    private Roster roster(Map<String,Object> r){
        return new Roster(id(r,"id"),id(r,"school_year_id"),id(r,"external_class_id"),identity(r),str(r,"name_key"),date(r,"birth_date"));
    }
    private Roster roster(long rosterId){return roster(one(ROSTER+" WHERE r.id=?",rosterId));}
    private Roster rosterOf(long year,long identityId){
        var r=optional(ROSTER+" WHERE r.school_year_id=? AND r.identity_id=?",year,identityId);return r==null?null:roster(r);
    }
    private static boolean compatible(LocalDate a,LocalDate b){return a==null||b==null||a.equals(b);}
    private void checkKnownBirth(long identityId,LocalDate birth){
        if(birth!=null&&exists("SELECT EXISTS(SELECT 1 FROM digitization_roster WHERE identity_id=? AND birth_date IS NOT NULL AND birth_date<>?)",identityId,birth))
            throw conflict("Date de naissance incompatible avec un matricule déjà importé.");
    }
    private Identity newIdentity(String number){
        long id=db.queryForObject("INSERT INTO digitization_identity(official_number) VALUES(?) RETURNING id",Long.class,number);
        return new Identity(id,number,null);
    }
    private Change importPupil(long year,long group,DigitizationFiles.Pupil p,String user){
        Identity chosen=byNumber(p.number());
        Roster existing=chosen==null?null:rosterOf(year,chosen.id());
        if(existing!=null&&(existing.group()!=group||!existing.nameKey().equals(p.nameKey())||!compatible(existing.birth(),p.birthDate())))
            throw conflict("Un matricule déjà recensé cette année présente une classe, un nom ou une date de naissance différente. Import annulé ; vérifiez la liste.");
        boolean enriched=false;
        if(existing==null){
            List<Roster> sameName=db.queryForList(ROSTER+" WHERE r.external_class_id=? AND r.name_key=?",group,p.nameKey()).stream().map(this::roster).toList();
            List<Roster> candidates=sameName.stream().filter(r->p.number()==null||r.identity().number()==null).toList();
            if(candidates.size()>1||p.number()!=null&&!candidates.isEmpty()&&sameName.size()>1)throw conflict("Plusieurs élèves portent le même nom dans cette classe. Rapprochement ambigu ; utilisez les matricules.");
            if(!candidates.isEmpty()){
                Roster provisional=candidates.get(0);
                if(!compatible(provisional.birth(),p.birthDate()))throw conflict("Date de naissance incompatible pour un élève provisoire.");
                if(chosen==null){
                    chosen=provisional.identity();existing=provisional;
                    if(p.number()!=null&&chosen.number()==null){
                        checkCoreBirth(chosen.studentId(),p.birthDate());
                        db.update("UPDATE digitization_identity SET official_number=? WHERE id=?",p.number(),chosen.id());
                        chosen=getIdentity(chosen.id());enriched=true;
                    }
                } else if(chosen.id()!=provisional.identity().id()){
                    // The provisional row and the official identity have a unique matching class/name.
                    // Never overwrite conflicting internal associations or overlapping rosters.
                    mergeIdentities(provisional.identity(),chosen,user);
                    existing=rosterOf(year,chosen.id());chosen=getIdentity(chosen.id());enriched=true;
                }
            }
        }
        if(chosen==null)chosen=newIdentity(p.number());
        checkKnownBirth(chosen.id(),p.birthDate());
        if(enriched)checkCoreBirth(chosen.studentId(),p.birthDate());
        if(existing==null){
            db.update("""
                INSERT INTO digitization_roster(school_year_id,external_class_id,identity_id,last_name_ar,first_name_ar,name_key,birth_date)
                VALUES(?,?,?,?,?,?,?)
                """,year,group,chosen.id(),p.lastName(),p.firstName(),p.nameKey(),p.birthDate());
            return new Change(true,enriched);
        }
        if(existing.birth()==null&&p.birthDate()!=null){
            db.update("UPDATE digitization_roster SET birth_date=?,updated_at=now() WHERE id=?",p.birthDate(),existing.id());enriched=true;
        }
        return new Change(false,enriched);
    }

    /** Move only staging rows; no core student merge or deletion. Destination keeps the stable identifier. */
    private void mergeIdentities(Identity from,Identity into,String user){
        if(from.id()==into.id())return;
        if(from.number()!=null)throw conflict("Deux identités officielles ne peuvent pas être fusionnées.");
        if(from.studentId()!=null&&into.studentId()!=null&&!from.studentId().equals(into.studentId()))
            throw conflict("Les deux identités sont déjà associées à des élèves différents.");
        if(exists("""
            SELECT EXISTS(SELECT 1 FROM digitization_roster a JOIN digitization_roster b ON a.school_year_id=b.school_year_id
            WHERE a.identity_id=? AND b.identity_id=?)
            """,from.id(),into.id()))throw conflict("Deux lignes existent pour cet élève durant la même année. Rapprochement manuel requis.");
        if(exists("""
            SELECT EXISTS(SELECT 1 FROM digitization_roster a JOIN digitization_roster b
            ON a.birth_date IS NOT NULL AND b.birth_date IS NOT NULL AND a.birth_date<>b.birth_date
            WHERE a.identity_id=? AND b.identity_id=?)
            """,from.id(),into.id()))throw conflict("Les dates de naissance des deux identités sont incompatibles.");
        db.update("UPDATE digitization_roster SET identity_id=?,updated_at=now() WHERE identity_id=?",into.id(),from.id());
        db.update("DELETE FROM digitization_identity WHERE id=?",from.id());
        if(into.studentId()==null&&from.studentId()!=null){
            db.update("UPDATE digitization_identity SET student_id=?,linked_by=?,linked_at=now() WHERE id=?",
                from.studentId(),actor(user),into.id());
        }
        event("IDENTITY_RECONCILED",into.id(),from.id(),into.id(),user);
    }
    private void checkCoreBirth(Long student,LocalDate birth){
        if(student==null||birth==null)return;
        var m=one("SELECT p.birth_date FROM student s JOIN person p ON p.id=s.person_id WHERE s.id=?",student);
        if(!compatible(date(m,"birth_date"),birth))throw conflict("Date de naissance différente de celle de l'élève de l'application. Vérifiez avant d'associer.");
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> internalClasses(long year){
        year(year);
        return db.queryForList("""
            SELECT cg.id,cg.code,cg.name,cg.status,l.name AS level,cy.code AS cycle_code,cy.name AS cycle
            FROM class_group cg JOIN level l ON l.id=cg.level_id JOIN cycle cy ON cy.id=l.cycle_id
            WHERE cg.school_year_id=? ORDER BY l.display_order,cg.name,cg.id
            """,year);
    }
    @Transactional(readOnly=true)
    public List<Map<String,Object>> classes(long year){
        year(year);
        return db.queryForList("""
            SELECT d.id,d.class_label,d.stream_label,d.official_code,d.class_group_id,cg.name AS internal_class_name,
                count(r.id) AS students,count(i.student_id) AS associated,
                count(i.official_number) AS official_identifiers,
                count(r.id) FILTER(WHERE i.student_id IS NOT NULL AND d.class_group_id IS NOT NULL AND se.student_id IS NOT NULL
                  AND (r.birth_date IS NULL OR p.birth_date IS NULL OR r.birth_date=p.birth_date)) AS valid_associations
            FROM digitization_class d LEFT JOIN class_group cg ON cg.id=d.class_group_id
            LEFT JOIN digitization_roster r ON r.external_class_id=d.id
            LEFT JOIN digitization_identity i ON i.id=r.identity_id
            LEFT JOIN student st ON st.id=i.student_id LEFT JOIN person p ON p.id=st.person_id
            LEFT JOIN pedagogical_class_roster se ON se.student_id=i.student_id AND se.school_year_id=d.school_year_id AND se.current_class_group_id=d.class_group_id
            WHERE d.school_year_id=? GROUP BY d.id,cg.name ORDER BY d.class_label,d.id
            """,year);
    }
    @Transactional
    public Map<String,Object> mapClass(long group,Long classGroupId,String user){
        lock();
        var d=one("SELECT * FROM digitization_class WHERE id=?",group);
        long year=id(d,"school_year_id");Long previous=nullableId(d,"class_group_id");
        if(Objects.equals(previous,classGroupId)){preparePedagogy(year,user);return d;}
        if(exists("SELECT EXISTS(SELECT 1 FROM provisional_pedagogical_enrollment pe JOIN digitization_roster r ON r.id=pe.roster_id WHERE r.external_class_id=? AND pe.active AND NOT EXISTS(SELECT 1 FROM student_enrollment en WHERE en.student_id=pe.student_id AND en.school_year_id=pe.school_year_id))",group))
            throw conflict("Retirez d'abord les inscriptions pédagogiques provisoires actives de cette classe (les notes restent conservées).");
        if(classGroupId!=null){
            var internal=optional("""
                SELECT cy.code AS cycle_code FROM class_group cg JOIN level l ON l.id=cg.level_id JOIN cycle cy ON cy.id=l.cycle_id
                WHERE cg.id=? AND cg.school_year_id=?
                """,classGroupId,year);
            if(internal==null)throw conflict("La classe interne doit appartenir à la même année scolaire.");
            String label=DigitizationFiles.normalized(str(d,"class_label"));
            String expected=label.contains("ثانوي")?"LY":label.contains("متوسط")?"CO":
                label.contains("ابتدائي")||label.contains("إبتدائي")||label.contains("تحضيري")?"PR":null;
            String actual=str(internal,"cycle_code");
            if(expected!=null&&Set.of("LY","CO","PR").contains(Objects.toString(actual,""))&&!expected.equals(actual))
                throw conflict("Le cycle de la classe interne ne correspond pas au cycle du libellé officiel.");
        }
        if(exists("SELECT EXISTS(SELECT 1 FROM digitization_subject_ref WHERE external_class_id=? AND teaching_assignment_id IS NOT NULL)",group))
            throw conflict("Retirez d'abord les associations de matières de cette classe.");
        db.update("UPDATE digitization_class SET class_group_id=?,updated_at=now() WHERE id=?",classGroupId,group);
        event("CLASS_MAPPED",group,previous,classGroupId,user);
        preparePedagogy(year,user);
        return one("SELECT * FROM digitization_class WHERE id=?",group);
    }

    private static final String ROSTER_VIEW="""
        SELECT r.id,r.school_year_id,r.external_class_id,r.last_name_ar,r.first_name_ar,r.birth_date,
               i.id AS identity_id,i.official_number,i.student_id,i.linked_at,i.linked_by,
               st.student_number,p.last_name AS last_name_fr,p.first_name AS first_name_fr,p.birth_date AS internal_birth_date,
               d.class_label,d.class_group_id,
               CASE WHEN d.class_group_id IS NULL THEN 'CLASS_UNMAPPED'
                    WHEN i.student_id IS NULL THEN 'UNLINKED'
                    WHEN se.student_id IS NULL THEN 'ENROLLMENT_MISMATCH'
                    WHEN r.birth_date IS NOT NULL AND p.birth_date IS NOT NULL AND r.birth_date<>p.birth_date THEN 'BIRTH_MISMATCH'
                    WHEN i.official_number IS NULL OR se.provisional THEN 'PROVISIONAL_LINK'
                    ELSE 'LINKED' END AS mapping_status
        FROM digitization_roster r JOIN digitization_class d ON d.id=r.external_class_id
        JOIN digitization_identity i ON i.id=r.identity_id
        LEFT JOIN student st ON st.id=i.student_id LEFT JOIN person p ON p.id=st.person_id
        LEFT JOIN pedagogical_class_roster se ON se.student_id=i.student_id AND se.school_year_id=r.school_year_id AND se.current_class_group_id=d.class_group_id
        """;
    private void pagination(int page,int size){if(page<0||page>100000||size<1||size>100)throw conflict("Pagination invalide.");}
    @Transactional(readOnly=true)
    public Map<String,Object> students(long group,int page,int size){
        pagination(page,size);one("SELECT id FROM digitization_class WHERE id=?",group);
        Long total=db.queryForObject("SELECT count(*) FROM digitization_roster WHERE external_class_id=?",Long.class,group);
        var rows=db.queryForList(ROSTER_VIEW+" WHERE r.external_class_id=? ORDER BY r.last_name_ar,r.first_name_ar,r.id LIMIT ? OFFSET ?",group,size,(long)page*size);
        return Map.of("content",rows,"totalElements",total,"page",page,"size",size);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> candidates(long rosterId,String query){
        Roster r=roster(rosterId);
        var info=one("SELECT r.last_name_ar,r.first_name_ar,d.class_group_id FROM digitization_roster r JOIN digitization_class d ON d.id=r.external_class_id WHERE r.id=?",rosterId);
        Long clazz=nullableId(info,"class_group_id");
        if(clazz==null)throw conflict("Associez d'abord la classe officielle à une classe de l'application.");
        String q;
        try {q=DigitizationFiles.normalized(DigitizationFiles.clean(query,100,"Recherche",false));}
        catch(IllegalArgumentException ex){throw conflict(ex.getMessage());}
        var candidates=db.queryForList("""
            SELECT s.id,s.student_number,p.last_name,p.first_name,p.birth_date,i.id AS other_identity_id,i.official_number AS other_official_number
            FROM pedagogical_class_roster se JOIN student s ON s.id=se.student_id JOIN person p ON p.id=s.person_id
            LEFT JOIN digitization_identity i ON i.student_id=s.id
            WHERE se.school_year_id=? AND se.current_class_group_id=? ORDER BY p.last_name,p.first_name,s.id
            """,r.year(),clazz);
        List<Map<String,Object>> result=new ArrayList<>();
        for(var c:candidates){
            String name=DigitizationFiles.normalized(str(c,"last_name")+" "+str(c,"first_name")+" "+str(c,"student_number"));
            if(!q.isBlank()&&!name.contains(q)&&!DigitizationFiles.normalized(str(c,"first_name")+" "+str(c,"last_name")).contains(q))continue;
            LocalDate b=date(c,"birth_date");
            boolean birthConflict=!compatible(b,r.birth()),exactBirth=b!=null&&b.equals(r.birth());
            int score=DigitizationMatching.score(str(info,"last_name_ar"),str(info,"first_name_ar"),str(c,"last_name"),str(c,"first_name"),exactBirth,birthConflict);
            var view=new LinkedHashMap<>(c);view.put("suggestion_score",score);view.put("birth_match",exactBirth);view.put("birth_conflict",birthConflict);
            result.add(view);
        }
        result.sort(Comparator.comparingInt((Map<String,Object> c)->((Number)c.get("suggestion_score")).intValue()).reversed());
        return result;
    }

    @Transactional
    public Map<String,Object> associate(long rosterId,long student,String user){
        lock();Roster r=roster(rosterId);Identity target=r.identity();
        Long clazz=nullableId(one("SELECT class_group_id FROM digitization_class WHERE id=?",r.group()),"class_group_id");
        if(clazz==null)throw conflict("Associez d'abord la classe.");
        if(!exists("SELECT EXISTS(SELECT 1 FROM pedagogical_class_roster WHERE student_id=? AND school_year_id=? AND current_class_group_id=?)",student,r.year(),clazz))
            throw conflict("L'élève choisi n'est pas inscrit dans la classe correspondante pour cette année.");
        checkCoreBirth(student,r.birth());
        var core=one("SELECT p.birth_date FROM student s JOIN person p ON p.id=s.person_id WHERE s.id=?",student);
        checkKnownBirth(target.id(),date(core,"birth_date"));
        if(target.studentId()!=null&&!target.studentId().equals(student))throw conflict("Retirez d'abord l'association existante.");
        Identity other=byStudent(student);
        if(other!=null&&other.id()!=target.id()){
            if(other.number()!=null&&target.number()!=null)throw conflict("Cet élève possède déjà un autre matricule officiel.");
            if(target.number()!=null){
                mergeIdentities(other,target,user);
            } else {
                mergeIdentities(target,other,user);target=other;
            }
        }
        Identity current=getIdentity(target.id());
        if(current.studentId()==null){
            db.update("UPDATE digitization_identity SET student_id=?,linked_by=?,linked_at=now() WHERE id=?",student,actor(user),target.id());
            event("STUDENT_ASSOCIATED",target.id(),null,student,user);
        }
        return one(ROSTER_VIEW+" WHERE r.id=?",rosterId);
    }
    /**
     * Explicit reconciliation when the Arabic spelling in a TXT differs from the XLSX.
     * Both rows must refer to the same external class and year; the official-number row is retained.
     * The provisional staging row alone is removed. No student, enrolment or note is removed.
     */
    @Transactional
    public Map<String,Object> reconcile(long officialRosterId,long provisionalRosterId,String user){
        lock();
        if(officialRosterId==provisionalRosterId)throw conflict("Sélectionnez deux lignes distinctes.");
        Roster official=roster(officialRosterId), provisional=roster(provisionalRosterId);
        if(official.year()!=provisional.year()||official.group()!=provisional.group())
            throw conflict("Les deux lignes doivent appartenir à la même année et à la même classe officielle.");
        if(official.identity().number()==null||provisional.identity().number()!=null)
            throw conflict("Conservez la ligne avec matricule officiel et choisissez une ligne provisoire sans matricule.");
        if(!compatible(official.birth(),provisional.birth()))throw conflict("Dates de naissance incompatibles.");
        checkCoreBirth(provisional.identity().studentId(),official.birth());
        checkCoreBirth(official.identity().studentId(),provisional.birth());
        // Remove the duplicate staging membership, then merge the provisional identity if safe.
        // Transaction rolls back on any conflict discovered by mergeIdentities.
        db.update("DELETE FROM digitization_roster WHERE id=?",provisionalRosterId);
        mergeIdentities(provisional.identity(),official.identity(),user);
        if(official.birth()==null&&provisional.birth()!=null){
            checkKnownBirth(official.identity().id(),provisional.birth());
            db.update("UPDATE digitization_roster SET birth_date=?,updated_at=now() WHERE id=?",provisional.birth(),officialRosterId);
        }
        event("ROSTER_RECONCILED",officialRosterId,provisionalRosterId,officialRosterId,user);
        return one(ROSTER_VIEW+" WHERE r.id=?",officialRosterId);
    }

    @Transactional
    public void unlink(long identityId,boolean confirmed,String user){
        if(!confirmed)throw conflict("Confirmez le retrait de cette association pour toutes les années.");
        lock();Identity i=getIdentity(identityId);
        if(i.studentId()!=null){
            if(exists("SELECT EXISTS(SELECT 1 FROM provisional_pedagogical_enrollment pe JOIN digitization_roster r ON r.id=pe.roster_id WHERE r.identity_id=?)",identityId))
                throw conflict("Identité utilisée dans une inscription pédagogique provisoire. Ne dissociez pas un élève ayant un historique pédagogique ; contactez l'administration pour corriger le dossier.");
            db.update("UPDATE digitization_identity SET student_id=NULL,linked_by=NULL,linked_at=NULL WHERE id=?",identityId);
            event("STUDENT_UNLINKED",identityId,i.studentId(),null,user);
        }
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> subjectRefs(long group){
        one("SELECT id FROM digitization_class WHERE id=?",group);
        return db.queryForList("""
            SELECT r.*,s.name AS internal_subject,p.last_name AS teacher_last_name,p.first_name AS teacher_first_name
            FROM digitization_subject_ref r LEFT JOIN teaching_assignment ta ON ta.id=r.teaching_assignment_id
            LEFT JOIN subject s ON s.id=ta.subject_id LEFT JOIN teacher t ON t.id=ta.teacher_id
            LEFT JOIN employee e ON e.id=t.employee_id LEFT JOIN person p ON p.id=e.person_id
            WHERE r.external_class_id=? ORDER BY r.term,r.subject_label,r.id
            """,group);
    }
    @Transactional(readOnly=true)
    public List<Map<String,Object>> assignments(long group){
        var g=one("SELECT * FROM digitization_class WHERE id=?",group);
        Long clazz=nullableId(g,"class_group_id");if(clazz==null)return List.of();
        return db.queryForList("""
            SELECT ta.id,ta.teacher_id,ta.subject_id,s.name AS subject,p.last_name,p.first_name,ta.status,ta.start_date,ta.end_date
            FROM teaching_assignment ta JOIN subject s ON s.id=ta.subject_id JOIN teacher t ON t.id=ta.teacher_id
            JOIN employee e ON e.id=t.employee_id JOIN person p ON p.id=e.person_id
            WHERE ta.school_year_id=? AND ta.class_group_id=? ORDER BY s.name,p.last_name,p.first_name,ta.start_date DESC
            """,id(g,"school_year_id"),clazz);
    }
    @Transactional
    public Map<String,Object> mapSubject(long ref,Long assignment,String user){
        lock();
        var m=one("SELECT r.*,d.school_year_id,d.class_group_id FROM digitization_subject_ref r JOIN digitization_class d ON d.id=r.external_class_id WHERE r.id=?",ref);
        Long clazz=nullableId(m,"class_group_id");
        if(assignment!=null&&(clazz==null||!exists("SELECT EXISTS(SELECT 1 FROM teaching_assignment WHERE id=? AND school_year_id=? AND class_group_id=?)",assignment,id(m,"school_year_id"),clazz)))
            throw conflict("L'affectation doit appartenir à la classe et à l'année associées.");
        Long prev=nullableId(m,"teaching_assignment_id");
        if(!Objects.equals(prev,assignment)){
            db.update("UPDATE digitization_subject_ref SET teaching_assignment_id=? WHERE id=?",assignment,ref);
            event("SUBJECT_MAPPED",ref,prev,assignment,user);
        }
        return one("SELECT * FROM digitization_subject_ref WHERE id=?",ref);
    }
    @Transactional(readOnly=true)
    public Map<String,Object> imports(long year,int page,int size){
        pagination(page,size);year(year);
        return Map.of("content",db.queryForList("SELECT * FROM digitization_import WHERE school_year_id=? ORDER BY imported_at DESC,id DESC LIMIT ? OFFSET ?",year,size,(long)page*size),
            "totalElements",db.queryForObject("SELECT count(*) FROM digitization_import WHERE school_year_id=?",Long.class,year),"page",page,"size",size);
    }
}
