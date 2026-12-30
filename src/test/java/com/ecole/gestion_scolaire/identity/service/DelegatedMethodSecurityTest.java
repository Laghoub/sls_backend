package com.ecole.gestion_scolaire.identity.service;

import com.ecole.gestion_scolaire.digitization.OfficialGradeAdminController;
import com.ecole.gestion_scolaire.digitization.OfficialGradeService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Arrays;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Exercises actual Spring method-security proxies without a database or web server. */
class DelegatedMethodSecurityTest {
    @Configuration(proxyBeanMethods = false)
    @EnableMethodSecurity
    static class Config {
        @Bean SurveillantCycleScope surveillantCycleScope() { return new SurveillantCycleScope(); }
        @Bean AdministrativeModuleAccess administrativeModuleAccess(SurveillantCycleScope scope) {
            return new AdministrativeModuleAccess(scope);
        }
        @Bean OfficialGradeService gradeService() { return mock(OfficialGradeService.class); }
        @Bean OfficialGradeAdminController gradeController(OfficialGradeService service) {
            return new OfficialGradeAdminController(service);
        }
    }

    private Authentication login(String... authorities) {
        var authentication = new UsernamePasswordAuthenticationToken("test", "unused",
                Arrays.stream(authorities).map(SimpleGrantedAuthority::new).toList());
        SecurityContextHolder.getContext().setAuthentication(authentication);
        return authentication;
    }
    @AfterEach void cleanup() { SecurityContextHolder.clearContext(); }

    @Test void methodAnnotationsOverrideAdminDefaultWithoutRemovingPublicationGuard() {
        try (var context = new AnnotationConfigApplicationContext(Config.class)) {
            var controller = context.getBean(OfficialGradeAdminController.class);
            var service = context.getBean(OfficialGradeService.class);
            when(service.batches(1L, 0, 15)).thenReturn(Map.of("totalElements", 0));
            when(service.publish(1L, true, "test")).thenReturn(Map.of("publishedCount", 1));
            login("ROLE_PERSONNALISE", "NUMERISATION_NOTES_CONSULTER");
            assertEquals(Map.of("totalElements", 0), controller.batches(1L, 0, 15).getBody());
            assertThrows(AccessDeniedException.class, () -> controller.publish(1L,
                    new OfficialGradeAdminController.Confirmation(true),
                    SecurityContextHolder.getContext().getAuthentication()));
            verify(service, never()).publish(anyLong(), anyBoolean(), anyString());

            var publisher = login("ROLE_PERSONNALISE", "NUMERISATION_NOTES_PUBLIER");
            assertEquals(Map.of("publishedCount", 1), controller.publish(1L,
                    new OfficialGradeAdminController.Confirmation(true), publisher).getBody());
            assertThrows(AccessDeniedException.class, () -> controller.restore(1L,
                    new OfficialGradeAdminController.Confirmation(true), publisher));

            login("ROLE_SURVEILLANT_LYCEE", "NUMERISATION_NOTES_CONSULTER");
            assertThrows(AccessDeniedException.class, () -> controller.batches(1L, 0, 15));

            login("ROLE_ADMIN");
            assertEquals(Map.of("totalElements", 0), controller.batches(1L, 0, 15).getBody());
        }
    }
}
