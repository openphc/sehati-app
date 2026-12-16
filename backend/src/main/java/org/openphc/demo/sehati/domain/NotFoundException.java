package org.openphc.demo.sehati.domain;

/** 404 problem+json: no such record for the signed-in patient. */
public class NotFoundException extends RuntimeException {
    public NotFoundException(String message) {
        super(message);
    }
}
