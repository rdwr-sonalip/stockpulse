package com.stockpulse.repository;

import com.stockpulse.domain.recommendation.ReorderSuggestion;
import com.stockpulse.domain.recommendation.SuggestionStatus;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ReorderSuggestionRepository extends JpaRepository<ReorderSuggestion, String> {
    List<ReorderSuggestion> findByStatusOrderByCreatedAtDesc(SuggestionStatus status);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from ReorderSuggestion s where s.id = :id")
    Optional<ReorderSuggestion> findForUpdate(@Param("id") String id);
    Optional<ReorderSuggestion> findByJobId(String jobId);
    @Query("select s.productId from ReorderSuggestion s where s.id = :id")
    Optional<String> findProductId(@Param("id") String id);
}
