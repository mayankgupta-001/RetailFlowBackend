package com.creator.RetailFlow.demo.controller;

import com.creator.RetailFlow.demo.config.DemoSettings;
import com.creator.RetailFlow.demo.dto.DemoResetResult;
import com.creator.RetailFlow.demo.dto.DemoStatusResponse;
import com.creator.RetailFlow.demo.dto.DemoWritesRequest;
import com.creator.RetailFlow.demo.service.DemoControlService;
import com.creator.RetailFlow.demo.service.DemoDataService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/*
 * Public status + owner controls for the demo workspace.
 *
 * GET /api/demo/status is open so the login page can advertise the demo
 * credentials before anyone signs in. Everything that changes state
 * (pausing writes, clearing the workspace) is restricted to the owner
 * account named by ADMIN_USERNAME.
 */
@RestController
@RequestMapping("/api/demo")
public class DemoController {

    private final DemoSettings settings;
    private final DemoControlService controlService;
    private final DemoDataService dataService;

    public DemoController(
            DemoSettings settings,
            DemoControlService controlService,
            DemoDataService dataService
    ) {
        this.settings = settings;
        this.controlService = controlService;
        this.dataService = dataService;
    }

    @GetMapping("/status")
    public DemoStatusResponse status(Authentication authentication) {

        if (!settings.isMode()) {
            return new DemoStatusResponse(
                    false,
                    null,
                    null,
                    true,
                    false
            );
        }

        return new DemoStatusResponse(
                true,
                settings.getUsername(),
                settings.getPassword(),
                controlService.isWritesEnabled(),
                isOwner(authentication)
        );
    }

    @PatchMapping("/writes")
    public DemoStatusResponse setWrites(
            @Valid @RequestBody DemoWritesRequest request,
            Authentication authentication
    ) {

        requireOwner(authentication);

        controlService.setWritesEnabled(
                Boolean.TRUE.equals(request.getEnabled()),
                authentication.getName()
        );

        return status(authentication);
    }

    /*
     * Manual-only reset. There is no startup reset and no scheduler: this
     * endpoint is the only path that clears demo data, and only the owner
     * can invoke it.
     */
    @PostMapping("/reset")
    public DemoResetResult reset(Authentication authentication) {

        requireOwner(authentication);

        return dataService.reset();
    }

    private void requireOwner(Authentication authentication) {

        if (!settings.isMode()) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Demo mode is disabled"
            );
        }

        if (!isOwner(authentication)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Only the owner administrator can manage the demo workspace"
            );
        }
    }

    private boolean isOwner(Authentication authentication) {
        return authentication != null
                && authentication.isAuthenticated()
                && settings.isOwner(authentication.getName());
    }
}
