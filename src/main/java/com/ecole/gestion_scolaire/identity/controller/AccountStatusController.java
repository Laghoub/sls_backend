package com.ecole.gestion_scolaire.identity.controller;
import com.ecole.gestion_scolaire.security.service.SecurityUser;
import com.ecole.gestion_scolaire.audit.service.AuditService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.util.*;
@RestController
@RequestMapping("/api/account-status")
@PreAuthorize("hasRole('ADMIN')")
public class AccountStatusController {
 private final JdbcTemplate db; private final AuditService audit;
 public AccountStatusController(JdbcTemplate db,AuditService audit){this.db=db;this.audit=audit;}
 @GetMapping("/person/{personId}") public Map<String,Object> status(@PathVariable Long personId){
  var rows=db.queryForList("select id,username,status from user_account where person_id=?",personId);return rows.isEmpty()?Map.of("status","NO_ACCOUNT"):rows.get(0);
 }
 public record Change(boolean suspended,String reason){}
 @PatchMapping("/{id}") @Transactional public Map<String,Object> change(@PathVariable Long id,@RequestBody Change change,@AuthenticationPrincipal SecurityUser actor,HttpServletRequest request){
  if(id.equals(actor.getId()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Impossible de modifier votre propre compte.");
  if(change.reason()==null||change.reason().isBlank()||change.reason().length()>500)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Motif obligatoire (500 caractères maximum).");
  var rows=db.queryForList("select status from user_account where id=? for update",id);
  if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Compte introuvable.");
  String old=String.valueOf(rows.get(0).get("status")), next=change.suspended()?"DISABLED":"ACTIVE";
  if(old.equals(next))return Map.of("id",id,"status",next);
  if(!(change.suspended()?old.equals("ACTIVE"):old.equals("DISABLED")))throw new ResponseStatusException(HttpStatus.CONFLICT,"Transition de statut non autorisée.");
  db.update("update user_account set status=?,updated_at=now() where id=?",next,id);
  db.update("update password_reset_token set used_at=now() where user_account_id=? and used_at is null",id);
  db.update("update account_activation_token set used_at=now() where user_account_id=? and used_at is null",id);
  audit.record(actor,"IDENTITE",change.suspended()?"SUSPENSION_COMPTE":"REACTIVATION_COMPTE","USER_ACCOUNT",id.toString(),change.reason(),"{\"status\":\""+old+"\"}","{\"status\":\""+next+"\"}","PATCH",request.getRequestURI(),200,request.getRemoteAddr(),null);
  return Map.of("id",id,"status",next);
 }
}
