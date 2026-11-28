package com.autoservice.audit;

import org.hibernate.envers.RevisionListener;

public class AuditRevisionListener implements RevisionListener {
    @Override
    public void newRevision(Object revision) {
        ((AuditRevision) revision).setChangedBy(CurrentAuditor.name());
    }
}
