package com.autoservice.idempotency;

import com.autoservice.dto.ServiceResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Aspect
@Component
public class IdempotentCreation {
    private final CreationRequests requests;
    private final HttpServletRequest request;

    public IdempotentCreation(CreationRequests requests, HttpServletRequest request) {
        this.requests = requests;
        this.request = request;
    }

    @Around("execution(* com.autoservice.controller.ServiceController.create(..))")
    public Object create(ProceedingJoinPoint call) throws Throwable {
        String key = request.getHeader("Idempotency-Key");
        if (key == null) return call.proceed();
        if (key.isBlank() || key.length() > 200) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Некоректний Idempotency-Key");
        }
        String user = SecurityContextHolder.getContext().getAuthentication().getName();
        return requests.create(user, key, () -> proceed(call));
    }

    @SuppressWarnings("unchecked")
    private ResponseEntity<ServiceResponse> proceed(ProceedingJoinPoint call) {
        try {
            return (ResponseEntity<ServiceResponse>) call.proceed();
        } catch (RuntimeException | Error error) {
            throw error;
        } catch (Throwable error) {
            throw new IllegalStateException(error);
        }
    }
}
