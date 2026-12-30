package com.ecole.gestion_scolaire.accountactivation.service;
import com.ecole.gestion_scolaire.accountactivation.dto.ActivationDtos.*; import com.ecole.gestion_scolaire.accountactivation.entity.AccountActivationToken; import com.ecole.gestion_scolaire.accountactivation.repository.AccountActivationTokenRepository;
import com.ecole.gestion_scolaire.identity.entity.*; import com.ecole.gestion_scolaire.identity.repository.*; import org.springframework.beans.factory.annotation.Value; import org.springframework.context.ApplicationContext; import org.springframework.core.io.ClassPathResource; import org.springframework.core.io.Resource; import org.springframework.security.crypto.password.PasswordEncoder; import org.springframework.stereotype.Service; import org.springframework.transaction.annotation.Transactional;
import jakarta.persistence.EntityManager; import java.nio.charset.StandardCharsets; import java.security.*; import java.time.OffsetDateTime; import java.util.*;
@Service public class AccountActivationService {
 private final PersonRepository persons; private final UserAccountRepository users; private final RoleRepository roles; private final UserRoleRepository userRoles; private final AccountActivationTokenRepository tokens; private final PasswordEncoder encoder; private final ApplicationContext context; private final EntityManager em;
 @Value("${app.frontend-url:http://localhost:4200}") private String frontendUrl; @Value("${app.finance-email.from:sls.school2008@gmail.com}") private String from; @Value("${app.finance-email.from-name:Groupe Scolaire Sciences et Lettres}") private String fromName;
 public AccountActivationService(PersonRepository p,UserAccountRepository u,RoleRepository r,UserRoleRepository ur,AccountActivationTokenRepository t,PasswordEncoder e,ApplicationContext c,EntityManager em){persons=p;users=u;roles=r;userRoles=ur;tokens=t;encoder=e;context=c;this.em=em;}
 @Transactional public ActivateResponse activate(ActivateRequest req){ if(req==null||req.personId()==null||blank(req.roleCode()))throw new IllegalArgumentException("Personne et rôle sont obligatoires.");
  lockPersonAndAccount(req.personId()); var person=persons.findById(req.personId()).orElseThrow(()->new IllegalArgumentException("Personne introuvable.")); if(blank(person.getEmail()))throw new IllegalArgumentException("Une adresse e-mail est obligatoire avant l'activation du compte.");
  String username=resolveMatricule(person.getId(),req.matricule(),req.roleCode()); var existing=users.findByPersonId(person.getId()); UserAccount user;
  if(existing.isPresent()){user=existing.get(); if(user.getStatus()==UserAccountStatus.DISABLED||user.getStatus()==UserAccountStatus.ARCHIVED)throw new IllegalArgumentException("Compte suspendu ou archivé."); if(user.getStatus()==UserAccountStatus.ACTIVE)throw new IllegalArgumentException("Ce compte est déjà actif."); if(!user.getUsername().equalsIgnoreCase(username)&&users.existsByUsername(username))throw new IllegalArgumentException("Ce matricule est déjà utilisé."); user.setUsername(username);}
  else {if(users.existsByUsername(username))throw new IllegalArgumentException("Ce matricule est déjà utilisé."); user=new UserAccount(); user.setPerson(person); user.setUsername(username); user.setPasswordHash(encoder.encode(UUID.randomUUID().toString()));}
  user.setStatus(UserAccountStatus.PENDING); user.setMustChangePassword(true); user.setFailedLoginAttempts(0); user.setLockedUntil(null); user=users.save(user);
  var role=roles.findByCode(req.roleCode().trim().toUpperCase(Locale.ROOT)).orElseThrow(()->new IllegalArgumentException("Rôle introuvable."));
  if(!userRoles.existsByUserAccountIdAndRoleId(user.getId(),role.getId())){var ur=new UserRole(); ur.setId(new UserRoleId(user.getId(),role.getId())); ur.setUserAccount(user); ur.setRole(role); userRoles.save(ur);}
  String raw=randomToken(); var token=new AccountActivationToken(); token.setUserAccount(user); token.setTokenHash(hash(raw)); token.setExpiresAt(OffsetDateTime.now().plusHours(24)); tokens.save(token);
  boolean sent=send(person.getEmail(),person.getFirstName(),username,raw); return new ActivateResponse(user.getId(),username,person.getEmail(),user.getStatus().name(),sent); }
 @Transactional(readOnly=true) public TokenStatus status(String raw){
  var t=findValid(raw);var p=t.getUserAccount().getPerson();
  if(t.getPublicStudentId()!=null){
    var children=em.createNativeQuery("""
      SELECT last_name_ar,first_name_ar,birth_date FROM digitization_regularization
      WHERE student_id=:s AND regularization_status='REGULARIZED'
        AND school_year_id=(SELECT id FROM school_year WHERE status='ACTIVE' ORDER BY start_date DESC,id DESC LIMIT 1)
      LIMIT 1
      """).setParameter("s",t.getPublicStudentId()).getResultList();
    if(!children.isEmpty()&&children.get(0) instanceof Object[] child)
      return new TokenStatus(true,t.getUserAccount().getUsername(),p.getFirstName(),p.getLastName(),
        Objects.toString(child[0],null),Objects.toString(child[1],null),Objects.toString(child[2],null));
  }
  return new TokenStatus(true,t.getUserAccount().getUsername(),p.getFirstName(),p.getLastName());
 }
 @Transactional public void setPassword(SetPasswordRequest r){if(r==null||blank(r.password())||!Objects.equals(r.password(),r.confirmPassword()))throw new IllegalArgumentException("Le mot de passe et sa confirmation doivent correspondre."); if(r.password().length()<8)throw new IllegalArgumentException("Le mot de passe doit contenir au moins 8 caractères."); if(blank(r.token()))throw new IllegalArgumentException("Lien d'activation invalide."); 
  // Serialize redemption on the account before validating PENDING, including concurrent links.
  em.createNativeQuery("select u.id from user_account u join account_activation_token t on t.user_account_id=u.id where t.token_hash=:h for update of u")
    .setParameter("h",hash(r.token())).getResultList();
  var t=findValid(r.token()); var u=t.getUserAccount(); u.setPasswordHash(encoder.encode(r.password()));u.setStatus(UserAccountStatus.ACTIVE);u.setMustChangePassword(false);u.setPasswordChangedAt(OffsetDateTime.now());users.save(u);t.setUsedAt(OffsetDateTime.now());tokens.save(t);}
 private AccountActivationToken findValid(String raw){if(blank(raw))throw new IllegalArgumentException("Lien d'activation invalide.");var t=tokens.findByTokenHash(hash(raw)).orElseThrow(()->new IllegalArgumentException("Lien d'activation invalide."));if(t.getUserAccount().getStatus()!=UserAccountStatus.PENDING||t.getUsedAt()!=null||t.getExpiresAt().isBefore(OffsetDateTime.now()))throw new IllegalArgumentException("Ce lien d'activation a expiré ou a déjà été utilisé.");if(t.getPublicStudentId()!=null){
    var person=t.getUserAccount().getPerson();
    if(blank(person.getEmail())||!Objects.equals(t.getPublicEmailHash(),emailHash(person.getEmail()))||
       !eligibleParent(person.getId(),t.getPublicStudentId())||!parentOnly(t.getUserAccount()))
      throw new IllegalArgumentException("Lien d'activation invalide.");
  }
  return t;}
 private void lockPersonAndAccount(Long personId){
    em.createNativeQuery("select id from person where id=:p for update").setParameter("p",personId).getResultList();
    em.createNativeQuery("select id from user_account where person_id=:p for update").setParameter("p",personId).getResultList();
 }
 private boolean eligibleParent(Long personId,Long studentId){
    Number count=(Number)em.createNativeQuery("""
      SELECT count(*) FROM student_guardian sg JOIN guardian g ON g.id=sg.guardian_id
      JOIN student s ON s.id=sg.student_id
      WHERE g.person_id=:p AND sg.student_id=:s AND g.status='ACTIVE' AND s.status='ACTIVE'
      AND sg.active AND sg.legal_guardian
      AND (sg.valid_from IS NULL OR sg.valid_from<=CURRENT_DATE)
      AND (sg.valid_until IS NULL OR sg.valid_until>=CURRENT_DATE)
      AND NOT EXISTS(SELECT 1 FROM guardian_merge_history h WHERE h.duplicate_guardian_id=g.id)
      AND EXISTS(SELECT 1 FROM digitization_regularization d WHERE d.student_id=s.id
          AND d.regularization_status='REGULARIZED'
          AND d.school_year_id=(SELECT id FROM school_year WHERE status='ACTIVE' ORDER BY start_date DESC,id DESC LIMIT 1))
      """).setParameter("p",personId).setParameter("s",studentId).getSingleResult();
    return count.longValue()>0;
 }
 private boolean parentOnly(UserAccount u){
    var assigned=userRoles.findByUserAccountId(u.getId());
    if(assigned.isEmpty()||!assigned.stream().allMatch(r->"PARENT".equals(r.getRole().getCode())))return false;
    Number overrides=(Number)em.createNativeQuery("select count(*) from user_permission_override where user_account_id=:u")
        .setParameter("u",u.getId()).getSingleResult();
    return overrides.longValue()==0;
 }
 private static String emailHash(String email){return hash(email.strip().toLowerCase(Locale.ROOT));}
 /** Called only by the internal asynchronous public request worker. No identity data is returned. */
 @Transactional public void requestParentLink(Long personId,Long studentId){
    lockPersonAndAccount(personId);
    if(!eligibleParent(personId,studentId))return;
    var person=persons.findById(personId).orElse(null);
    if(person==null||blank(person.getEmail()))return;
    var existing=users.findByPersonId(personId);
    UserAccount user;
    if(existing.isPresent()){
        user=existing.get();
        if(user.getStatus()!=UserAccountStatus.PENDING||!parentOnly(user))return;
        // Never change a pre-existing username, password, roles or status.
        Number recent=(Number)em.createNativeQuery("select count(*) from account_activation_token where user_account_id=:u and created_at>=now()-interval '10 minutes'").setParameter("u",user.getId()).getSingleResult();
        Number today=(Number)em.createNativeQuery("select count(*) from account_activation_token where user_account_id=:u and created_at>=now()-interval '24 hours'").setParameter("u",user.getId()).getSingleResult();
        if(recent.longValue()>0||today.longValue()>=3)return;
    }else{
        String username=resolveMatricule(personId,null,"PARENT");
        if(users.existsByUsername(username))return;
        var role=roles.findByCode("PARENT").orElseThrow(()->new IllegalStateException("Rôle parent indisponible"));
        user=new UserAccount();user.setPerson(person);user.setUsername(username);
        user.setPasswordHash(encoder.encode(UUID.randomUUID().toString()+UUID.randomUUID()));
        user.setStatus(UserAccountStatus.PENDING);user.setMustChangePassword(true);
        user=users.save(user);
        var ur=new UserRole();ur.setId(new UserRoleId(user.getId(),role.getId()));ur.setUserAccount(user);ur.setRole(role);userRoles.save(ur);
    }
    String raw=randomToken();var token=new AccountActivationToken();token.setUserAccount(user);
    token.setTokenHash(hash(raw));token.setExpiresAt(OffsetDateTime.now().plusHours(24));
    token.setPublicEmailHash(emailHash(person.getEmail()));token.setPublicStudentId(studentId);tokens.save(token);
    // Send only to the registered address; never return it or the token to the browser.
    // Send after commit so a link cannot refer to an uncommitted account. Keep the existing mail format.
    String email=person.getEmail(),firstName=person.getFirstName(),username=user.getUsername();
    org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
        new org.springframework.transaction.support.TransactionSynchronization(){
            @Override public void afterCommit(){if(!send(email,firstName,username,raw))java.util.logging.Logger.getLogger(AccountActivationService.class.getName()).warning("Envoi d’un lien d’activation parent impossible.");}
        });
 }
 private boolean send(String email,String firstName,String matricule,String raw){try{Class<?> sc=Class.forName("org.springframework.mail.javamail.JavaMailSender");Object sender=context.getBean(sc);Object msg=sc.getMethod("createMimeMessage").invoke(sender);Class<?> mc=Class.forName("jakarta.mail.internet.MimeMessage");Class<?> hc=Class.forName("org.springframework.mail.javamail.MimeMessageHelper");Object h=hc.getConstructor(mc,boolean.class,String.class).newInstance(msg,true,"UTF-8");hc.getMethod("setTo",String.class).invoke(h,email);hc.getMethod("setSubject",String.class).invoke(h,"Activation de votre compte scolaire");String link=frontendUrl.replaceAll("/$","")+"/activation?token="+raw;String html="<p>Bonjour "+esc(firstName)+",</p><p>Votre compte a été préparé.</p><p><b>Identifiant de connexion (matricule) : "+esc(matricule)+"</b></p><p><a href=\""+link+"\">Définir mon mot de passe</a></p><p>Ce lien est valable 24 heures et utilisable une seule fois.</p>";hc.getMethod("setText",String.class,boolean.class).invoke(h,html,true);hc.getMethod("setFrom",String.class,String.class).invoke(h,from,fromName);Resource logo=new ClassPathResource("sls-logo.png");if(logo.exists())hc.getMethod("addInline",String.class,Resource.class).invoke(h,"slsLogo",logo);sc.getMethod("send",mc).invoke(sender,msg);return true;}catch(Exception e){return false;}}
 private String resolveMatricule(Long personId,String supplied,String roleCode){if(!blank(supplied))return supplied.trim().toUpperCase(Locale.ROOT);String role=roleCode.trim().toUpperCase(Locale.ROOT);List<?> r;if("ELEVE".equals(role)){r=em.createNativeQuery("select student_number from student where person_id=:p limit 1").setParameter("p",personId).getResultList();}else if("ENSEIGNANT".equals(role)||!"PARENT".equals(role)){r=em.createNativeQuery("select employee_number from employee where person_id=:p limit 1").setParameter("p",personId).getResultList();}else{r=em.createNativeQuery("select concat('PAR',lpad(id::text,6,'0')) from guardian where person_id=:p limit 1").setParameter("p",personId).getResultList();}if(r.isEmpty()||r.get(0)==null)throw new IllegalArgumentException("Aucun matricule ne peut être déterminé pour cette personne.");return r.get(0).toString().trim().toUpperCase(Locale.ROOT);}
 private static String randomToken(){byte[] b=new byte[32];new SecureRandom().nextBytes(b);return Base64.getUrlEncoder().withoutPadding().encodeToString(b);} private static String hash(String s){try{byte[] d=MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));return HexFormat.of().formatHex(d);}catch(Exception e){throw new IllegalStateException(e);}} private static boolean blank(String s){return s==null||s.isBlank();} private static String esc(String s){return s==null?"":s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;");}
}
