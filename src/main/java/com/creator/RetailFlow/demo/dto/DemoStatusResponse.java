package com.creator.RetailFlow.demo.dto;

/*
 * Response for GET /api/demo/status.
 *
 * The username and password are public by design: the status endpoint is
 * what lets the login page advertise the demo account. The owner's
 * username is not included; canManage is enough for the banner.
 *
 * There is intentionally no reset interval: the workspace never resets
 * on a schedule. The owner clears it manually.
 */
public record DemoStatusResponse(
        boolean enabled,
        String username,
        String password,
        boolean writesEnabled,
        boolean canManage
) {
}
