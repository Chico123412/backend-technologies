package com.autoservice.audit;

import jakarta.persistence.*;
import org.hibernate.envers.RevisionEntity;
import org.hibernate.envers.RevisionNumber;
import org.hibernate.envers.RevisionTimestamp;

@Entity
@Table(name = "audit_revisions")
@RevisionEntity(AuditRevisionListener.class)
public class AuditRevision {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) @RevisionNumber
    private Integer id;
    @RevisionTimestamp
    private long timestamp;
    @Column(nullable = false)
    private String changedBy;

    public Integer getId() { return id; }
    public long getTimestamp() { return timestamp; }
    public String getChangedBy() { return changedBy; }
    public void setChangedBy(String changedBy) { this.changedBy = changedBy; }
}
