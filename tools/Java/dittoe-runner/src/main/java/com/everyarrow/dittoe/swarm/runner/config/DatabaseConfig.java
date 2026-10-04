package com.everyarrow.dittoe.swarm.runner.config;

import com.google.gson.annotations.SerializedName;

public class DatabaseConfig {
    @SerializedName("username")
    private String username;

    @SerializedName("password")
    private String password;

    @SerializedName("serverName")
    private String serverName;

    @SerializedName("portNumber")
    private int portNumber;

    @SerializedName("databaseName")
    private String databaseName;

    @SerializedName("secretKey")
    private String secretKey;

    public String getUsername() {
        return username;
    }

    public String getPassword() {
        return password;
    }

    public String getServerName() {
        return serverName;
    }

    public int getPortNumber() {
        return portNumber;
    }

    public String getDatabaseName() {
        return databaseName;
    }
    
    public String getSecretKey() {
        return secretKey;
    }
}
