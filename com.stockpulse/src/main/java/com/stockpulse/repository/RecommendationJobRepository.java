package com.stockpulse.repository;

import com.stockpulse.domain.recommendation.RecommendationJob;
import java.util.Optional;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import java.time.Instant;

public interface RecommendationJobRepository extends JpaRepository<RecommendationJob, String> {
    Optional<RecommendationJob> findByOrderId(String orderId);
    List<RecommendationJob> findByStatusOrderByCreatedAtDesc(String status);
    List<RecommendationJob> findByStatusOrderByCreatedAtAsc(String status, Pageable pageable);
    List<RecommendationJob> findByStatusAndLeaseUntilLessThanEqualOrderByCreatedAtAsc(String status, Instant now, Pageable pageable);
    List<RecommendationJob> findByStatusAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(String status, Instant now, Pageable pageable);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select j from RecommendationJob j where j.id = :id")
    Optional<RecommendationJob> findForUpdate(@Param("id") String id);
}
