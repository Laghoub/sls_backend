package com.ecole.gestion_scolaire.accountactivation.controller;

import com.ecole.gestion_scolaire.accountactivation.service.ParentActivationRequestService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/account-activation/public/parent")
public class PublicParentActivationController {
    private final ParentActivationRequestService service;
    public PublicParentActivationController(ParentActivationRequestService service){this.service=service;}
    @PostMapping("/request")
    public ResponseEntity<Map<String,Object>> request(@RequestBody(required=false) ParentActivationRequestService.Request request,HttpServletRequest http){
        // Use the servlet's resolved remote address, never trust an arbitrary header here.
        service.submit(request,http.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.ACCEPTED).cacheControl(CacheControl.noStore()).body(Map.of(
            "accepted",true,
            "message","Si les informations correspondent à votre dossier, un lien d’activation sera envoyé à l’adresse enregistrée.",
            "messageAr","إذا تطابقت المعلومات مع ملفكم، سيتم إرسال رابط التفعيل إلى البريد الإلكتروني المسجل."));
    }
}
