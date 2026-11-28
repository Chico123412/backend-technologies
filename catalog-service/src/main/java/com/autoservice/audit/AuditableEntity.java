package com.autoservice.audit;

import jakarta.persistence.Column;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.MappedSuperclass;
import org.hibernate.envers.NotAudited;
import org.springframework.data.annotation.CreatedBy;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedBy;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;
import java.time.Instant;

@MappedSuperclass
@EntityListeners(AuditingEntityListener.class)
public abstract class AuditableEntity {
    @CreatedDate @NotAudited
    @Column(nullable = false, updatable = false)
    private Instant createdAt;
    @CreatedBy @NotAudited
    @Column(nullable = false, updatable = false)
    private String createdBy;
    @LastModifiedDate @NotAudited
    @Column(nullable = false)
    private Instant updatedAt;
    @LastModifiedBy @NotAudited
    @Column(nullable = false)
    private String updatedBy;

    public Instant getCreatedAt() { return createdAt; }
    public String getCreatedBy() { return createdBy; }
    public Instant getUpdatedAt() { return updatedAt; }
    public String getUpdatedBy() { return updatedBy; }
}
