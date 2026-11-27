package com.autoservice.idempotency;

import com.autoservice.dto.ServiceResponse;
import org.springframework.http.ResponseEntity;
import java.net.URI;

public record SavedCreation(int status, String location, ServiceResponse body) {
    public ResponseEntity<ServiceResponse> response() {
        return ResponseEntity.status(status).location(URI.create(location)).body(body);
    }
}
