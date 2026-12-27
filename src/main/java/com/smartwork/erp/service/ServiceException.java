package com.smartwork.erp.service;

public final class ServiceException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    private final int statusCode;

    public ServiceException(int statusCode, String message) {
        super(message);
        this.statusCode = statusCode;
    }

    public int statusCode() {
        return statusCode;
    }
}
