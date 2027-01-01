package com.creator.RetailFlow.business.controller;

import com.creator.RetailFlow.business.dto.CreateStoreMembershipRequest;
import com.creator.RetailFlow.business.dto.StoreMembershipResponse;
import com.creator.RetailFlow.business.dto.UpdateStoreMembershipRequest;
import com.creator.RetailFlow.business.service.StoreMembershipService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/stores/{storeId}/memberships")
public class StoreMembershipController {

    private final StoreMembershipService storeMembershipService;

    public StoreMembershipController(
            StoreMembershipService storeMembershipService
    ) {
        this.storeMembershipService = storeMembershipService;
    }

    @GetMapping
    public List<StoreMembershipResponse> list(@PathVariable Long storeId) {

        return storeMembershipService.list(storeId)
                .stream()
                .map(StoreMembershipResponse::from)
                .toList();
    }

    @PostMapping
    public ResponseEntity<StoreMembershipResponse> assign(
            @PathVariable Long storeId,
            @Valid @RequestBody CreateStoreMembershipRequest request
    ) {

        StoreMembershipResponse response = StoreMembershipResponse.from(
                storeMembershipService.assign(storeId, request)
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PutMapping("/{membershipId}")
    public StoreMembershipResponse updateRole(
            @PathVariable Long storeId,
            @PathVariable Long membershipId,
            @Valid @RequestBody UpdateStoreMembershipRequest request
    ) {

        return StoreMembershipResponse.from(
                storeMembershipService.updateRole(
                        storeId,
                        membershipId,
                        request
                )
        );
    }

    @DeleteMapping("/{membershipId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(
            @PathVariable Long storeId,
            @PathVariable Long membershipId
    ) {

        storeMembershipService.remove(storeId, membershipId);
    }
}
