package com.creator.RetailFlow.demo.security;

import com.creator.RetailFlow.demo.config.DemoSettings;
import com.creator.RetailFlow.demo.service.DemoControlService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DemoWriteInterceptorTest {

    private final DemoControlService controlService =
            mock(DemoControlService.class);

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void blocksNonOwnerWritesWhenPaused() throws Exception {

        DemoWriteInterceptor interceptor = interceptor(true, "admin");
        when(controlService.isWritesEnabled()).thenReturn(false);
        authenticateAs("priya");

        MockHttpServletRequest request = new MockHttpServletRequest(
                "POST", "/api/products"
        );
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean allowed = interceptor.preHandle(request, response, null);

        assertFalse(allowed);
        assertEquals(403, response.getStatus());
        assertTrue(response.getContentAsString().contains("paused"));
    }

    @Test
    void letsOwnerWriteEvenWhenPaused() throws Exception {

        DemoWriteInterceptor interceptor = interceptor(true, "admin");
        authenticateAs("admin");

        MockHttpServletRequest request = new MockHttpServletRequest(
                "PATCH", "/api/demo/writes"
        );
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertTrue(interceptor.preHandle(request, response, null));
        verify(controlService, never()).isWritesEnabled();
    }

    @Test
    void letsReadRequestsThroughWhenPaused() throws Exception {

        DemoWriteInterceptor interceptor = interceptor(true, "admin");
        authenticateAs("priya");

        MockHttpServletRequest request = new MockHttpServletRequest(
                "GET", "/api/products"
        );
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertTrue(interceptor.preHandle(request, response, null));
        verify(controlService, never()).isWritesEnabled();
    }

    @Test
    void doesNothingWhenDemoModeIsOff() throws Exception {

        DemoWriteInterceptor interceptor = interceptor(false, "admin");
        authenticateAs("priya");

        MockHttpServletRequest request = new MockHttpServletRequest(
                "POST", "/api/products"
        );
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertTrue(interceptor.preHandle(request, response, null));
        verify(controlService, never()).isWritesEnabled();
    }

    private DemoWriteInterceptor interceptor(
            boolean mode,
            String owner
    ) {
        return new DemoWriteInterceptor(
                new DemoSettings(mode, "demo", "demo1234", owner),
                controlService,
                new ObjectMapper()
        );
    }

    private void authenticateAs(String username) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        username, "n/a", List.of()
                )
        );
    }
}
