package com.ecole.gestion_scolaire.digitization;

import com.ecole.gestion_scolaire.common.exception.BusinessRuleException;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.*;

@RestController
@RequestMapping("/api/digitization/admin")
@PreAuthorize("hasRole('ADMIN')")
public class DigitizationAdminController {
    private final DigitizationService service;
    public DigitizationAdminController(DigitizationService service){this.service=service;}

    public record ClassMapping(Long classGroupId,Boolean confirmClear){}
    public record StudentMapping(Long studentId){}
    public record SubjectMapping(Long teachingAssignmentId,Boolean confirmClear){}
    public record Reconciliation(Long provisionalRosterId,Boolean confirmed){}
    private record FileInput(String name,byte[] bytes,DigitizationFiles.Parsed parsed){}

    private static FileInput input(MultipartFile file) throws IOException {
        if(file==null||file.isEmpty()||file.getSize()>DigitizationFiles.MAX_FILE)
            throw new BusinessRuleException("Fichier vide ou trop volumineux (8 Mo maximum).");
        byte[] bytes=file.getBytes();String name=Objects.toString(file.getOriginalFilename(),"");
        try{return new FileInput(name,bytes,DigitizationFiles.parse(name,bytes));}
        catch(IllegalArgumentException ex){throw new BusinessRuleException(ex.getMessage());}
    }
    private static <T> ResponseEntity<T> privateResponse(T value){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value);}

    @PostMapping(value="/years/{year}/preview",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_IMPORTER')")
    public ResponseEntity<Map<String,Object>> preview(@PathVariable long year,@RequestParam("file") MultipartFile file) throws IOException {
        return privateResponse(service.preview(year,input(file).parsed()));
    }
    @PostMapping(value="/years/{year}/imports",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_IMPORTER')")
    public ResponseEntity<Map<String,Object>> load(@PathVariable long year,@RequestParam("file") MultipartFile file,Authentication auth) throws IOException {
        var f=input(file);
        return privateResponse(service.importFile(year,f.name(),f.bytes(),f.parsed(),auth.getName()));
    }
    @GetMapping("/years/{year}/imports")
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_HISTORIQUE_CONSULTER', 'NUMERISATION_IMPORTER')")
    public ResponseEntity<Map<String,Object>> imports(@PathVariable long year,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="15") int size){
        return privateResponse(service.imports(year,page,size));
    }
    @GetMapping("/years/{year}/internal-classes")
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_IMPORTER', 'NUMERISATION_CLASSES_CONSULTER', 'NUMERISATION_CLASSES_GERER', 'NUMERISATION_ELEVES_CONSULTER', 'NUMERISATION_ELEVES_GERER', 'NUMERISATION_REGULARISATION_CONSULTER', 'NUMERISATION_REGULARISATION_GERER', 'NUMERISATION_MATIERES_CONSULTER', 'NUMERISATION_MATIERES_GERER', 'NUMERISATION_HISTORIQUE_CONSULTER', 'NUMERISATION_NOTES_CONSULTER', 'NUMERISATION_NOTES_GERER', 'NUMERISATION_NOTES_PUBLIER', 'NUMERISATION_BULLETINS_CONSULTER', 'NUMERISATION_BULLETINS_GERER')")
    public ResponseEntity<List<Map<String,Object>>> internalClasses(@PathVariable long year){return privateResponse(service.internalClasses(year));}
    @GetMapping("/years/{year}/classes")
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_IMPORTER', 'NUMERISATION_CLASSES_CONSULTER', 'NUMERISATION_CLASSES_GERER', 'NUMERISATION_ELEVES_CONSULTER', 'NUMERISATION_ELEVES_GERER', 'NUMERISATION_REGULARISATION_CONSULTER', 'NUMERISATION_REGULARISATION_GERER', 'NUMERISATION_MATIERES_CONSULTER', 'NUMERISATION_MATIERES_GERER', 'NUMERISATION_HISTORIQUE_CONSULTER', 'NUMERISATION_NOTES_CONSULTER', 'NUMERISATION_NOTES_GERER', 'NUMERISATION_NOTES_PUBLIER', 'NUMERISATION_BULLETINS_CONSULTER', 'NUMERISATION_BULLETINS_GERER')")
    public ResponseEntity<List<Map<String,Object>>> classes(@PathVariable long year){return privateResponse(service.classes(year));}
    @PutMapping("/classes/{id}/association")
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_CLASSES_GERER')")
    public ResponseEntity<Map<String,Object>> classMapping(@PathVariable long id,@RequestBody ClassMapping body,Authentication auth){
        if(body==null||body.classGroupId()==null&&!Boolean.TRUE.equals(body.confirmClear()))throw new BusinessRuleException("Choisissez une classe ou confirmez le retrait de son association.");
        return privateResponse(service.mapClass(id,body.classGroupId(),auth.getName()));
    }
    @GetMapping("/classes/{id}/students")
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_ELEVES_CONSULTER', 'NUMERISATION_ELEVES_GERER')")
    public ResponseEntity<Map<String,Object>> students(@PathVariable long id,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="15") int size){
        return privateResponse(service.students(id,page,size));
    }
    @GetMapping("/students/{id}/candidates")
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_ELEVES_CONSULTER', 'NUMERISATION_ELEVES_GERER')")
    public ResponseEntity<List<Map<String,Object>>> candidates(@PathVariable long id,@RequestParam(required=false) String q){
        return privateResponse(service.candidates(id,q));
    }
    @PutMapping("/students/{id}/association")
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_ELEVES_GERER')")
    public ResponseEntity<Map<String,Object>> associate(@PathVariable long id,@RequestBody StudentMapping body,Authentication auth){
        if(body==null||body.studentId()==null||body.studentId()<=0)throw new BusinessRuleException("Choisissez un élève.");
        return privateResponse(service.associate(id,body.studentId(),auth.getName()));
    }
    @PostMapping("/students/{id}/reconcile")
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_ELEVES_GERER')")
    public ResponseEntity<Map<String,Object>> reconcile(@PathVariable long id,@RequestBody Reconciliation body,Authentication auth){
        if(body==null||body.provisionalRosterId()==null||!Boolean.TRUE.equals(body.confirmed()))
            throw new BusinessRuleException("Confirmez le rapprochement des deux lignes de numérisation.");
        return privateResponse(service.reconcile(id,body.provisionalRosterId(),auth.getName()));
    }
    @DeleteMapping("/identities/{id}/association")
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_ELEVES_GERER')")
    public ResponseEntity<Void> unlink(@PathVariable long id,@RequestParam(defaultValue="false") boolean confirm,Authentication auth){
        service.unlink(id,confirm,auth.getName());return ResponseEntity.noContent().build();
    }
    @GetMapping("/classes/{id}/subjects")
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_MATIERES_CONSULTER', 'NUMERISATION_MATIERES_GERER')")
    public ResponseEntity<List<Map<String,Object>>> subjects(@PathVariable long id){return privateResponse(service.subjectRefs(id));}
    @GetMapping("/classes/{id}/assignments")
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_MATIERES_CONSULTER', 'NUMERISATION_MATIERES_GERER')")
    public ResponseEntity<List<Map<String,Object>>> assignments(@PathVariable long id){return privateResponse(service.assignments(id));}
    @PutMapping("/subjects/{id}/association")
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_MATIERES_GERER')")
    public ResponseEntity<Map<String,Object>> subject(@PathVariable long id,@RequestBody SubjectMapping body,Authentication auth){
        if(body==null||body.teachingAssignmentId()==null&&!Boolean.TRUE.equals(body.confirmClear()))throw new BusinessRuleException("Choisissez une affectation ou confirmez le retrait de son association.");
        return privateResponse(service.mapSubject(id,body.teachingAssignmentId(),auth.getName()));
    }
}
