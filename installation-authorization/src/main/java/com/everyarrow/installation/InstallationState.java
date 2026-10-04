package com.everyarrow.installation;

public enum InstallationState {
    UNREGISTERED, ACTIVE, RENEWAL_PENDING, GRACE, EXPIRED, REVOKED;
    public boolean permitsWork() {
        return this == ACTIVE || this == RENEWAL_PENDING || this == GRACE;
    }
}
