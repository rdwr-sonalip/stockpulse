package com.stockpulse.service;

import com.stockpulse.api.ApiException;
import com.stockpulse.domain.product.Product;
import com.stockpulse.domain.product.ProductStatus;
import com.stockpulse.domain.recommendation.RecommendationJob;
import com.stockpulse.repository.ProductRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RecommendationRequestService {
    private final ProductRepository products;
    private final RecommendationEnqueuer enqueuer;

    public RecommendationRequestService(ProductRepository products, RecommendationEnqueuer enqueuer) {
        this.products = products;
        this.enqueuer = enqueuer;
    }

    @Transactional
    public RecommendationJob requestManual(String productId) {
        Product product = products.findForUpdate(productId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Product not found"));
        if (product.getStatus() == ProductStatus.INACTIVE) {
            throw new ApiException(HttpStatus.CONFLICT, "Product is inactive");
        }
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        return enqueuer.enqueueManual(product, now);
    }
}
