package com.creator.RetailFlow.auth.service;

import com.creator.RetailFlow.auth.dto.UpdateUserRequest;
import com.creator.RetailFlow.auth.dto.UserResponse;
import com.creator.RetailFlow.auth.entity.Role;
import com.creator.RetailFlow.auth.entity.User;
import com.creator.RetailFlow.auth.repository.UserRepository;
import com.creator.RetailFlow.exception.ResourceNotFoundException;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class UserService {

    private static final int MIN_PASSWORD_LENGTH = 6;

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public UserService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder
    ) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    /*
     * Admins first, then alphabetically. The team is small enough that a
     * flat list beats pagination, and the users page renders it as-is.
     */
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

    /*
     * Updates an existing account's username, role, and optionally its
     * password. A null or blank password keeps the existing hash; a
     * non-blank password must meet the same six-character minimum as
     * registration and is encoded with the configured PasswordEncoder.
     *
     * The last ADMIN account cannot be demoted to CASHIER, because that
     * would lock every administrator out of account management.
     */
    @Transactional
    public UserResponse updateUser(Long id, UpdateUserRequest request) {

        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "User not found with id: " + id
                ));

        String username = request.getUsername();

        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("Username is required");
        }

        Role role = request.getRole();

        if (role == null) {
            throw new IllegalArgumentException("Role is required");
        }

        if (userRepository.existsByUsernameAndIdNot(username, id)) {
            throw new IllegalArgumentException("Username already taken");
        }

        boolean demotingAdmin =
                user.getRole() == Role.ADMIN && role != Role.ADMIN;

        if (demotingAdmin
                && userRepository.countByRole(Role.ADMIN) <= 1) {
            throw new IllegalArgumentException(
                    "At least one admin account is required"
            );
        }

        String password = request.getPassword();

        if (password != null && !password.isBlank()) {
            if (password.length() < MIN_PASSWORD_LENGTH) {
                throw new IllegalArgumentException(
                        "Password must be at least 6 characters"
                );
            }
            user.setPasswordHash(passwordEncoder.encode(password));
        }

        user.setUsername(username);
        user.setRole(role);

        return UserResponse.from(userRepository.save(user));
    }
}
