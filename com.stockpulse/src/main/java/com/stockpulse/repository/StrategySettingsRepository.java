package com.stockpulse.repository;

import com.stockpulse.domain.recommendation.StrategySettings;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface StrategySettingsRepository extends JpaRepository<StrategySettings, Integer> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from StrategySettings s where s.id = 1")
    Optional<StrategySettings> findForUpdate();
}
