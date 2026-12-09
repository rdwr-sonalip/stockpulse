package com.stockpulse.repository;

import com.stockpulse.domain.order.OrderEvent;
import java.util.Optional;
import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OrderEventRepository extends JpaRepository<OrderEvent, String> {
    Optional<OrderEvent> findByIdempotencyKey(String idempotencyKey);

    @Query("select coalesce(sum(o.quantity), 0) from OrderEvent o where o.productId = :productId and o.createdAt >= :start and o.createdAt < :end")
    long unitsSold(@Param("productId") String productId, @Param("start") Instant start, @Param("end") Instant end);
}
