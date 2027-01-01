package com.creator.RetailFlow.demo.controller;

import com.creator.RetailFlow.demo.config.DemoSettings;
import com.creator.RetailFlow.demo.dto.DemoResetResult;
import com.creator.RetailFlow.demo.dto.DemoStatusResponse;
import com.creator.RetailFlow.demo.dto.DemoWritesRequest;
import com.creator.RetailFlow.demo.service.DemoControlService;
import com.creator.RetailFlow.demo.service.DemoDataService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DemoControllerTest {

    private final DemoControlService controlService =
            mock(DemoControlService.class);
    private final DemoDataService dataService =
            mock(DemoDataService.class);

    @Test
    void disabledDemoReportsItselfAsOffWithoutLeakingCredentials() {

        DemoController controller = controller(
                new DemoSettings(false, "demo", "demo1234", "admin")
        );

        DemoStatusResponse status = controller.status(owner());

        assertFalse(status.enabled());
        assertNull(status.username());
        assertNull(status.password());
        assertTrue(status.writesEnabled());
        assertFalse(status.canManage());
    }

    @Test
    void enabledDemoExposesCredentialsAndFlagsTheOwner() {

        DemoController controller = controller(settings());
        when(controlService.isWritesEnabled()).thenReturn(true);

        DemoStatusResponse asVisitor = controller.status(cashier());
        DemoStatusResponse asOwner = controller.status(owner());

        assertTrue(asVisitor.enabled());
        assertEquals("demo", asVisitor.username());
        assertEquals("demo1234", asVisitor.password());
        assertTrue(asVisitor.writesEnabled());
        assertFalse(asVisitor.canManage());
        assertTrue(asOwner.canManage());
    }

    @Test
    @SuppressWarnings("unchecked")
    void ownerCanPauseWrites() {

        DemoController controller = controller(settings());
        when(controlService.isWritesEnabled()).thenReturn(false);

        DemoWritesRequest request = new DemoWritesRequest();
        request.setEnabled(false);

        DemoStatusResponse status = controller.setWrites(request, owner());

        verify(controlService).setWritesEnabled(false, "admin");
        assertFalse(status.writesEnabled());
        assertTrue(status.canManage());
    }

    @Test
    void visitorCannotPauseWrites() {

        DemoController controller = controller(settings());
        DemoWritesRequest request = new DemoWritesRequest();
        request.setEnabled(false);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> controller.setWrites(request, cashier())
        );

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
        verify(controlService, never())
                .setWritesEnabled(false, "priya");
    }

    @Test
    void disabledDemoReturnsNotFoundForManagement() {

        DemoController disabled = controller(
                new DemoSettings(false, "demo", "demo1234", "admin")
        );

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> disabled.reset(owner())
        );

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
        verify(dataService, never()).reset();
    }

    @Test
    void onlyTheOwnerCanTriggerTheManualReset() {

        DemoController controller = controller(settings());

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> controller.reset(cashier())
        );

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
        verify(dataService, never()).reset();
    }

    @Test
    void ownerCanTriggerAReset() {

        DemoController controller = controller(settings());
        DemoResetResult expected = new DemoResetResult(
                "Demo workspace cleared", 4, 7, 2, 1, 1, 1200,
                LocalDateTime.of(2026, 12, 26, 12, 0)
        );
        when(dataService.reset()).thenReturn(expected);

        assertEquals(expected, controller.reset(owner()));
        verify(dataService).reset();
    }

    private DemoController controller(DemoSettings settings) {
        return new DemoController(settings, controlService, dataService);
    }

    private DemoSettings settings() {
        return new DemoSettings(true, "demo", "demo1234", "admin");
    }

    private Authentication owner() {
        return new UsernamePasswordAuthenticationToken(
                "admin", "n/a", List.of()
        );
    }

    private Authentication cashier() {
        return new UsernamePasswordAuthenticationToken(
                "priya", "n/a", List.of()
        );
    }
}
