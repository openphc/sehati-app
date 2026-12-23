package org.openphc.demo.sehati.domain;

/** A booking Sehati will not take: 400 (bad date) or 409 (no booking for this notice, or already booked). */
public class BookingRejectedException extends RuntimeException {

    private final int status;

    public BookingRejectedException(int status, String message) {
        super(message);
        this.status = status;
    }

    public int status() {
        return status;
    }
}
