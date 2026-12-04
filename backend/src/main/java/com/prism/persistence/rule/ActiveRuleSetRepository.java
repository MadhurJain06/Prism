package com.prism.persistence.rule;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import jakarta.persistence.LockModeType;

public interface ActiveRuleSetRepository extends JpaRepository<ActiveRuleSetEntity, Boolean> {
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = "version")
    @Query("select active from ActiveRuleSetEntity active where active.singleton = true")
    java.util.Optional<ActiveRuleSetEntity> findSingletonWithVersion();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select active from ActiveRuleSetEntity active where active.singleton = true")
    Optional<ActiveRuleSetEntity> lockSingleton();
}
