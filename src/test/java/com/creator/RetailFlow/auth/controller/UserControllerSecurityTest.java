package com.creator.RetailFlow.auth.controller;

import com.creator.RetailFlow.auth.dto.UpdateUserRequest;
import com.creator.RetailFlow.auth.dto.UserResponse;
import com.creator.RetailFlow.auth.entity.Role;
import com.creator.RetailFlow.auth.service.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/*
 * Listing and editing accounts are admin-only. The service is mocked so
 * this test only proves the HTTP layer enforces the role.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class UserControllerSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private UserService userService;

    @Test
    @WithMockUser(username = "priya", roles = "CASHIER")
    void cashierCannotListUsers() throws Exception {

        mockMvc.perform(get("/api/users"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(userService);
    }

    @Test
    @WithMockUser(username = "priya", roles = "CASHIER")
    void cashierCannotUpdateUser() throws Exception {

        mockMvc.perform(put("/api/users/2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "priya2",
                                  "role": "ADMIN",
                                  "password": "newpass1"
                                }
                                """))
                .andExpect(status().isForbidden());

        verifyNoInteractions(userService);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void adminCanListUsersWithoutPasswordHashes() throws Exception {

        when(userService.listUsers()).thenReturn(List.of(
                new UserResponse(1L, "admin", Role.ADMIN),
                new UserResponse(2L, "priya", Role.CASHIER)
        ));

        mockMvc.perform(get("/api/users"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].username").value("admin"))
                .andExpect(jsonPath("$[0].role").value("ADMIN"))
                .andExpect(jsonPath("$[1].username").value("priya"))
                .andExpect(jsonPath("$[1].role").value("CASHIER"))
                .andExpect(jsonPath("$[0].passwordHash").doesNotExist());
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void adminCanUpdateUser() throws Exception {

        when(userService.updateUser(eq(2L), any(UpdateUserRequest.class)))
                .thenReturn(new UserResponse(2L, "priya", Role.ADMIN));

        mockMvc.perform(put("/api/users/2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "priya",
                                  "role": "ADMIN",
                                  "password": "newpass1"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(2))
                .andExpect(jsonPath("$.username").value("priya"))
                .andExpect(jsonPath("$.role").value("ADMIN"))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        verify(userService).updateUser(
                eq(2L),
                any(UpdateUserRequest.class)
        );
    }
}
