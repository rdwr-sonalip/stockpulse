package com.stockpulse.repository;

import com.stockpulse.domain.recommendation.RecommendationGuard;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface RecommendationGuardRepository extends JpaRepository<RecommendationGuard, RecommendationGuard.Key> {
    List<RecommendationGuard> findByJobId(String jobId);
}
