package com.creator.RetailFlow.demo.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;

/*
 * Everything the demo module needs from the environment, in one place.
 *
 * Demo mode is opt-in: with DEMO_MODE unset every demo bean stays inert,
 * so a real deployment cannot seed or reset its database by accident.
 */
@Component
public class DemoSettings {

    private final boolean mode;
    private final String username;
    private final String password;
    private final String ownerUsername;
    private final boolean resetOnStartup;
    private final int resetIntervalHours;

    public DemoSettings(
            @Value("${demo.mode:false}") boolean mode,
            @Value("${demo.username:demo}") String username,
            @Value("${demo.password:demo1234}") String password,
            @Value("${ADMIN_USERNAME:admin}") String ownerUsername,
            @Value("${demo.reset-on-startup:true}") boolean resetOnStartup,
            @Value("${demo.reset-interval-hours:6}") int resetIntervalHours
    ) {
        this.mode = mode;
        this.username = username;
        this.password = password;
        this.ownerUsername = ownerUsername;
        this.resetOnStartup = resetOnStartup;
        this.resetIntervalHours = resetIntervalHours;
    }

    /*
     * The demo account and the owner account must be different people
     * (or at least different usernames). If they collide, pausing demo
     * editing would also lock the owner out, so fail early instead of
     * shipping a confusing deployment.
     */
    public void validate() {
        if (!mode) {
            return;
        }

        if (username == null || username.isBlank()) {
            throw new IllegalStateException(
                    "demo.username must not be blank when demo mode is enabled"
            );
        }

        if (password == null || password.isBlank()) {
            throw new IllegalStateException(
                    "demo.password must not be blank when demo mode is enabled"
            );
        }

        if (username.equals(ownerUsername)) {
            throw new IllegalStateException(
                    "demo.username must differ from ADMIN_USERNAME: "
                            + "the owner administrator must stay able to "
                            + "pause the demo"
            );
        }
    }

    @PostConstruct
    void init() {
        validate();
    }

    public boolean isMode() {
        return mode;
    }

    public String getUsername() {
        return username;
    }

    public String getPassword() {
        return password;
    }

    public String getOwnerUsername() {
        return ownerUsername;
    }

    public boolean isOwner(String username) {
        return username != null && username.equals(ownerUsername);
    }

    public boolean isResetOnStartup() {
        return resetOnStartup;
    }

    public int getResetIntervalHours() {
        return resetIntervalHours;
    }
}
