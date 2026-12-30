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
public class OfficialGradeAdminController {
    private final OfficialGradeService service;
    public OfficialGradeAdminController(OfficialGradeService service){this.service=service;}
    private record Input(String name,byte[] content,DigitizationFiles.GradeWorkbook workbook){}
    public record Confirmation(Boolean confirmed){}
    private static Input read(MultipartFile file)throws IOException{
        if(file==null||file.isEmpty()||file.getSize()>DigitizationFiles.MAX_FILE)
            throw new BusinessRuleException("Fichier vide ou trop volumineux (8 Mo maximum).");
        String name=Objects.toString(file.getOriginalFilename(),"");byte[] content=file.getBytes();
        try{return new Input(name,content,DigitizationFiles.parseGrades(name,content));}
        catch(IllegalArgumentException ex){throw new BusinessRuleException(ex.getMessage());}
    }
    private static <T> ResponseEntity<T> privateResponse(T value){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value);}
    private static boolean confirmed(Confirmation r){return r!=null&&Boolean.TRUE.equals(r.confirmed());}

    @PostMapping(value="/years/{year}/grades/preview",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_NOTES_GERER')")
    public ResponseEntity<Map<String,Object>> preview(@PathVariable long year,@RequestParam("file") MultipartFile file)throws IOException{
        var f=read(file);return privateResponse(service.preview(year,f.name(),f.content(),f.workbook()));
    }
    @PostMapping(value="/years/{year}/grades/imports",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_NOTES_GERER')")
    public ResponseEntity<Map<String,Object>> importGrades(@PathVariable long year,@RequestParam("file") MultipartFile file,
        @RequestParam("previewToken") String token,@RequestParam(defaultValue="false") boolean confirmed,Authentication actor)throws IOException{
        if(!confirmed)throw new BusinessRuleException("Confirmez l'importation des notes officielles.");
        var f=read(file);return privateResponse(service.importGrades(year,f.name(),f.content(),f.workbook(),token,actor.getName()));
    }
    public record PendingConfirmation(Boolean confirmed,String previewToken){}
    @GetMapping("/years/{year}/grades/pending")
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_NOTES_CONSULTER', 'NUMERISATION_NOTES_GERER')")
    public ResponseEntity<Map<String,Object>> pending(@PathVariable long year,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="15") int size){
        return privateResponse(service.pending(year,page,size));
    }
    @GetMapping("/grades/pending/{id}/preview")
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_NOTES_CONSULTER', 'NUMERISATION_NOTES_GERER')")
    public ResponseEntity<Map<String,Object>> pendingPreview(@PathVariable long id){return privateResponse(service.pendingPreview(id));}
    @PostMapping("/grades/pending/{id}/integrate")
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_NOTES_GERER')")
    public ResponseEntity<Map<String,Object>> integratePending(@PathVariable long id,@RequestBody PendingConfirmation r,Authentication actor){
        if(r==null||!Boolean.TRUE.equals(r.confirmed()))throw new BusinessRuleException("Confirmez l'intégration.");
        return privateResponse(service.integratePending(id,r.previewToken(),actor.getName()));
    }
    @GetMapping("/years/{year}/grades")
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_NOTES_CONSULTER', 'NUMERISATION_NOTES_GERER', 'NUMERISATION_NOTES_PUBLIER')")
    public ResponseEntity<Map<String,Object>> currentResults(@PathVariable long year,@RequestParam(required=false) Integer term,
        @RequestParam(required=false) Long classGroupId,@RequestParam(required=false) Long studentId,@RequestParam(required=false) Long subjectId,
        @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="15") int size){
        return privateResponse(service.currentResults(year,term,classGroupId,studentId,subjectId,page,size));
    }
    @GetMapping("/years/{year}/grades/imports")
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_NOTES_CONSULTER', 'NUMERISATION_NOTES_GERER', 'NUMERISATION_NOTES_PUBLIER')")
    public ResponseEntity<Map<String,Object>> batches(@PathVariable long year,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="15") int size){
        return privateResponse(service.batches(year,page,size));
    }
    @GetMapping("/grades/imports/{batchId}/rows")
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_NOTES_CONSULTER', 'NUMERISATION_NOTES_GERER', 'NUMERISATION_NOTES_PUBLIER')")
    public ResponseEntity<Map<String,Object>> rows(@PathVariable long batchId,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="15") int size){
        return privateResponse(service.batchRows(batchId,page,size));
    }
    @GetMapping("/grades/imports/{batchId}/events")
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_NOTES_CONSULTER', 'NUMERISATION_NOTES_GERER', 'NUMERISATION_NOTES_PUBLIER')")
    public ResponseEntity<Map<String,Object>> events(@PathVariable long batchId,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="15") int size){
        return privateResponse(service.events(batchId,page,size));
    }
    @GetMapping("/grades/{gradeId}/history")
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_NOTES_CONSULTER', 'NUMERISATION_NOTES_GERER', 'NUMERISATION_NOTES_PUBLIER')")
    public ResponseEntity<Map<String,Object>> history(@PathVariable long gradeId,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="15") int size){
        return privateResponse(service.history(gradeId,page,size));
    }
    @PostMapping("/grades/imports/{batchId}/publish")
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_NOTES_PUBLIER')")
    public ResponseEntity<Map<String,Object>> publish(@PathVariable long batchId,@RequestBody Confirmation r,Authentication actor){
        return privateResponse(service.publish(batchId,confirmed(r),actor.getName()));
    }
    @PostMapping("/grades/imports/{batchId}/unpublish")
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_NOTES_PUBLIER')")
    public ResponseEntity<Map<String,Object>> unpublish(@PathVariable long batchId,@RequestBody Confirmation r,Authentication actor){
        return privateResponse(service.unpublish(batchId,confirmed(r),actor.getName()));
    }
    @PostMapping("/grades/imports/{batchId}/restore")
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_NOTES_GERER')")
    public ResponseEntity<Map<String,Object>> restore(@PathVariable long batchId,@RequestBody Confirmation r,Authentication actor){
        return privateResponse(service.restore(batchId,confirmed(r),actor.getName()));
    }
}
