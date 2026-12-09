package com.stockpulse.api;

import com.stockpulse.api.dto.OrderRequest;
import com.stockpulse.domain.order.OrderEvent;
import com.stockpulse.domain.product.Product;
import com.stockpulse.domain.product.ProductCategory;
import com.stockpulse.domain.product.ProductStatus;
import com.stockpulse.repository.ProductRepository;
import com.stockpulse.repository.RecommendationJobRepository;
import com.stockpulse.service.OrderService;
import com.stockpulse.service.RecommendationRequestService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/products")
public class ProductController {
    private final ProductRepository products;
    private final OrderService orders;
    private final RecommendationJobRepository jobs;
    private final RecommendationRequestService recommendations;

    public ProductController(ProductRepository products, OrderService orders, RecommendationJobRepository jobs,
                             RecommendationRequestService recommendations) {
        this.products = products;
        this.orders = orders;
        this.jobs = jobs;
        this.recommendations = recommendations;
    }

    @GetMapping
    public List<ProductResponse> list() {
        return products.findAll(Sort.by("id")).stream().map(ProductResponse::from).toList();
    }

    @GetMapping("/{id}")
    public ProductResponse get(@PathVariable("id") @NotBlank @Size(max = 32) String id) {
        return products.findById(id).map(ProductResponse::from)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Product not found"));
    }

    @PostMapping("/{id}/orders")
    public ResponseEntity<OrderResponse> order(
            @PathVariable("id") @NotBlank @Size(max = 32) String id,
            @Valid @RequestBody OrderRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false)
            @Size(max = 128) @Pattern(regexp = "(?s).*\\S.*", message = "Idempotency-Key must not be blank") String key) {
        OrderService.PlaceOrderResult result = orders.placeWithResult(id, request.quantity(), key);
        OrderEvent event = result.order();
        String jobId = jobs.findByOrderId(event.getId()).map(job -> job.getId()).orElse(null);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(OrderResponse.from(event, jobId));
    }

    @PostMapping("/{id}/recommendations")
    public ResponseEntity<ManualJobResponse> requestRecommendation(
            @PathVariable("id") @NotBlank @Size(max = 32) String id) {
        var job = recommendations.requestManual(id);
        return ResponseEntity.accepted().body(new ManualJobResponse(job.getId(), job.getStatus(), job.getSource()));
    }

    public record ManualJobResponse(String jobId, String status, String source) {}
    public record OrderResponse(String orderId, String productId, int quantity, int stockBefore, int stockAfter,
                                List<String> triggerReasons, String recommendationJobId, boolean activeWorkSuppressed) {
        static OrderResponse from(OrderEvent event, String jobId) {
            List<String> reasons = event.getTriggerReasons().isEmpty()
                    ? List.of() : List.of(event.getTriggerReasons().split(","));
            return new OrderResponse(event.getId(), event.getProductId(), event.getQuantity(),
                    event.getStockBefore(), event.getStockAfter(), reasons, jobId, !reasons.isEmpty() && jobId == null);
        }
    }
    public record ProductResponse(String id, String sku, String name, ProductCategory category,
                                  BigDecimal currentPrice, String currency, int stockLevel,
                                  int reorderThreshold, BigDecimal seedBaselineVelocity, ProductStatus status) {
        static ProductResponse from(Product product) {
            return new ProductResponse(product.getId(), product.getSku(), product.getName(), product.getCategory(),
                    product.getCurrentPrice(), product.getCurrency(), product.getStockLevel(),
                    product.getReorderThreshold(), product.getSeedBaselineVelocity(), product.getStatus());
        }
    }
}
