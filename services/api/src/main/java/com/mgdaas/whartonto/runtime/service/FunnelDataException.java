package com.mgdaas.whartonto.runtime.service;

public class FunnelDataException extends RuntimeException {
    private final String errorCode;
    private final long rowNumber;

    public FunnelDataException(String errorCode, String message, long rowNumber) {
        super(rowNumber > 0 ? message + " at row " + rowNumber : message);
        this.errorCode = errorCode;
        this.rowNumber = rowNumber;
    }

    public FunnelDataException(String errorCode, String message, long rowNumber, Throwable cause) {
        super(rowNumber > 0 ? message + " at row " + rowNumber : message, cause);
        this.errorCode = errorCode;
        this.rowNumber = rowNumber;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public long getRowNumber() {
        return rowNumber;
    }
}
