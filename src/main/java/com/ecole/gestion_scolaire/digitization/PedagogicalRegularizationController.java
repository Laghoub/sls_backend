package com.ecole.gestion_scolaire.digitization;

import com.ecole.gestion_scolaire.common.exception.BusinessRuleException;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/digitization/admin")
@PreAuthorize("hasRole('ADMIN')")
public class PedagogicalRegularizationController {
    private final PedagogicalRegularizationService service;
    public PedagogicalRegularizationController(PedagogicalRegularizationService service){this.service=service;}
    public record Activation(Long studentId,Boolean confirmed){}
    public record Creation(String lastName,String firstName,Boolean confirmed,Boolean confirmedNoExistingStudent){}
    public record Withdrawal(String reason,Boolean confirmed){}
    private static <T> ResponseEntity<T> privateResponse(T value){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value);}
    @GetMapping("/years/{year}/regularization")
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_REGULARISATION_CONSULTER', 'NUMERISATION_REGULARISATION_GERER')")
    public ResponseEntity<Map<String,Object>> list(@PathVariable long year,@RequestParam(required=false) Long externalClassId,
        @RequestParam(required=false) String status,@RequestParam(required=false) String q,
        @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="15") int size){
        return privateResponse(service.list(year,externalClassId,status,q,page,size));
    }
    @GetMapping("/regularization/{rosterId}")
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_REGULARISATION_CONSULTER', 'NUMERISATION_REGULARISATION_GERER')")
    public ResponseEntity<Map<String,Object>> detail(@PathVariable long rosterId){return privateResponse(service.detail(rosterId));}
    @GetMapping("/regularization/{rosterId}/candidates")
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_REGULARISATION_CONSULTER', 'NUMERISATION_REGULARISATION_GERER')")
    public ResponseEntity<Map<String,Object>> candidates(@PathVariable long rosterId,@RequestParam(required=false) String q,
        @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="15") int size){
        return privateResponse(service.candidates(rosterId,q,page,size));
    }
    @PostMapping("/regularization/{rosterId}/activate")
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_REGULARISATION_GERER')")
    public ResponseEntity<Map<String,Object>> activate(@PathVariable long rosterId,@RequestBody Activation body,Authentication actor){
        if(body==null)throw new BusinessRuleException("Confirmation obligatoire.");
        return privateResponse(service.activate(rosterId,body.studentId(),body.confirmed(),actor.getName()));
    }
    @PostMapping("/regularization/{rosterId}/create")
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_REGULARISATION_GERER')")
    public ResponseEntity<Map<String,Object>> create(@PathVariable long rosterId,@RequestBody Creation body,Authentication actor){
        if(body==null)throw new BusinessRuleException("Confirmation obligatoire.");
        return privateResponse(service.create(rosterId,body.lastName(),body.firstName(),body.confirmed(),body.confirmedNoExistingStudent(),actor.getName()));
    }
    @PostMapping("/regularization/{rosterId}/withdraw")
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_REGULARISATION_GERER')")
    public ResponseEntity<Map<String,Object>> withdraw(@PathVariable long rosterId,@RequestBody Withdrawal body,Authentication actor){
        if(body==null)throw new BusinessRuleException("Confirmation obligatoire.");
        return privateResponse(service.withdraw(rosterId,body.reason(),body.confirmed(),actor.getName()));
    }
    @GetMapping("/regularization/{rosterId}/history")
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'NUMERISATION_REGULARISATION_CONSULTER', 'NUMERISATION_REGULARISATION_GERER')")
    public ResponseEntity<Map<String,Object>> history(@PathVariable long rosterId,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="15") int size){
        return privateResponse(service.history(rosterId,page,size));
    }
}
