package com.everyarrow.installation;

public enum LifecycleAction {
    ACTIVATE("/installation-authority/v1/activate"), RENEW("/installation-authority/v1/renew"),
    RECOVER("/installation-authority/v1/recovery/activate"), TRANSFER("/installation-authority/v1/transfer"),
    DEACTIVATE("/installation-authority/v1/deactivate");
    private final String path;
    LifecycleAction(String path) { this.path = path; }
    public String path() { return path; }
    public boolean replacesAuthorization() { return this == RECOVER || this == TRANSFER; }
}
