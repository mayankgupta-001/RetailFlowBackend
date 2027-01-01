package com.creator.RetailFlow.auth.controller;

import com.creator.RetailFlow.auth.dto.UpdateUserRequest;
import com.creator.RetailFlow.auth.dto.UserResponse;
import com.creator.RetailFlow.auth.service.UserService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/users")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping
    @PreAuthorize("@storeAuthorization.isBusinessOwner()")
    public List<UserResponse> listUsers() {
        return userService.listUsers();
    }

    /*
     * Business-owner account edit. Returns the updated UserResponse (never
     * the password hash), 404 when the user does not exist, and 400 for
     * duplicate usernames, invalid roles, or invalid passwords.
     */
    @PutMapping("/{id}")
    @PreAuthorize("@storeAuthorization.isBusinessOwner()")
    public UserResponse updateUser(
            @PathVariable Long id,
            @Valid @RequestBody UpdateUserRequest request
    ) {
        return userService.updateUser(id, request);
    }
}
