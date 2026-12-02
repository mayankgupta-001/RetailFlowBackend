package com.creator.RetailFlow.auth.dto;

import com.creator.RetailFlow.auth.entity.Role;
import com.creator.RetailFlow.auth.entity.User;

/*
 * Identity-only view of an account. Deliberately excludes passwordHash
 * so hashes can never leak through an API response.
 */
public class UserResponse {

    private final Long id;
    private final String username;
    private final Role role;

    public UserResponse(Long id, String username, Role role) {
        this.id = id;
        this.username = username;
        this.role = role;
    }

    public static UserResponse from(User user) {
        return new UserResponse(user.getId(), user.getUsername(), user.getRole());
    }

    public Long getId() {
        return id;
    }

    public String getUsername() {
        return username;
    }

    public Role getRole() {
        return role;
    }
}
