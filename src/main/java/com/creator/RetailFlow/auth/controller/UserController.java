package com.creator.RetailFlow.auth.controller;

import com.creator.RetailFlow.auth.dto.UserResponse;
import com.creator.RetailFlow.auth.repository.UserRepository;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/users")
public class UserController {

    private final UserRepository userRepository;

    public UserController(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    /*
     * Admins first, then alphabetically. The team is small enough that a
     * flat list beats pagination, and the users page renders it as-is.
     */
    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public List<UserResponse> listUsers() {
        return userRepository
                .findAll(
                        Sort.by("role").ascending()
                                .and(Sort.by("username").ascending())
                )
                .stream()
                .map(UserResponse::from)
                .toList();
    }
}
