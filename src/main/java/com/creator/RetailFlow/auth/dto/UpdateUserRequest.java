package com.creator.RetailFlow.auth.dto;

import com.creator.RetailFlow.auth.entity.Role;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/*
 * Admin-only account edit payload. The password is optional: null or
 * blank keeps the stored hash, while any non-blank value must meet the
 * minimum six-character rule (validated by UserService so the blank
 * "leave unchanged" case and the length rule can coexist).
 */
public class UpdateUserRequest {

    @NotBlank(message = "Username is required")
    private String username;

    private String password;

    @NotNull(message = "Role is required")
    private Role role;

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public Role getRole() {
        return role;
    }

    public void setRole(Role role) {
        this.role = role;
    }
}
