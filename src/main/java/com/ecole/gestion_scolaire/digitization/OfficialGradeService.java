package com.ecole.gestion_scolaire.digitization;

import com.ecole.gestion_scolaire.common.exception.BusinessRuleException;
import com.ecole.gestion_scolaire.common.exception.ResourceNotFoundException;
import com.ecole.gestion_scolaire.parentportal.dto.ParentPortalDtos.GradeItem;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.*;

/** Official results are independent of every pedagogical grade and teacher report. */
@Service
public class OfficialGradeService {
    private final JdbcTemplate db;
    public OfficialGradeService(JdbcTemplate db){this.db=db;}

    private record PlanRow(DigitizationFiles.OfficialGradeRow source,Map<String,Object> mapping,
        Map<String,Object> current,List<Map<String,Object>> previous,String error) {}
    private record Plan(List<PlanRow> rows,String mappingHash,String token,Map<String,Object> duplicate) {}

    private static BusinessRuleException conflict(String msg){return new BusinessRuleException(msg);}
    private static long id(Map<String,Object> row,String key){return ((Number)row.get(key)).longValue();}
    private static Long nullableId(Map<String,Object> row,String key){return row==null||row.get(key)==null?null:id(row,key);}
    private static String text(Map<String,Object> row,String key){return row==null?null:Objects.toString(row.get(key),null);}
    private static LocalDate date(Map<String,Object> row,String key){
        Object d=row.get(key);return d==null?null:d instanceof LocalDate a?a:d instanceof java.sql.Date a?a.toLocalDate():LocalDate.parse(d.toString());
    }
    private static BigDecimal decimal(Object value){return value==null?null:value instanceof BigDecimal d?d:new BigDecimal(value.toString());}
    private static boolean truth(Object x){return Boolean.TRUE.equals(x)||x instanceof Number n&&n.intValue()!=0;}
    private static boolean compatible(LocalDate a,LocalDate b){return a==null||b==null||a.equals(b);}
    private static Map<String,Object> map(Object... pairs){
        Map<String,Object> m=new LinkedHashMap<>();
        for(int i=0;i<pairs.length;i+=2)m.put((String)pairs[i],pairs[i+1]);
        return m;
    }
    private Map<String,Object> optional(String sql,Object... params){
        var rows=db.queryForList(sql,params);return rows.isEmpty()?null:rows.get(0);
    }
    private Map<String,Object> required(String sql,Object... params){
        var row=optional(sql,params);if(row==null)throw new ResourceNotFoundException("Enregistrement de notes officielles introuvable.");return row;
    }
    private long count(String sql,Object... params){return Objects.requireNonNull(db.queryForObject(sql,Long.class,params));}
    private static void page(int page,int size){if(page<0||page>100000||size<1||size>100)throw conflict("Pagination invalide.");}
    private void lock(){db.execute("LOCK TABLE digitization_identity IN SHARE ROW EXCLUSIVE MODE");}
    private void event(long batch,String action,int count,String actor){
        db.update("INSERT INTO digitization_grade_event(batch_id,action,actor,affected_count) VALUES(?,?,?,?)",batch,action,DigitizationFiles.clean(actor,150,"Utilisateur",true),count);
    }
    private static String hash(byte[] bytes){
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}
        catch(NoSuchAlgorithmException ex){throw new IllegalStateException(ex);}
    }
    private static String hash(StringBuilder value){return hash(value.toString().getBytes(StandardCharsets.UTF_8));}
    private static void digestPart(StringBuilder b,Object... parts){
        for(Object p:parts){String s=p==null?"":p.toString();b.append(p==null?-1:s.length()).append(':').append(s).append('|');}
    }

    private Map<String,Object> mapping(long year,DigitizationFiles.OfficialGradeRow row){
        var p=row.pupil();var ref=row.subject();
        return optional("""
            SELECT r.id AS roster_id,r.name_key,r.birth_date AS roster_birth,
              i.student_id,d.class_group_id,cg.name AS class_name,
              ref.id AS subject_ref_id,ref.subject_label,ta.id AS assignment_id,
              ta.school_year_id AS assignment_year,ta.class_group_id AS assignment_class,
              ta.subject_id,su.name AS subject_name,person.birth_date AS internal_birth,
              person.last_name AS last_name_fr,person.first_name AS first_name_fr,
              EXISTS(SELECT 1 FROM pedagogical_class_roster se WHERE se.student_id=i.student_id
                AND se.school_year_id=d.school_year_id AND se.current_class_group_id=d.class_group_id) AS enrolled
            FROM digitization_class d
            JOIN digitization_roster r ON r.external_class_id=d.id AND r.school_year_id=d.school_year_id
            JOIN digitization_identity i ON i.id=r.identity_id
            LEFT JOIN class_group cg ON cg.id=d.class_group_id AND cg.school_year_id=d.school_year_id
            LEFT JOIN student st ON st.id=i.student_id LEFT JOIN person ON person.id=st.person_id
            LEFT JOIN digitization_subject_ref ref ON ref.external_class_id=d.id AND ref.term=? AND ref.official_subject_code=?
            LEFT JOIN teaching_assignment ta ON ta.id=ref.teaching_assignment_id
            LEFT JOIN subject su ON su.id=ta.subject_id
            WHERE d.school_year_id=? AND d.class_key=? AND d.official_code=? AND i.official_number=?
            """,ref.term(),ref.subjectCode(),year,p.group().key(),p.group().code(),p.number());
    }

    private String mappingError(long year,DigitizationFiles.OfficialGradeRow row,Map<String,Object> m){
        if(m==null)return "Identité ou code classe introuvable. Importez d'abord le classeur dans l'onglet des identités.";
        if(nullableId(m,"class_group_id")==null||text(m,"class_name")==null)return "Classe officielle non associée.";
        if(nullableId(m,"student_id")==null)return "Élève non associé.";
        if(!truth(m.get("enrolled")))return "Élève non inscrit dans la classe interne correspondante.";
        if(!Objects.equals(row.pupil().nameKey(),text(m,"name_key")))return "Nom officiel différent de l'identité de phase 1.";
        if(!compatible(row.pupil().birthDate(),date(m,"roster_birth"))||!compatible(row.pupil().birthDate(),date(m,"internal_birth"))
            ||!compatible(date(m,"roster_birth"),date(m,"internal_birth")))return "Dates de naissance incompatibles.";
        if(nullableId(m,"assignment_id")==null||nullableId(m,"subject_id")==null||text(m,"subject_name")==null)
            return "Matière officielle non associée à une affectation.";
        if(!Objects.equals(nullableId(m,"assignment_year"),year)||!Objects.equals(nullableId(m,"assignment_class"),nullableId(m,"class_group_id")))
            return "Affectation incompatible avec la classe ou l'année.";
        if(!DigitizationFiles.normalized(row.subject().subjectLabel()).equals(DigitizationFiles.normalized(text(m,"subject_label"))))
            return "Libellé de matière officiel différent de celui associé.";
        return null;
    }
    private Map<String,Object> current(long year,long student,long subject,int term){
        return optional("""
            SELECT g.id AS grade_id,g.current_revision_id,g.published_revision_id,g.published_at,v.observation,v.advice
            FROM digitization_official_grade g LEFT JOIN digitization_grade_revision v ON v.id=g.current_revision_id
            WHERE g.school_year_id=? AND g.student_id=? AND g.subject_id=? AND g.term=?
            """,year,student,subject,term);
    }
    private List<Map<String,Object>> components(Long revision){
        if(revision==null)return List.of();
        return db.queryForList("""
            SELECT id,component_code,label,display_order,max_score,score,mark_status
            FROM digitization_grade_cell WHERE revision_id=? ORDER BY display_order
            """,revision);
    }

    private Plan plan(long year,byte[] content,DigitizationFiles.GradeWorkbook workbook,boolean withDetails){
        var y=required("SELECT id,start_date,end_date FROM school_year WHERE id=?",year);
        if(!Objects.equals(workbook.identities().startYear(),date(y,"start_date").getYear()))
            throw conflict("L'année scolaire du fichier ne correspond pas à l'année sélectionnée.");
        var rows=new ArrayList<PlanRow>();Set<String> keys=new HashSet<>();
        StringBuilder mappings=new StringBuilder(),state=new StringBuilder();
        digestPart(mappings,year);
        for(var source:workbook.rows()){
            var m=mapping(year,source);String error=mappingError(year,source,m);
            Map<String,Object> before=null;
            if(error==null){
                String key=id(m,"student_id")+":"+id(m,"subject_id")+":"+source.subject().term();
                if(!keys.add(key))error="Plusieurs références officielles aboutissent au même élève, matière et trimestre.";
                else before=current(year,id(m,"student_id"),id(m,"subject_id"),source.subject().term());
            }
            digestPart(mappings,source.pupil().number(),source.pupil().group().code(),source.subject().subjectCode(),source.subject().term(),
                nullableId(m,"roster_id"),nullableId(m,"subject_ref_id"),nullableId(m,"assignment_id"),nullableId(m,"class_group_id"),
                nullableId(m,"student_id"),nullableId(m,"subject_id"),error);
            digestPart(state,nullableId(before,"grade_id"),nullableId(before,"current_revision_id"),nullableId(before,"published_revision_id"));
            rows.add(new PlanRow(source,m,before,withDetails?components(nullableId(before,"current_revision_id")):List.of(),error));
        }
        String mappingHash=hash(mappings),fileHash=hash(content);
        digestPart(state,year,fileHash,mappingHash);
        var duplicate=optional("SELECT id FROM digitization_grade_batch WHERE school_year_id=? AND sha256=? AND mapping_sha256=?",year,fileHash,mappingHash);
        return new Plan(List.copyOf(rows),mappingHash,hash(state),duplicate);
    }
    private static boolean sameNumber(Object old,BigDecimal value){
        BigDecimal previous=decimal(old);return previous==null?value==null:value!=null&&previous.compareTo(value)==0;
    }
    private static String change(PlanRow r){
        if(r.error()!=null)return "BLOCKED";
        if(nullableId(r.current(),"current_revision_id")==null)return "NEW";
        var s=r.source();
        if(!Objects.equals(s.observation(),text(r.current(),"observation"))||!Objects.equals(s.advice(),text(r.current(),"advice"))
            ||r.previous().size()!=s.components().size())return "UPDATED";
        for(int i=0;i<r.previous().size();i++){
            var old=r.previous().get(i);var c=s.components().get(i);
            if(!Objects.equals(old.get("component_code"),c.code())||!Objects.equals(old.get("label"),c.label())
                ||!Objects.equals(old.get("mark_status"),c.status().name())||!sameNumber(old.get("score"),c.score())
                ||!sameNumber(old.get("max_score"),c.maxScore()))return "UPDATED";
        }
        return "UNCHANGED";
    }
    /** The teacher's individual evaluations are contextual evidence, never averaged or rewritten automatically. */
    private Map<String,Object> teacherContext(long year,PlanRow row){
        var m=row.mapping();long student=id(m,"student_id"),subject=id(m,"subject_id"),clazz=id(m,"class_group_id");
        var periods=db.queryForList("""
            SELECT DISTINCT c.evaluation_from,c.evaluation_to
            FROM term_evaluation_campaign c
            JOIN class_group cg ON cg.id=? JOIN level l ON l.id=cg.level_id JOIN cycle cy ON cy.id=l.cycle_id
            WHERE c.school_year_id=? AND c.trimester=? AND (c.cycle_code IS NULL OR c.cycle_code=cy.code)
              AND (NOT EXISTS(SELECT 1 FROM term_evaluation_campaign_class cc WHERE cc.campaign_id=c.id)
              OR EXISTS(SELECT 1 FROM term_evaluation_campaign_class cc WHERE cc.campaign_id=c.id AND cc.class_group_id=cg.id))
            """,clazz,year,row.source().subject().term());
        var individual=db.queryForList("""
            SELECT 'TEACHER_EVALUATION' AS source,e.id AS evaluation_id,e.title,e.evaluation_date AS assessment_date,
                e.max_score,g.score,CASE WHEN g.absent THEN 'ABSENT' ELSE e.status END AS status
            FROM teacher_evaluation_grade g JOIN teacher_evaluation e ON e.id=g.evaluation_id
            JOIN teaching_assignment ta ON ta.id=e.teaching_assignment_id
            WHERE ta.school_year_id=? AND ta.class_group_id=? AND ta.subject_id=? AND g.student_id=?
              AND e.status NOT IN ('CANCELLED','DELETED')
            UNION ALL
            SELECT 'ASSESSMENT',a.id,a.title,a.assessment_date,a.max_score,g.score,g.grade_status
            FROM grade g JOIN assessment a ON a.id=g.assessment_id JOIN teaching_assignment ta ON ta.id=a.teaching_assignment_id
            WHERE ta.school_year_id=? AND ta.class_group_id=? AND ta.subject_id=? AND g.student_id=?
              AND a.status NOT IN ('CANCELLED','DELETED')
            ORDER BY assessment_date,evaluation_id
            """,year,clazz,subject,student,year,clazz,subject,student);
        LocalDate from=null,to=null;
        if(periods.size()==1){
            from=date(periods.get(0),"evaluation_from");to=date(periods.get(0),"evaluation_to");
            final LocalDate first=from,last=to;
            individual=individual.stream().filter(r->{LocalDate day=date(r,"assessment_date");return day!=null&&!day.isBefore(first)&&!day.isAfter(last);}).toList();
        }
        return map("scope",periods.size()==1?"TERM":"SCHOOL_YEAR","from",from,"to",to,"notes",individual);
    }

    @Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Map<String,Object> preview(long year,String filename,byte[] content,DigitizationFiles.GradeWorkbook workbook){
        Plan plan=plan(year,content,workbook,true);
        int blocked=0,added=0,changed=0,same=0,missing=0,absent=0,exempt=0,cleared=0,clearedComments=0;
        List<Map<String,Object>> rows=new ArrayList<>();
        for(var r:plan.rows()){
            var p=r.source();var m=r.mapping();String change=change(r);
            switch(change){case "BLOCKED"->blocked++;case "NEW"->added++;case "UPDATED"->changed++;default->same++;}
            for(var c:p.components()){
                switch(c.status()){case MISSING->missing++;case ABSENT->absent++;case EXEMPT->exempt++;default->{}}
                if(c.status()==DigitizationFiles.GradeStatus.MISSING&&r.previous().stream().anyMatch(x->Objects.equals(x.get("component_code"),c.code())&&!"MISSING".equals(x.get("mark_status"))))cleared++;
            }
            for(var old:r.previous())if(!"MISSING".equals(old.get("mark_status"))
                &&p.components().stream().noneMatch(c->Objects.equals(c.code(),old.get("component_code"))))cleared++;
            if(text(r.current(),"observation")!=null&&p.observation()==null)clearedComments++;
            if(text(r.current(),"advice")!=null&&p.advice()==null)clearedComments++;
            Long currentId=nullableId(r.current(),"current_revision_id"),publishedId=nullableId(r.current(),"published_revision_id");
            List<Map<String,Object>> published=Objects.equals(currentId,publishedId)?r.previous():components(publishedId);
            rows.add(map("officialNumber",p.pupil().number(),"lastNameAr",p.pupil().lastName(),"firstNameAr",p.pupil().firstName(),
                "classLabel",p.pupil().group().label(),"classCode",p.pupil().group().code(),"term",p.subject().term(),"officialSubject",p.subject().subjectLabel(),
                "subjectCode",p.subject().subjectCode(),"studentId",nullableId(m,"student_id"),"studentLastName",text(m,"last_name_fr"),
                "studentFirstName",text(m,"first_name_fr"),"internalSubject",text(m,"subject_name"),"className",text(m,"class_name"),
                "change",change,"error",r.error(),"components",p.components(),"observation",p.observation(),"advice",p.advice(),
                "previousRevisionId",nullableId(r.current(),"current_revision_id"),"publishedRevisionId",nullableId(r.current(),"published_revision_id"),
                "previousComponents",r.previous(),"publishedComponents",published,"previousObservation",text(r.current(),"observation"),"previousAdvice",text(r.current(),"advice"),
                "teacherContext",r.error()==null?teacherContext(year,r):null));
        }
        return map("schoolYearId",year,"fileName",filename,"rowCount",rows.size(),"pupilCount",workbook.identities().pupils().size(),
            "newCount",added,"updatedCount",changed,"unchangedCount",same,"blockedCount",blocked,
            "missingCount",missing,"absentCount",absent,"exemptCount",exempt,"clearedCount",cleared,"clearedCommentCount",clearedComments,
            "duplicateBatchId",nullableId(plan.duplicate(),"id"),"canImport",plan.duplicate()==null,
            "previewToken",plan.token(),"rows",rows,"teacherGradesModified",false,
            "publicationRequired",true);
    }

    @Transactional
    public Map<String,Object> importGrades(long year,String filename,byte[] content,DigitizationFiles.GradeWorkbook workbook,
                                            String previewToken,String actor){
        lock();Plan plan=plan(year,content,workbook,false);
        if(plan.duplicate()!=null)return map("duplicate",true,"batchId",id(plan.duplicate(),"id"),"teacherGradesModified",false);
        if(previewToken==null||!previewToken.equals(plan.token()))throw conflict("L'analyse n'est plus à jour. Analysez à nouveau le fichier avant de confirmer.");
        String safe=DigitizationFiles.clean(filename.replace('\\','/').replaceAll("^.*/",""),255,"Nom de fichier",true);
        if(plan.rows().stream().anyMatch(r->r.error()!=null)){
            Long pending=db.queryForObject("""
                INSERT INTO digitization_grade_pending(school_year_id,file_name,sha256,content,row_count,imported_by)
                VALUES(?,?,?,?,?,?) ON CONFLICT(school_year_id,sha256) DO UPDATE SET file_name=EXCLUDED.file_name
                RETURNING id
                """,Long.class,year,safe,hash(content),content,plan.rows().size(),DigitizationFiles.clean(actor,150,"Utilisateur",true));
            return map("duplicate",false,"pending",true,"pendingId",pending,"rowCount",plan.rows().size(),"publicationRequired",true,"teacherGradesModified",false);
        }
        Long batch=db.queryForObject("""
            INSERT INTO digitization_grade_batch(school_year_id,file_name,sha256,mapping_sha256,row_count,imported_by)
            VALUES(?,?,?,?,?,?) RETURNING id
            """,Long.class,year,safe,hash(content),plan.mappingHash(),plan.rows().size(),DigitizationFiles.clean(actor,150,"Utilisateur",true));
        for(var r:plan.rows()){
            var m=r.mapping();var s=r.source();
            Long grade=nullableId(r.current(),"grade_id");
            if(grade==null)grade=db.queryForObject("""
                INSERT INTO digitization_official_grade(school_year_id,student_id,subject_id,term) VALUES(?,?,?,?) RETURNING id
                """,Long.class,year,id(m,"student_id"),id(m,"subject_id"),s.subject().term());
            Long revision=db.queryForObject("""
                INSERT INTO digitization_grade_revision(grade_id,batch_id,previous_revision_id,roster_id,subject_ref_id,assignment_id,
                 class_group_id,class_name,subject_name,official_class_code,official_subject_code,official_number,official_name_key,birth_date,observation,advice)
                VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) RETURNING id
                """,Long.class,grade,batch,nullableId(r.current(),"current_revision_id"),id(m,"roster_id"),id(m,"subject_ref_id"),id(m,"assignment_id"),
                id(m,"class_group_id"),text(m,"class_name"),text(m,"subject_name"),s.pupil().group().code(),s.subject().subjectCode(),
                s.pupil().number(),s.pupil().nameKey(),s.pupil().birthDate(),s.observation(),s.advice());
            for(var c:s.components())db.update("""
                INSERT INTO digitization_grade_cell(revision_id,component_code,label,display_order,max_score,score,mark_status)
                VALUES(?,?,?,?,?,?,?)
                """,revision,c.code(),c.label(),c.order(),c.maxScore(),c.score(),c.status().name());
            db.update("UPDATE digitization_official_grade SET current_revision_id=? WHERE id=?",revision,grade);
        }
        event(batch,"IMPORTED",plan.rows().size(),actor);
        db.update("UPDATE digitization_grade_pending SET integrated_batch_id=?,integrated_at=now() WHERE school_year_id=? AND sha256=? AND integrated_batch_id IS NULL",batch,year,hash(content));
        return map("duplicate",false,"batchId",batch,"rowCount",plan.rows().size(),"publicationRequired",true,"teacherGradesModified",false);
    }

    @Transactional(readOnly=true)
    public Map<String,Object> pending(long year,int page,int size){
        page(page,size);required("SELECT id FROM school_year WHERE id=?",year);
        return map("content",db.queryForList("SELECT id,school_year_id,file_name,row_count,imported_by,imported_at,integrated_batch_id FROM digitization_grade_pending WHERE school_year_id=? ORDER BY id DESC LIMIT ? OFFSET ?",year,size,(long)page*size),
            "totalElements",count("SELECT count(*) FROM digitization_grade_pending WHERE school_year_id=?",year),"page",page,"size",size);
    }
    @Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Map<String,Object> pendingPreview(long pendingId){
        var p=required("SELECT * FROM digitization_grade_pending WHERE id=?",pendingId);
        byte[] content=(byte[])p.get("content");String name=text(p,"file_name");
        return preview(id(p,"school_year_id"),name,content,DigitizationFiles.parseGrades(name,content));
    }
    @Transactional
    public Map<String,Object> integratePending(long pendingId,String token,String actor){
        lock();var p=required("SELECT * FROM digitization_grade_pending WHERE id=? FOR UPDATE",pendingId);
        if(p.get("integrated_batch_id")!=null)return map("duplicate",true,"batchId",p.get("integrated_batch_id"));
        byte[] content=(byte[])p.get("content");String name=text(p,"file_name");long year=id(p,"school_year_id");
        var workbook=DigitizationFiles.parseGrades(name,content);
        var plan=plan(year,content,workbook,false);
        if(plan.rows().stream().anyMatch(r->r.error()!=null))throw conflict("Des associations restent à résoudre. Le fichier est conservé.");
        var result=importGrades(year,name,content,workbook,token,actor);
        db.update("UPDATE digitization_grade_pending SET integrated_batch_id=?,integrated_at=now() WHERE id=?",result.get("batchId"),pendingId);
        return result;
    }

    private Map<String,Object> batch(long id){return required("SELECT * FROM digitization_grade_batch WHERE id=?",id);}
    private void validateBatch(long id,boolean onlyCurrent){
        long expected=id(batch(id),"row_count");
        long valid=count("""
            SELECT count(*) FROM digitization_grade_revision v JOIN digitization_grade_valid_revision ok ON ok.revision_id=v.id
            JOIN digitization_official_grade g ON g.id=v.grade_id WHERE v.batch_id=?
            """+(onlyCurrent?" AND g.current_revision_id=v.id":""),id);
        if(valid!=expected)throw conflict(onlyCurrent?
            "Des versions ont été remplacées ou leurs associations ont changé : publication refusée. Vérifiez le lot.":
            "Les associations de ce lot ne sont plus valides. Restauration refusée.");
    }
    private static void confirm(boolean confirmed){if(!confirmed)throw conflict("Une confirmation explicite est requise.");}
    @Transactional
    public Map<String,Object> publish(long batchId,boolean confirmed,String actor){
        confirm(confirmed);lock();validateBatch(batchId,true);
        int n=db.update("""
            UPDATE digitization_official_grade SET published_revision_id=current_revision_id,published_at=now()
            WHERE current_revision_id IN(SELECT id FROM digitization_grade_revision WHERE batch_id=?)
              AND (published_revision_id IS NULL OR published_revision_id<>current_revision_id)
            """,batchId);
        if(n>0)event(batchId,"PUBLISHED",n,actor);
        return map("batchId",batchId,"publishedCount",n);
    }
    @Transactional
    public Map<String,Object> unpublish(long batchId,boolean confirmed,String actor){
        confirm(confirmed);lock();batch(batchId);
        int n=db.update("""
            UPDATE digitization_official_grade SET published_revision_id=NULL,published_at=NULL
            WHERE published_revision_id IN(SELECT id FROM digitization_grade_revision WHERE batch_id=?)
            """,batchId);
        if(n>0)event(batchId,"UNPUBLISHED",n,actor);
        return map("batchId",batchId,"unpublishedCount",n);
    }
    @Transactional
    public Map<String,Object> restore(long batchId,boolean confirmed,String actor){
        confirm(confirmed);lock();validateBatch(batchId,false);
        int n=db.update("""
            UPDATE digitization_official_grade
            SET current_revision_id=(SELECT v.id FROM digitization_grade_revision v WHERE v.batch_id=? AND v.grade_id=digitization_official_grade.id)
            WHERE id IN(SELECT grade_id FROM digitization_grade_revision WHERE batch_id=?)
            AND (current_revision_id IS NULL OR current_revision_id<>(SELECT v.id FROM digitization_grade_revision v WHERE v.batch_id=? AND v.grade_id=digitization_official_grade.id))
            """,batchId,batchId,batchId);
        if(n>0)event(batchId,"RESTORED",n,actor);
        return map("batchId",batchId,"restoredCount",n,"publicationRequired",true);
    }

    @Transactional(readOnly=true)
    public Map<String,Object> batches(long year,int page,int size){
        page(page,size);required("SELECT id FROM school_year WHERE id=?",year);
        var rows=db.queryForList("""
            SELECT b.id,b.file_name,b.row_count,b.imported_by,b.imported_at,
              (SELECT count(*) FROM digitization_grade_revision v JOIN digitization_official_grade g ON g.current_revision_id=v.id WHERE v.batch_id=b.id) AS current_count,
              (SELECT count(*) FROM digitization_grade_revision v JOIN digitization_official_grade g ON g.published_revision_id=v.id WHERE v.batch_id=b.id) AS published_count,
              (SELECT count(*) FROM digitization_grade_valid_revision v WHERE v.batch_id=b.id) AS valid_count
            FROM digitization_grade_batch b WHERE b.school_year_id=? ORDER BY b.imported_at DESC,b.id DESC LIMIT ? OFFSET ?
            """,year,size,(long)page*size);
        return map("content",rows,"totalElements",count("SELECT count(*) FROM digitization_grade_batch WHERE school_year_id=?",year),"page",page,"size",size);
    }
    private static final String ADMIN_REVISION_VIEW="""
        SELECT v.*,g.school_year_id,g.student_id,g.subject_id,g.term,p.last_name,p.first_name,
               g.current_revision_id,g.published_revision_id,g.published_at,b.file_name,b.imported_by,b.imported_at,
               EXISTS(SELECT 1 FROM digitization_grade_valid_revision ok WHERE ok.revision_id=v.id) AS valid_mapping
        FROM digitization_grade_revision v JOIN digitization_official_grade g ON g.id=v.grade_id
        JOIN digitization_grade_batch b ON b.id=v.batch_id
        JOIN student st ON st.id=g.student_id JOIN person p ON p.id=st.person_id
        """;
    private List<Map<String,Object>> expanded(List<Map<String,Object>> source){
        List<Map<String,Object>> rows=new ArrayList<>();
        for(var raw:source){
            var row=new LinkedHashMap<String,Object>(raw);row.put("components",components(id(row,"id")));
            row.put("previousComponents",components(nullableId(row,"previous_revision_id")));
            Long published=nullableId(row,"published_revision_id");
            row.put("publishedComponents",Objects.equals(published,id(row,"id"))?row.get("components"):components(published));
            rows.add(row);
        }
        return rows;
    }
    @Transactional(readOnly=true)
    public Map<String,Object> currentResults(long year,Integer term,Long classId,Long studentId,Long subjectId,int page,int size){
        page(page,size);required("SELECT id FROM school_year WHERE id=?",year);
        if(term!=null&&(term<1||term>3))throw conflict("Trimestre invalide.");
        StringBuilder filter=new StringBuilder(" WHERE g.current_revision_id=v.id AND g.school_year_id=?");
        List<Object> params=new ArrayList<>(List.of(year));
        if(term!=null){filter.append(" AND g.term=?");params.add(term);}
        if(classId!=null){filter.append(" AND v.class_group_id=?");params.add(classId);}
        if(studentId!=null){filter.append(" AND g.student_id=?");params.add(studentId);}
        if(subjectId!=null){filter.append(" AND g.subject_id=?");params.add(subjectId);}
        long total=count("SELECT count(*) FROM digitization_grade_revision v JOIN digitization_official_grade g ON g.id=v.grade_id"+filter,params.toArray());
        params.add(size);params.add((long)page*size);
        var rows=expanded(db.queryForList(ADMIN_REVISION_VIEW+filter+" ORDER BY v.class_name,p.last_name,p.first_name,g.term,v.subject_name,v.id LIMIT ? OFFSET ?",params.toArray()));
        return map("content",rows,"totalElements",total,"page",page,"size",size);
    }
    @Transactional(readOnly=true)
    public Map<String,Object> batchRows(long batchId,int page,int size){
        page(page,size);var batch=batch(batchId);
        var rows=expanded(db.queryForList(ADMIN_REVISION_VIEW+" WHERE v.batch_id=? ORDER BY v.class_name,p.last_name,p.first_name,v.subject_name,v.id LIMIT ? OFFSET ?",batchId,size,(long)page*size));
        return map("batch",batch,"content",rows,"totalElements",id(batch,"row_count"),"page",page,"size",size);
    }
    @Transactional(readOnly=true)
    public Map<String,Object> history(long gradeId,int page,int size){
        page(page,size);required("SELECT id FROM digitization_official_grade WHERE id=?",gradeId);
        return map("content",expanded(db.queryForList(ADMIN_REVISION_VIEW+" WHERE v.grade_id=? ORDER BY v.id DESC LIMIT ? OFFSET ?",gradeId,size,(long)page*size)),
            "totalElements",count("SELECT count(*) FROM digitization_grade_revision WHERE grade_id=?",gradeId),"page",page,"size",size);
    }
    @Transactional(readOnly=true)
    public Map<String,Object> events(long batchId,int page,int size){
        page(page,size);batch(batchId);
        return map("content",db.queryForList("SELECT * FROM digitization_grade_event WHERE batch_id=? ORDER BY id DESC LIMIT ? OFFSET ?",batchId,size,(long)page*size),
            "totalElements",count("SELECT count(*) FROM digitization_grade_event WHERE batch_id=?",batchId),"page",page,"size",size);
    }

    private static final String PARENT_OWNERSHIP="""
        EXISTS(SELECT 1 FROM student_guardian sg JOIN guardian gu ON gu.id=sg.guardian_id
        JOIN user_account u ON u.person_id=gu.person_id
        WHERE sg.student_id=g.student_id AND sg.active=TRUE AND gu.status<>'ARCHIVED' AND u.username=?
          AND (sg.valid_from IS NULL OR sg.valid_from<=CURRENT_DATE)
          AND (sg.valid_until IS NULL OR sg.valid_until>=CURRENT_DATE))
        """;
    /** No batch IDs, draft revisions, teacher entries, internal comparisons or import actor leave this query. */
    @Transactional(readOnly=true)
    public List<Map<String,Object>> publishedForParent(String username,long student,Long year){
        var rows=bulletinRowsForParent(username,student,year);
        return rows.stream().map(r->{var copy=new LinkedHashMap<String,Object>(r);copy.remove("external_class_id");copy.remove("identity_id");copy.remove("class_group_id");copy.remove("official_subject");return (Map<String,Object>)copy;}).toList();
    }
    @Transactional(readOnly=true)
    public List<Map<String,Object>> bulletinRowsForParent(String username,long student,Long year){
        // Ownership is in the read query, not trusted from a selected client-side child.
        var params=new ArrayList<Object>(List.of(student,username));
        String sql="""
            SELECT g.school_year_id,y.label AS school_year,g.term,g.subject_id,v.subject_name,v.class_name,
                   dr.external_class_id,dr.identity_id,v.class_group_id,ref.subject_label AS official_subject,
                   g.published_at,CAST(g.published_at AS DATE) AS published_date,
                   v.observation,v.advice,v.id AS revision_id
            FROM digitization_official_grade g JOIN digitization_grade_revision v ON v.id=g.published_revision_id
            JOIN digitization_grade_valid_revision ok ON ok.revision_id=v.id
            JOIN school_year y ON y.id=g.school_year_id
            JOIN digitization_roster dr ON dr.id=v.roster_id
            JOIN digitization_subject_ref ref ON ref.id=v.subject_ref_id
            WHERE g.student_id=? AND EXISTS(SELECT 1 FROM student_enrollment se WHERE se.student_id=g.student_id
              AND se.school_year_id=g.school_year_id AND se.current_class_group_id=v.class_group_id) AND
            """+PARENT_OWNERSHIP;
        if(year!=null){sql+=" AND g.school_year_id=?";params.add(year);}
        var rows=db.queryForList(sql+" ORDER BY g.school_year_id DESC,g.term DESC,v.subject_name,g.id",params.toArray());
        var result=new ArrayList<Map<String,Object>>();
        for(var raw:rows){
            var row=new LinkedHashMap<String,Object>(raw);long revision=id(row,"revision_id");row.remove("revision_id");
            row.put("components",components(revision));result.add(row);
        }
        return result;
    }
    /** Compatibility payload for the existing parent grades screen, with official published notes only. */
    @Transactional(readOnly=true)
    public List<GradeItem> legacyParentGrades(String username,long student){
        List<GradeItem> list=new ArrayList<>();
        for(var row:publishedForParent(username,student,null)){
            @SuppressWarnings("unchecked") var cells=(List<Map<String,Object>>)row.get("components");
            for(var c:cells){
                String type=switch(text(c,"component_code")){
                    case "01"->"Contrôle continu";case "02"->"Travaux pratiques / expression orale";case "03"->"Devoir";
                    case "05"->"Projet";case "09"->"Examen";default->text(c,"label");
                };
                String status=text(c,"mark_status");
                String comment=String.join(" · ", java.util.stream.Stream.of(
                    "EXEMPT".equals(status)?"Dispensé":"MISSING".equals(status)?"Non renseigné":null,
                    text(row,"observation"),text(row,"advice")).filter(Objects::nonNull).toList());
                list.add(new GradeItem(id(c,"id"),"T"+row.get("term")+" · "+type+" (publié)",text(row,"subject_name"),date(row,"published_date"),
                    decimal(c.get("max_score")),decimal(c.get("score")),"ABSENT".equals(status),comment));
            }
        }
        return List.copyOf(list);
    }
}
