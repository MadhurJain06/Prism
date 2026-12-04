package com.prism.quote.api;

import com.prism.persistence.rule.ActiveRuleSetSnapshotLoader;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class QuoteApiExceptionHandler {
    @ExceptionHandler({IllegalArgumentException.class, HttpMessageNotReadableException.class, ArithmeticException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> badRequest(Exception exception) {
        String message = exception instanceof HttpMessageNotReadableException ? "request body is invalid"
                : exception instanceof ArithmeticException ? "cart monetary arithmetic overflow" : exception.getMessage();
        return Map.of("error", "INVALID_REQUEST", "message", message == null ? "invalid request" : message);
    }

    @ExceptionHandler(QuoteService.QuoteNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public Map<String, String> notFound() { return Map.of("error", "QUOTE_NOT_FOUND", "message", "Quote does not exist"); }

    @ExceptionHandler(ActiveRuleSetSnapshotLoader.NoActiveRuleSetException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public Map<String, String> noActiveRuleSet(Exception exception) {
        return Map.of("error", "NO_ACTIVE_RULE_SET", "message", exception.getMessage());
    }

    @ExceptionHandler(QuoteService.PricingRequestException.class)
    @ResponseStatus(HttpStatus.UNPROCESSABLE_ENTITY)
    public Map<String, String> pricingFailure(QuoteService.PricingRequestException exception) {
        return Map.of("error", exception.code(), "message", "Pricing could not be completed exactly");
    }
}
