package com.autoservice.report;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import java.util.Map;

@RestControllerAdvice
public class ReportErrors {
    @ExceptionHandler(ReportFailure.class)
    public ResponseEntity<Map<String, String>> failed(ReportFailure error) {
        org.slf4j.LoggerFactory.getLogger(ReportErrors.class).error("Помилка формування PDF", error);
        return ResponseEntity.internalServerError().body(Map.of("message", error.getMessage()));
    }
}
