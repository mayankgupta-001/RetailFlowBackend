package com.creator.RetailFlow.sale.controller;

import com.creator.RetailFlow.sale.entity.SaleReturn;
import com.creator.RetailFlow.sale.service.ReturnService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.domain.Page;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/*
 * The approval queue and the money-moving actions are admin-only. The
 * service is mocked so this test only proves the HTTP layer enforces the
 * role, not the business rules.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ReturnControllerSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ReturnService returnService;

    @Test
    @WithMockUser(username = "priya", roles = "CASHIER")
    void cashierCannotListReturns() throws Exception {

        mockMvc.perform(get("/api/returns"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void adminCanListReturns() throws Exception {

        when(returnService.getReturns(any(), anyString(), any()))
                .thenReturn(Page.<SaleReturn>empty());

        mockMvc.perform(get("/api/returns"))
                .andExpect(status().isOk());
    }

    @Test
    @WithMockUser(username = "priya", roles = "CASHIER")
    void cashierCannotApproveAReturn() throws Exception {

        mockMvc.perform(post("/api/returns/1/approve"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "priya", roles = "CASHIER")
    void cashierCannotRejectAReturn() throws Exception {

        mockMvc.perform(post("/api/returns/1/reject"))
                .andExpect(status().isForbidden());
    }
}
