package com.creator.RetailFlow.product.controller;

import com.creator.RetailFlow.product.dto.ProductResponse;
import com.creator.RetailFlow.product.service.ProductService;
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
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/*
 * Archiving, restoring and archived listing are admin-only. The service
 * is mocked so this test only proves the HTTP layer enforces the role.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ProductControllerSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ProductService productService;

    @Test
    @WithMockUser(username = "priya", roles = "CASHIER")
    void cashierCannotListArchivedProducts() throws Exception {

        mockMvc.perform(get("/api/products/archived"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void adminCanListArchivedProducts() throws Exception {

        when(productService.getArchivedProducts(any(), any(), any()))
                .thenReturn(Page.empty());

        mockMvc.perform(get("/api/products/archived"))
                .andExpect(status().isOk());
    }

    @Test
    @WithMockUser(username = "priya", roles = "CASHIER")
    void cashierCannotArchiveAProduct() throws Exception {

        mockMvc.perform(post("/api/products/1/archive"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "priya", roles = "CASHIER")
    void cashierCannotRestoreAProduct() throws Exception {

        mockMvc.perform(post("/api/products/1/restore"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "priya", roles = "CASHIER")
    void cashierCannotDeleteAProduct() throws Exception {

        mockMvc.perform(delete("/api/products/1"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void adminCanArchiveAndRestoreAProduct() throws Exception {

        ProductResponse product = new ProductResponse(
                1L,
                "Coffee",
                "8900001",
                null,
                null,
                10,
                2,
                "Grocery",
                null,
                null,
                false,
                null,
                null,
                null,
                true,
                null
        );

        when(productService.archiveProduct(1L)).thenReturn(product);
        when(productService.restoreProduct(1L)).thenReturn(product);

        mockMvc.perform(post("/api/products/1/archive"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/products/1/restore"))
                .andExpect(status().isOk());
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void adminCanDeleteAProduct() throws Exception {

        mockMvc.perform(delete("/api/products/1"))
                .andExpect(status().isNoContent());
    }

    @Test
    void anonymousCallerCannotFetchBarcodeImage() throws Exception {

        mockMvc.perform(get("/api/products/1/barcode-image"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "priya", roles = "CASHIER")
    void activeStoreRoleCanFetchBarcodeImage() throws Exception {

        when(productService.getBarcodeImage(1L))
                .thenReturn(new byte[]{1, 2, 3});

        mockMvc.perform(get("/api/products/1/barcode-image"))
                .andExpect(status().isOk());
    }
}
