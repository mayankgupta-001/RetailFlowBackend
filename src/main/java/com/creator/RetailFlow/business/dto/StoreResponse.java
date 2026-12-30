package com.creator.RetailFlow.business.dto;

import com.creator.RetailFlow.business.entity.Store;

import java.time.LocalDateTime;

public class StoreResponse {

    private Long id;
    private String name;
    private String code;
    private String address;
    private String phone;
    private boolean active;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public static StoreResponse from(Store store) {

        StoreResponse response = new StoreResponse();
        response.id = store.getId();
        response.name = store.getName();
        response.code = store.getCode();
        response.address = store.getAddress();
        response.phone = store.getPhone();
        response.active = store.isActive();
        response.createdAt = store.getCreatedAt();
        response.updatedAt = store.getUpdatedAt();
        return response;
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getCode() {
        return code;
    }

    public String getAddress() {
        return address;
    }

    public String getPhone() {
        return phone;
    }

    public boolean isActive() {
        return active;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }
}
