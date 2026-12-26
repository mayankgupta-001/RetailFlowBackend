package com.creator.RetailFlow.auth.service;

import com.creator.RetailFlow.auth.dto.UpdateUserRequest;
import com.creator.RetailFlow.auth.dto.UserResponse;
import com.creator.RetailFlow.auth.entity.Role;
import com.creator.RetailFlow.auth.entity.User;
import com.creator.RetailFlow.auth.repository.UserRepository;
import com.creator.RetailFlow.exception.ResourceNotFoundException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @InjectMocks
    private UserService userService;

    @Test
    void listUsersKeepsExistingOrderingAndOmitsPasswordHash() {

        User user = user(2L, "priya", Role.CASHIER, "stored-hash");

        Sort expectedSort = Sort.by("role").ascending()
                .and(Sort.by("username").ascending());

        when(userRepository.findAll(expectedSort)).thenReturn(List.of(user));

        List<UserResponse> users = userService.listUsers();

        assertThat(users).hasSize(1);
        assertThat(users.get(0).getId()).isEqualTo(2L);
        assertThat(users.get(0).getUsername()).isEqualTo("priya");
        assertThat(users.get(0).getRole()).isEqualTo(Role.CASHIER);
    }

    @Test
    void updateChangesUsernameAndRoleAndPreservesHashWhenPasswordBlank() {

        User user = user(2L, "priya", Role.CASHIER, "stored-hash");

        when(userRepository.findById(2L)).thenReturn(Optional.of(user));
        when(userRepository.existsByUsernameAndIdNot("priya2", 2L))
                .thenReturn(false);
        when(userRepository.save(user)).thenReturn(user);

        UserResponse response = userService.updateUser(
                2L,
                request("priya2", Role.ADMIN, "   ")
        );

        assertThat(response.getId()).isEqualTo(2L);
        assertThat(response.getUsername()).isEqualTo("priya2");
        assertThat(response.getRole()).isEqualTo(Role.ADMIN);
        assertThat(user.getPasswordHash()).isEqualTo("stored-hash");
        verifyNoInteractions(passwordEncoder);
    }

    @Test
    void updatePreservesHashWhenPasswordOmitted() {

        User user = user(2L, "priya", Role.CASHIER, "stored-hash");

        when(userRepository.findById(2L)).thenReturn(Optional.of(user));
        when(userRepository.existsByUsernameAndIdNot("priya2", 2L))
                .thenReturn(false);
        when(userRepository.save(user)).thenReturn(user);

        userService.updateUser(
                2L,
                request("priya2", Role.CASHIER, null)
        );

        assertThat(user.getPasswordHash()).isEqualTo("stored-hash");
        verifyNoInteractions(passwordEncoder);
    }

    @Test
    void updateEncodesNewPasswordWhenProvided() {

        User user = user(2L, "priya", Role.CASHIER, "stored-hash");

        when(userRepository.findById(2L)).thenReturn(Optional.of(user));
        when(userRepository.existsByUsernameAndIdNot("priya", 2L))
                .thenReturn(false);
        when(passwordEncoder.encode("newpass1")).thenReturn("encoded-new");
        when(userRepository.save(user)).thenReturn(user);

        userService.updateUser(
                2L,
                request("priya", Role.ADMIN, "newpass1")
        );

        assertThat(user.getUsername()).isEqualTo("priya");
        assertThat(user.getRole()).isEqualTo(Role.ADMIN);
        assertThat(user.getPasswordHash()).isEqualTo("encoded-new");
        verify(passwordEncoder).encode("newpass1");
    }

    @Test
    void updateRejectsShortPasswordWithoutPersisting() {

        User user = user(2L, "priya", Role.CASHIER, "stored-hash");

        when(userRepository.findById(2L)).thenReturn(Optional.of(user));
        when(userRepository.existsByUsernameAndIdNot("renamed", 2L))
                .thenReturn(false);

        assertThatThrownBy(() -> userService.updateUser(
                2L,
                request("renamed", Role.ADMIN, "12345")
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Password must be at least 6 characters");

        assertThat(user.getUsername()).isEqualTo("priya");
        assertThat(user.getRole()).isEqualTo(Role.CASHIER);
        assertThat(user.getPasswordHash()).isEqualTo("stored-hash");
        verifyNoInteractions(passwordEncoder);
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void updateRejectsDuplicateUsernameWithoutPersisting() {

        User user = user(2L, "priya", Role.CASHIER, "stored-hash");

        when(userRepository.findById(2L)).thenReturn(Optional.of(user));
        when(userRepository.existsByUsernameAndIdNot("taken", 2L))
                .thenReturn(true);

        assertThatThrownBy(() -> userService.updateUser(
                2L,
                request("taken", Role.ADMIN, null)
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Username already taken");

        assertThat(user.getUsername()).isEqualTo("priya");
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void updateRejectsDemotingTheOnlyAdmin() {

        User admin = user(1L, "admin", Role.ADMIN, "stored-hash");

        when(userRepository.findById(1L)).thenReturn(Optional.of(admin));
        when(userRepository.existsByUsernameAndIdNot("admin", 1L))
                .thenReturn(false);
        when(userRepository.countByRole(Role.ADMIN)).thenReturn(1L);

        assertThatThrownBy(() -> userService.updateUser(
                1L,
                request("admin", Role.CASHIER, null)
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("At least one admin account is required");

        assertThat(admin.getRole()).isEqualTo(Role.ADMIN);
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void updateAllowsDemotingAnAdminWhenAnotherAdminExists() {

        User admin = user(1L, "admin", Role.ADMIN, "stored-hash");

        when(userRepository.findById(1L)).thenReturn(Optional.of(admin));
        when(userRepository.existsByUsernameAndIdNot("admin", 1L))
                .thenReturn(false);
        when(userRepository.countByRole(Role.ADMIN)).thenReturn(2L);
        when(userRepository.save(admin)).thenReturn(admin);

        UserResponse response = userService.updateUser(
                1L,
                request("admin", Role.CASHIER, null)
        );

        assertThat(response.getRole()).isEqualTo(Role.CASHIER);
        assertThat(admin.getRole()).isEqualTo(Role.CASHIER);
    }

    @Test
    void updateRejectsUnknownUser() {

        when(userRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> userService.updateUser(
                99L,
                request("renamed", Role.CASHIER, null)
        ))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("User not found with id: 99");

        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void updateValidatesRequiredFieldsBeforeTouchingTheDatabase() {

        User user = user(2L, "priya", Role.CASHIER, "stored-hash");

        when(userRepository.findById(2L)).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> userService.updateUser(
                2L,
                request("   ", Role.CASHIER, null)
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Username is required");

        assertThatThrownBy(() -> userService.updateUser(
                2L,
                request("priya", null, null)
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Role is required");

        verify(userRepository, never()).existsByUsernameAndIdNot(
                anyString(),
                any()
        );
        verify(userRepository, never()).save(any(User.class));
    }

    private User user(
            Long id,
            String username,
            Role role,
            String passwordHash
    ) {
        User user = new User();
        ReflectionTestUtils.setField(user, "id", id);
        user.setUsername(username);
        user.setRole(role);
        user.setPasswordHash(passwordHash);
        return user;
    }

    private UpdateUserRequest request(
            String username,
            Role role,
            String password
    ) {
        UpdateUserRequest request = new UpdateUserRequest();
        request.setUsername(username);
        request.setRole(role);
        request.setPassword(password);
        return request;
    }
}
