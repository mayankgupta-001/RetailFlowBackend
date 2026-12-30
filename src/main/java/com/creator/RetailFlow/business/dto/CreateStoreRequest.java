package com.creator.RetailFlow.business.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public class CreateStoreRequest {

    @NotBlank(message = "Store name is required")
    @Size(
            max = 255,
            message = "Store name must be at most 255 characters"
    )
    private String name;

    @NotBlank(message = "Store code is required")
    @Size(
            max = 50,
            message = "Store code must be at most 50 characters"
    )
    private String code;

    private String address;

    @Size(max = 20, message = "Phone must be at most 20 characters")
    @Pattern(
            regexp = "^\\s*$|^[0-9+()\\- ]{5,20}$",
            message = "Phone must be 5-20 characters containing digits, "
                    + "spaces, +, -, or parentheses"
    )
    private String phone;

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getAddress() {
        return address;
    }

    public void setAddress(String address) {
        this.address = address;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }
}
