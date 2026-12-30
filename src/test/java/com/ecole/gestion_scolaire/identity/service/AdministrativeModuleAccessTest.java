package com.ecole.gestion_scolaire.identity.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AdministrativeModuleAccessTest {
    private static final String READ = "NUMERISATION_NOTES_CONSULTER";
    private static final String WRITE = "NUMERISATION_NOTES_GERER";
    private static final String PUBLISH = "NUMERISATION_NOTES_PUBLIER";
    private static final String COMMENTS = "EXCELLENCE_COMMENTAIRES_CONSULTER";
    private static final String EXPORT = "EXCELLENCE_ENQUETE_EXPORTER";
    private final AdministrativeModuleAccess access = new AdministrativeModuleAccess(new SurveillantCycleScope());

    private Authentication login(String... authorities) {
        var authentication = new UsernamePasswordAuthenticationToken("test", "unused",
                Arrays.stream(authorities).map(SimpleGrantedAuthority::new).toList());
        SecurityContextHolder.getContext().setAuthentication(authentication);
        return authentication;
    }
    @AfterEach void cleanup() { SecurityContextHolder.clearContext(); }

    @Test void existingAdminRetainsAccessEvenWithoutNewAuthorities() {
        var admin = login("ROLE_ADMIN", "ROLE_SURVEILLANT_COLLEGE");
        assertTrue(access.any(admin, READ));
        assertTrue(access.any(admin, PUBLISH));
        assertTrue(access.any(admin, COMMENTS) && access.any(admin, EXPORT));
    }

    @Test void readCannotModifyOrPublishAndManageDoesNotPublish() {
        var reader = login("ROLE_PROFIL_TEST", READ);
        assertTrue(access.any(reader, READ, WRITE, PUBLISH));
        assertFalse(access.any(reader, WRITE));
        assertFalse(access.any(reader, PUBLISH));
        var manager = login("ROLE_PROFIL_TEST", WRITE);
        assertTrue(access.any(manager, READ, WRITE, PUBLISH));
        assertTrue(access.any(manager, WRITE));
        assertFalse(access.any(manager, PUBLISH));
        var publisher = login("ROLE_PROFIL_TEST", PUBLISH);
        assertTrue(access.any(publisher, READ, WRITE, PUBLISH));
        assertTrue(access.any(publisher, PUBLISH));
        assertFalse(access.any(publisher, WRITE));
    }

    @Test void exportRequiresBothPermissions() {
        var commentsOnly = login("ROLE_PROFIL_TEST", COMMENTS);
        assertFalse(access.any(commentsOnly, COMMENTS) && access.any(commentsOnly, EXPORT));
        var exportOnly = login("ROLE_PROFIL_TEST", EXPORT);
        assertFalse(access.any(exportOnly, COMMENTS) && access.any(exportOnly, EXPORT));
        var both = login("ROLE_PROFIL_TEST", COMMENTS, EXPORT);
        assertTrue(access.any(both, COMMENTS) && access.any(both, EXPORT));
    }

    @Test void cycleRestrictedAndAmbiguousProfilesCannotAccessGlobalData() {
        for (String role : List.of("ROLE_SURVEILLANT_PRIMAIRE", "ROLE_SURVEILLANT_COLLEGE",
                "ROLE_SURVEILLANT_LYCEE", "ROLE_SURVEILLANT_INCONNU")) {
            assertFalse(access.any(login(role, READ), READ));
        }
        assertFalse(access.any(login("ROLE_SURVEILLANT_COLLEGE", "ROLE_SURVEILLANT_LYCEE", READ), READ));
        assertTrue(access.any(login("ROLE_SURVEILLANT_GENERAL", READ), READ));
        assertFalse(access.any(login("ROLE_SURVEILLANT_GENERAL"), READ));
    }

    @Test void portalRolesAndAnonymousHaveNoImplicitAdministrativeAccess() {
        for (String role : List.of("ROLE_PARENT", "ROLE_ELEVE", "ROLE_ENSEIGNANT", "ROLE_COMPTABLE")) {
            assertFalse(access.any(login(role), READ, COMMENTS));
        }
        assertFalse(access.any(null, READ));
        var anonymous = new AnonymousAuthenticationToken("key", "anonymous",
                List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS")));
        SecurityContextHolder.getContext().setAuthentication(anonymous);
        assertFalse(access.any(anonymous, READ));
    }
}
