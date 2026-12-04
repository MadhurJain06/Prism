package com.prism.quote.api;

import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/quotes")
public class QuoteController {
    private final QuoteService quotes;
    public QuoteController(QuoteService quotes) { this.quotes = quotes; }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public QuoteResponse create(@RequestBody CreateQuoteRequest request) { return quotes.create(request); }

    @GetMapping("/{id}")
    public QuoteResponse get(@PathVariable UUID id) { return quotes.get(id); }
}
