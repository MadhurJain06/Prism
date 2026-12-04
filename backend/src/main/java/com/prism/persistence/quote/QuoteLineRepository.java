package com.prism.persistence.quote;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface QuoteLineRepository extends JpaRepository<QuoteLineEntity, UUID> { }
