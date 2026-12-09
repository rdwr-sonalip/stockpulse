package com.stockpulse.repository;

import com.stockpulse.domain.recommendation.PricingSuggestion;
import com.stockpulse.domain.recommendation.SuggestionStatus;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PricingSuggestionRepository extends JpaRepository<PricingSuggestion, String> {
    List<PricingSuggestion> findByStatusOrderByCreatedAtDesc(SuggestionStatus status);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from PricingSuggestion s where s.id = :id")
    Optional<PricingSuggestion> findForUpdate(@Param("id") String id);
    Optional<PricingSuggestion> findByJobId(String jobId);
    @Query("select s.productId from PricingSuggestion s where s.id = :id")
    Optional<String> findProductId(@Param("id") String id);
}
