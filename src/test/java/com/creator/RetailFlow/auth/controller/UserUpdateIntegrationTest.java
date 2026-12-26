package com.creator.RetailFlow.auth.controller;

import com.creator.RetailFlow.auth.entity.Role;
import com.creator.RetailFlow.auth.entity.User;
import com.creator.RetailFlow.auth.repository.UserRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/*
 * End-to-end H2 coverage for issue #40: admins can edit usernames, roles
 * and optionally passwords; blank passwords keep the stored hash; invalid
 * or duplicate updates are rejected; login works with the new credentials.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@WithMockUser(username = "admin", roles = "ADMIN")
@Transactional
class UserUpdateIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private EntityManager entityManager;

    @Test
    void adminUpdatesUsernameRoleAndPasswordAndResponseHidesHash()
            throws Exception {

        User target = createUser("edit-user-1", "oldpass1", Role.CASHIER);
        Long targetId = target.getId();
        String oldHash = target.getPasswordHash();

        mockMvc.perform(put("/api/users/{id}", targetId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "edit-user-1-renamed",
                                  "role": "ADMIN",
                                  "password": "newpass1"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(
                        MediaType.APPLICATION_JSON
                ))
                .andExpect(jsonPath("$.id").value(targetId))
                .andExpect(jsonPath("$.username")
                        .value("edit-user-1-renamed"))
                .andExpect(jsonPath("$.role").value("ADMIN"))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        User updated = reload(targetId);

        assertThat(updated.getUsername()).isEqualTo("edit-user-1-renamed");
        assertThat(updated.getRole()).isEqualTo(Role.ADMIN);
        assertThat(updated.getPasswordHash()).isNotEqualTo(oldHash);
        assertThat(passwordEncoder.matches(
                "newpass1",
                updated.getPasswordHash()
        )).isTrue();
        assertThat(passwordEncoder.matches(
                "oldpass1",
                updated.getPasswordHash()
        )).isFalse();

        // Login with the updated username, role and password still works.
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "edit-user-1-renamed",
                                  "password": "newpass1"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.username")
                        .value("edit-user-1-renamed"))
                .andExpect(jsonPath("$.role").value("ADMIN"));

        // The list reflects the saved username and role without exposing
        // the password or its hash.
        mockMvc.perform(get("/api/users"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(
                        "\"username\":\"edit-user-1-renamed\""
                )))
                .andExpect(content().string(containsString(
                        "\"role\":\"ADMIN\""
                )))
                .andExpect(content().string(not(containsString(
                        "passwordHash"
                ))));

        // The old credentials no longer authenticate.
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "edit-user-1",
                                  "password": "oldpass1"
                                }
                                """))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void omittedOrBlankPasswordPreservesExistingHash() throws Exception {

        User target = createUser("edit-user-2", "oldpass2", Role.CASHIER);
        Long targetId = target.getId();
        String originalHash = target.getPasswordHash();

        mockMvc.perform(put("/api/users/{id}", targetId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "edit-user-2a",
                                  "role": "ADMIN"
                                }
                                """))
                .andExpect(status().isOk());

        User afterOmitted = reload(targetId);
        assertThat(afterOmitted.getUsername()).isEqualTo("edit-user-2a");
        assertThat(afterOmitted.getRole()).isEqualTo(Role.ADMIN);
        assertThat(afterOmitted.getPasswordHash()).isEqualTo(originalHash);

        mockMvc.perform(put("/api/users/{id}", targetId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "edit-user-2b",
                                  "role": "CASHIER",
                                  "password": "   "
                                }
                                """))
                .andExpect(status().isOk());

        User afterBlank = reload(targetId);
        assertThat(afterBlank.getUsername()).isEqualTo("edit-user-2b");
        assertThat(afterBlank.getRole()).isEqualTo(Role.CASHIER);
        assertThat(afterBlank.getPasswordHash()).isEqualTo(originalHash);

        mockMvc.perform(put("/api/users/{id}", targetId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "edit-user-2c",
                                  "role": "CASHIER",
                                  "password": ""
                                }
                                """))
                .andExpect(status().isOk());

        User afterEmpty = reload(targetId);
        assertThat(afterEmpty.getUsername()).isEqualTo("edit-user-2c");
        assertThat(afterEmpty.getPasswordHash()).isEqualTo(originalHash);
        assertThat(passwordEncoder.matches(
                "oldpass2",
                afterEmpty.getPasswordHash()
        )).isTrue();
    }

    @Test
    void shortPasswordIsRejectedWithoutChangingAccount() throws Exception {

        User target = createUser("edit-user-3", "oldpass3", Role.CASHIER);
        Long targetId = target.getId();
        String originalHash = target.getPasswordHash();

        mockMvc.perform(put("/api/users/{id}", targetId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "edit-user-3-renamed",
                                  "role": "ADMIN",
                                  "password": "12345"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error")
                        .value("Password must be at least 6 characters"));

        User unchanged = reload(targetId);
        assertThat(unchanged.getUsername()).isEqualTo("edit-user-3");
        assertThat(unchanged.getRole()).isEqualTo(Role.CASHIER);
        assertThat(unchanged.getPasswordHash()).isEqualTo(originalHash);
    }

    @Test
    void duplicateUsernameIsRejectedButKeepingOwnUsernameWorks()
            throws Exception {

        User first = createUser("edit-user-4a", "oldpass4", Role.CASHIER);
        User second = createUser("edit-user-4b", "oldpass4", Role.CASHIER);
        Long secondId = second.getId();
        String secondHash = second.getPasswordHash();

        mockMvc.perform(put("/api/users/{id}", secondId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "edit-user-4a",
                                  "role": "ADMIN"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error")
                        .value("Username already taken"));

        User unchanged = reload(secondId);
        assertThat(unchanged.getUsername()).isEqualTo("edit-user-4b");
        assertThat(unchanged.getRole()).isEqualTo(Role.CASHIER);
        assertThat(unchanged.getPasswordHash()).isEqualTo(secondHash);
        assertThat(userRepository.findById(first.getId())).isPresent();

        // Sending the account's own username is not a duplicate.
        mockMvc.perform(put("/api/users/{id}", secondId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "edit-user-4b",
                                  "role": "ADMIN"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("ADMIN"));

        assertThat(reload(secondId).getRole()).isEqualTo(Role.ADMIN);
    }

    @Test
    void unknownUserReturns404() throws Exception {

        mockMvc.perform(put("/api/users/999999")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "nobody",
                                  "role": "CASHIER"
                                }
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error")
                        .value("User not found with id: 999999"));
    }

    @Test
    void invalidRoleAndMissingFieldsAreRejected() throws Exception {

        User target = createUser("edit-user-6", "oldpass6", Role.CASHIER);
        Long targetId = target.getId();

        mockMvc.perform(put("/api/users/{id}", targetId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "edit-user-6",
                                  "role": "MANAGER"
                                }
                                """))
                .andExpect(status().isBadRequest());

        mockMvc.perform(put("/api/users/{id}", targetId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "edit-user-6"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error")
                        .value("role: Role is required"));

        mockMvc.perform(put("/api/users/{id}", targetId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "   ",
                                  "role": "ADMIN"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error")
                        .value("username: Username is required"));

        User unchanged = reload(targetId);
        assertThat(unchanged.getUsername()).isEqualTo("edit-user-6");
        assertThat(unchanged.getRole()).isEqualTo(Role.CASHIER);
    }

    @Test
    void lastAdminCannotBeDemoted() throws Exception {

        User admin = userRepository.findByUsername("admin").orElseThrow();
        Long adminId = admin.getId();

        mockMvc.perform(put("/api/users/{id}", adminId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "admin",
                                  "role": "CASHIER"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error")
                        .value("At least one admin account is required"));

        assertThat(reload(adminId).getRole()).isEqualTo(Role.ADMIN);
    }

    @Test
    @WithMockUser(username = "edit-self-admin", roles = "ADMIN")
    void adminCanEditOwnUsernameAndPassword() throws Exception {

        User self = createUser(
                "edit-self-admin",
                "oldpass7",
                Role.ADMIN
        );
        Long selfId = self.getId();

        mockMvc.perform(put("/api/users/{id}", selfId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "edit-self-admin-renamed",
                                  "role": "ADMIN",
                                  "password": "newpass7"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username")
                        .value("edit-self-admin-renamed"))
                .andExpect(jsonPath("$.role").value("ADMIN"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        User updated = reload(selfId);
        assertThat(updated.getUsername())
                .isEqualTo("edit-self-admin-renamed");
        assertThat(updated.getRole()).isEqualTo(Role.ADMIN);
        assertThat(passwordEncoder.matches(
                "newpass7",
                updated.getPasswordHash()
        )).isTrue();

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "edit-self-admin-renamed",
                                  "password": "newpass7"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty());
    }

    private User createUser(String username, String rawPassword, Role role) {
        User user = new User();
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        user.setRole(role);
        return userRepository.saveAndFlush(user);
    }

    private User reload(Long id) {
        userRepository.flush();
        entityManager.clear();
        return userRepository.findById(id).orElseThrow();
    }
}
