package com.ecole.gestion_scolaire.identity.service;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Delegation for administrative modules whose data covers the entire school.
 * Explicit permissions are necessary; the existing ADMIN role is preserved.
 * Cycle-specific supervisors cannot gain school-wide access through these
 * permissions. Their endpoints would need resource-level scope checks first.
 */
@Component
public class AdministrativeModuleAccess {
    private final SurveillantCycleScope cycleScope;

    public AdministrativeModuleAccess(SurveillantCycleScope cycleScope) {
        this.cycleScope = cycleScope;
    }

    public boolean any(Authentication authentication, String... permissions) {
        if (authentication == null || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            return false;
        }
        Set<String> authorities = authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority).collect(Collectors.toSet());
        if (authorities.contains("ROLE_ADMIN")) return true;
        if (permissions == null || Arrays.stream(permissions).noneMatch(authorities::contains)) {
            return false;
        }
        try {
            return cycleScope.restrictedCycle() == null;
        } catch (AccessDeniedException denied) {
            return false;
        }
    }
}
