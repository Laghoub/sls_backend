package com.ecole.gestion_scolaire.accountactivation.service;

import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Restrict lookup to the current official roster; ambiguous names are never resolved by guesswork. */
@Service
public class ParentActivationLookup {
    private static final String CURRENT_YEAR="(SELECT id FROM school_year WHERE status='ACTIVE' ORDER BY start_date DESC,id DESC LIMIT 1)";
    private final JdbcTemplate db;
    private final AccountActivationService activation;
    public ParentActivationLookup(JdbcTemplate db,AccountActivationService activation){this.db=db;this.activation=activation;}
    public void process(ParentActivationRequestService.Lookup request){
        List<Map<String,Object>> rows;
        if(request.matricule()!=null){
            rows=db.queryForList("""
                SELECT i.id AS identity_id,i.student_id FROM digitization_identity i
                JOIN digitization_roster r ON r.identity_id=i.id
                WHERE i.official_number=? AND r.school_year_id=
                """+CURRENT_YEAR+" LIMIT 2",request.matricule());
        }else{
            rows=db.queryForList("""
                SELECT i.id AS identity_id,i.student_id FROM digitization_identity i
                JOIN digitization_roster r ON r.identity_id=i.id
                WHERE r.name_key=? AND r.birth_date=? AND r.school_year_id=
                """+CURRENT_YEAR+" LIMIT 2",request.nameKey(),request.birthDate());
        }
        if(rows.size()!=1||!(rows.get(0).get("student_id") instanceof Number id))return;
        long studentId=id.longValue();
        // Recheck actual current enrollment and legal, valid links, not provisional records.
        var guardians=db.queryForList("""
            SELECT DISTINCT g.person_id FROM student_guardian sg JOIN guardian g ON g.id=sg.guardian_id
            JOIN person p ON p.id=g.person_id
            JOIN digitization_regularization d ON d.student_id=sg.student_id
            WHERE sg.student_id=? AND d.regularization_status='REGULARIZED' AND d.student_status='ACTIVE'
            AND d.school_year_id=
            """+CURRENT_YEAR+"""
             AND g.status='ACTIVE' AND sg.active AND sg.legal_guardian
             AND (sg.valid_from IS NULL OR sg.valid_from<=CURRENT_DATE)
             AND (sg.valid_until IS NULL OR sg.valid_until>=CURRENT_DATE)
             AND p.email IS NOT NULL AND btrim(p.email)<>''
             AND NOT EXISTS(SELECT 1 FROM guardian_merge_history h WHERE h.duplicate_guardian_id=g.id)
             ORDER BY g.person_id
            """,studentId);
        for(var g:guardians){
            try{activation.requestParentLink(((Number)g.get("person_id")).longValue(),studentId);}
            catch(RuntimeException ignored){java.util.logging.Logger.getLogger(ParentActivationLookup.class.getName()).warning("Préparation d’un lien d’activation impossible.");}
        }
    }
}
