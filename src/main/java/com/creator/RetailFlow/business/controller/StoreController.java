package com.creator.RetailFlow.business.controller;

import com.creator.RetailFlow.business.dto.CreateStoreRequest;
import com.creator.RetailFlow.business.dto.StoreResponse;
import com.creator.RetailFlow.business.dto.StoreStatusRequest;
import com.creator.RetailFlow.business.dto.UpdateStoreRequest;
import com.creator.RetailFlow.business.service.StoreService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/stores")
public class StoreController {

    private final StoreService storeService;

    public StoreController(StoreService storeService) {
        this.storeService = storeService;
    }

    @PostMapping
    public ResponseEntity<StoreResponse> create(
            @Valid @RequestBody CreateStoreRequest request
    ) {

        StoreResponse response = StoreResponse.from(
                storeService.create(request)
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping
    public List<StoreResponse> list() {

        return storeService.list()
                .stream()
                .map(StoreResponse::from)
                .toList();
    }

    @GetMapping("/{id}")
    public StoreResponse get(@PathVariable Long id) {

        return StoreResponse.from(storeService.get(id));
    }

    @PutMapping("/{id}")
    public StoreResponse update(
            @PathVariable Long id,
            @Valid @RequestBody UpdateStoreRequest request
    ) {

        return StoreResponse.from(storeService.update(id, request));
    }

    @PatchMapping("/{id}/status")
    public StoreResponse updateStatus(
            @PathVariable Long id,
            @Valid @RequestBody StoreStatusRequest request
    ) {

        return StoreResponse.from(
                storeService.updateStatus(id, request.getActive())
        );
    }
}
