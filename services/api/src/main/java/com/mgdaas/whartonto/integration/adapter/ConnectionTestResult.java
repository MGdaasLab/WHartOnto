package com.mgdaas.whartonto.integration.adapter;

public class ConnectionTestResult {
    private boolean successful;
    private String message;

    public ConnectionTestResult() {
    }

    public ConnectionTestResult(boolean successful, String message) {
        this.successful = successful;
        this.message = message;
    }

    public boolean isSuccessful() { return successful; }
    public void setSuccessful(boolean successful) { this.successful = successful; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
}
