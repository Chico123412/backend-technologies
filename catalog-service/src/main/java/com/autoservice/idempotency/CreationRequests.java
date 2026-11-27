package com.autoservice.idempotency;

import com.autoservice.dto.ServiceResponse;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.function.Supplier;

@Service
public class CreationRequests {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public CreationRequests(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Transactional
    public ResponseEntity<ServiceResponse> create(String user, String key,
            Supplier<ResponseEntity<ServiceResponse>> action) {
        jdbc.update("INSERT INTO creation_requests (user_id, request_key) VALUES (?, ?) ON CONFLICT DO NOTHING", user, key);
        String saved = jdbc.queryForObject("SELECT response_body FROM creation_requests WHERE user_id=? AND request_key=? FOR UPDATE",
                String.class, user, key);
        try {
            if (saved != null) return json.readValue(saved, SavedCreation.class).response();
            var response = action.get();
            if (response.getStatusCode().is5xxServerError()) {
                org.springframework.transaction.interceptor.TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
                return response;
            }
            var result = new SavedCreation(response.getStatusCode().value(),
                    response.getHeaders().getLocation().toString(), response.getBody());
            jdbc.update("UPDATE creation_requests SET response_body=? WHERE user_id=? AND request_key=?",
                    json.writeValueAsString(result), user, key);
            return response;
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Не вдалося зберегти відповідь створення послуги", error);
        }
    }
}
