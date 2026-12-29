package org.openphc.demo.sehati.web;

import org.openphc.demo.sehati.domain.BookingRejectedException;
import org.openphc.demo.sehati.domain.NotFoundException;
import org.openphc.demo.sehati.raqeem.RaqeemClient.RaqeemUnavailableException;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.sql.SQLException;

/** RFC 9457 problem+json for every API error (bean validation errors come from the base class as 400). */
@RestControllerAdvice(basePackages = "org.openphc.demo.sehati.web")
public class ProblemHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler(NotFoundException.class)
    ProblemDetail notFound(NotFoundException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler(BookingRejectedException.class)
    ProblemDetail bookingRejected(BookingRejectedException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.valueOf(e.status()), e.getMessage());
    }

    /** Raqeem could not give Sehati what the page needs (the facility list). */
    @ExceptionHandler(RaqeemUnavailableException.class)
    ProblemDetail raqeemUnavailable(RaqeemUnavailableException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "Your PHC's system cannot be reached right now. Please try again in a moment");
    }

    /** 409 only when a unique key lost a race (for example one browser subscribing twice at once); any other violation is a bug. */
    @ExceptionHandler(DataIntegrityViolationException.class)
    ProblemDetail dataIntegrity(DataIntegrityViolationException e) {
        if (NestedExceptionUtils.getMostSpecificCause(e) instanceof SQLException sql && UNIQUE_VIOLATION.equals(sql.getSQLState())) {
            return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "The record already exists");
        }
        logger.error("Data integrity violation", e);
        return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, "The change could not be saved");
    }

    /** PostgreSQL SQLSTATE unique_violation */
    private static final String UNIQUE_VIOLATION = "23505";
}
