package com.creator.RetailFlow.demo.security;

import com.creator.RetailFlow.demo.config.DemoSettings;
import com.creator.RetailFlow.demo.service.DemoControlService;
import tools.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.nio.charset.StandardCharsets;
import java.util.Map;

/*
 * The server-side half of the owner's kill switch.
 *
 * When demo mode is on and the owner has paused editing, every mutating
 * API request from an account other than the owner is rejected here.
 * Hiding buttons in the frontend is not enough: a visitor can call the
 * API directly with the demo token, and the demo account is an ADMIN.
 *
 * The owner account is always allowed through, so the switch can be
 * turned back on from the UI.
 */
@Component
public class DemoWriteInterceptor implements HandlerInterceptor {

    private static final String PAUSED_MESSAGE =
            "Demo editing is paused by the administrator. "
                    + "You can browse the workspace, but changes are disabled "
                    + "until the owner resumes editing.";

    private final DemoSettings settings;
    private final DemoControlService controlService;
    private final ObjectMapper objectMapper;

    public DemoWriteInterceptor(
            DemoSettings settings,
            DemoControlService controlService,
            ObjectMapper objectMapper
    ) {
        this.settings = settings;
        this.controlService = controlService;
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean preHandle(
            HttpServletRequest request,
            HttpServletResponse response,
            Object handler
    ) throws Exception {

        if (!settings.isMode() || isSafeMethod(request.getMethod())) {
            return true;
        }

        Authentication authentication = SecurityContextHolder
                .getContext()
                .getAuthentication();

        if (authentication == null
                || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            // The security chain will reject an unauthenticated call.
            return true;
        }

        if (settings.getOwnerUsername().equals(authentication.getName())) {
            return true;
        }

        if (controlService.isWritesEnabled()) {
            return true;
        }

        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(
                response.getWriter(),
                Map.of("error", PAUSED_MESSAGE)
        );

        return false;
    }

    private boolean isSafeMethod(String method) {
        return "GET".equals(method)
                || "HEAD".equals(method)
                || "OPTIONS".equals(method)
                || "TRACE".equals(method);
    }
}
