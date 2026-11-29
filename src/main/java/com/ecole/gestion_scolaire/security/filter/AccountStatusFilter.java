package com.ecole.gestion_scolaire.security.filter;
import com.ecole.gestion_scolaire.identity.repository.UserAccountRepository;
import com.ecole.gestion_scolaire.identity.entity.UserAccountStatus;
import com.ecole.gestion_scolaire.security.service.SecurityUser;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
public class AccountStatusFilter extends OncePerRequestFilter {
 private final UserAccountRepository accounts;
 public AccountStatusFilter(UserAccountRepository accounts){this.accounts=accounts;}
 @Override protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain) throws IOException,ServletException {
  var auth=SecurityContextHolder.getContext().getAuthentication();
  if(auth!=null && auth.getPrincipal() instanceof SecurityUser user && !accounts.findById(user.getId()).map(a->a.getStatus()==UserAccountStatus.ACTIVE).orElse(false)){
   SecurityContextHolder.clearContext(); var session=req.getSession(false); if(session!=null)session.invalidate();
   res.setStatus(401);res.setContentType("application/json;charset=UTF-8");res.getWriter().write("{\"code\":\"ACCOUNT_INACTIVE\",\"message\":\"Compte inactif.\"}");return;
  }
  chain.doFilter(req,res);
 }
}
