package com.ecole.gestion_scolaire.digitization;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.util.*;
@RestController
@RequestMapping("/api")
public class BulletinController {
 private final BulletinService service;
 public BulletinController(BulletinService service){this.service=service;}
 private static <T> ResponseEntity<T> privateResponse(T value){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value);}
 @GetMapping("/digitization/admin/classes/{id}/bulletins/{term}/configuration")
 @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_BULLETINS_CONSULTER', 'NUMERISATION_BULLETINS_GERER')")
 public ResponseEntity<Map<String,Object>> configuration(@PathVariable long id,@PathVariable int term,@RequestParam(required=false) String profile){return privateResponse(service.configuration(id,term,profile));}
 @PutMapping("/digitization/admin/classes/{id}/bulletins/{term}/configuration")
 @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_BULLETINS_GERER')")
 public ResponseEntity<Map<String,Object>> configure(@PathVariable long id,@PathVariable int term,@RequestBody BulletinService.Configuration body,Authentication actor){return privateResponse(service.configure(id,term,body,actor.getName()));}
 @PutMapping("/digitization/admin/regularization/{roster}/bulletins/{term}/dispense")
 @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_BULLETINS_GERER')")
 public ResponseEntity<Map<String,Object>> dispense(@PathVariable long roster,@PathVariable int term,@RequestBody BulletinService.Dispense body,Authentication actor){return privateResponse(service.dispense(roster,term,body,actor.getName()));}
 @GetMapping("/digitization/admin/classes/{id}/bulletins/{term}")
 @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_BULLETINS_CONSULTER', 'NUMERISATION_BULLETINS_GERER')")
 public ResponseEntity<Map<String,Object>> admin(@PathVariable long id,@PathVariable int term,@RequestParam(defaultValue="false") boolean published,
  @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="15") int size){return privateResponse(service.admin(id,term,published,page,size));}
 @GetMapping("/digitization/admin/years/{year}/bulletins/statistics")
 @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_BULLETINS_CONSULTER', 'NUMERISATION_BULLETINS_GERER')")
 public ResponseEntity<Map<String,Object>> statistics(@PathVariable long year,@RequestParam int term,@RequestParam(required=false) String cycle,
  @RequestParam(required=false) Long classGroupId,@RequestParam(defaultValue="false") boolean published,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="15") int size){
  return privateResponse(service.statistics(year,term,cycle,classGroupId,published,page,size));}
 @GetMapping("/parent-portal/children/{id}/official-bulletins")
 @PreAuthorize("hasRole('PARENT') and hasAuthority('PORTAIL_PARENT_ACCEDER') and hasAuthority('PORTAIL_PARENT_PEDAGOGIE')")
 public ResponseEntity<List<Map<String,Object>>> parent(@PathVariable long id,@RequestParam(required=false) Long schoolYearId,@RequestParam(required=false) Integer term,Authentication auth){
  return privateResponse(service.parent(auth.getName(),id,schoolYearId,term));}
}
