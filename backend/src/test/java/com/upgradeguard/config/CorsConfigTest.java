package com.upgradeguard.config;

import org.junit.jupiter.api.Test;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;

import java.lang.reflect.Method;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class CorsConfigTest {

    @Test
    @SuppressWarnings("unchecked")
    void shouldAllowConfiguredFrontendOriginsAndRejectWildcardWithCredentials() throws Exception {
        CorsConfig config = new CorsConfig("http://localhost:5173, http://localhost:3000, *");
        CorsRegistry registry = new CorsRegistry();
        config.addCorsMappings(registry);

        Method getCorsConfigurations = CorsRegistry.class.getDeclaredMethod("getCorsConfigurations");
        getCorsConfigurations.setAccessible(true);
        Map<String, CorsConfiguration> configs = (Map<String, CorsConfiguration>) getCorsConfigurations.invoke(registry);

        CorsConfiguration apiCors = configs.get("/api/**");
        assertNotNull(apiCors);
        assertEquals(true, apiCors.getAllowCredentials());
        assertNotNull(apiCors.getAllowedOrigins());
        assertTrue(apiCors.getAllowedOrigins().contains("http://localhost:5173"));
        assertTrue(apiCors.getAllowedOrigins().contains("http://localhost:3000"));
        assertFalse(apiCors.getAllowedOrigins().contains("*"));
    }
}
