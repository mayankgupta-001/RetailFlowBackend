package com.creator.RetailFlow.demo.dto;

/*
 * Response for GET /api/demo/status.
 *
 * The username and password are public by design: the status endpoint is
 * what lets the login page advertise the demo account. The owner's
 * username is not included; canManage is enough for the banner.
 */
public record DemoStatusResponse(
        boolean enabled,
        String username,
        String password,
        boolean writesEnabled,
        int resetIntervalHours,
        boolean canManage
) {
}
