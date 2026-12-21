package com.mgdaas.whartonto.runtime.search;

public class ObjectSearchException extends RuntimeException {
    public ObjectSearchException(String message) {
        super(message);
    }

    public ObjectSearchException(String message, Throwable cause) {
        super(message, cause);
    }
}
