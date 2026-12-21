package com.capstone.smartwaste.config;

import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

import jakarta.validation.ConstraintViolationException;

/** Returns safe, actionable API errors instead of Spring's default error payload. */
@RestControllerAdvice
public class ApiExceptionHandler {
  private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

  @ExceptionHandler(MethodArgumentNotValidException.class)
  public ResponseEntity<ApiError> invalidRequest(MethodArgumentNotValidException exception) {
    FieldError error = exception.getBindingResult().getFieldError();
    String message = error == null || error.getDefaultMessage() == null
        ? "Please check the required report details and try again."
        : error.getDefaultMessage();
    return response(HttpStatus.BAD_REQUEST, message);
  }

  @ExceptionHandler({HttpMessageNotReadableException.class, ConstraintViolationException.class})
  public ResponseEntity<ApiError> malformedRequest(Exception exception) {
    return response(HttpStatus.BAD_REQUEST, "Please provide valid report details and try again.");
  }

  @ExceptionHandler(ResponseStatusException.class)
  public ResponseEntity<ApiError> statusError(ResponseStatusException exception) {
    HttpStatus status = HttpStatus.valueOf(exception.getStatusCode().value());
    String message = exception.getReason() == null ? "Your request could not be completed." : exception.getReason();
    return response(status, message);
  }

  @ExceptionHandler(Exception.class)
  public ResponseEntity<ApiError> unexpected(Exception exception) {
    log.error("Unhandled API request failure", exception);
    return response(HttpStatus.INTERNAL_SERVER_ERROR, "We could not process your request. Please try again later.");
  }

  private ResponseEntity<ApiError> response(HttpStatus status, String message) {
    return ResponseEntity.status(status).body(new ApiError(Instant.now(), status.value(), message));
  }

  public record ApiError(Instant timestamp, int status, String message) { }
}
