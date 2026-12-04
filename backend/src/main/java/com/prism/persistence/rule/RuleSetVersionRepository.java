package com.prism.persistence.rule;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface RuleSetVersionRepository extends JpaRepository<RuleSetVersionEntity, UUID> {
    @Query("select coalesce(max(version.sequence), 0) from RuleSetVersionEntity version")
    long maximumSequence();
}
