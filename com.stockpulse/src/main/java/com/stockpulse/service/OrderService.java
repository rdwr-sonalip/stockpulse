package com.stockpulse.service;

import com.stockpulse.api.ApiException;
import com.stockpulse.domain.inventory.InventorySnapshot;
import com.stockpulse.domain.order.OrderEvent;
import com.stockpulse.domain.product.Product;
import com.stockpulse.domain.product.ProductStatus;
import com.stockpulse.repository.InventorySnapshotRepository;
import com.stockpulse.repository.OrderEventRepository;
import com.stockpulse.repository.ProductRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class OrderService {
    private final ProductRepository products;
    private final OrderEventRepository orders;
    private final InventorySnapshotRepository snapshots;
    private final TransactionTemplate transactions;
    private final SignalDetector signalDetector;
    private final RecommendationEnqueuer enqueuer;

    public OrderService(ProductRepository products, OrderEventRepository orders,
                        InventorySnapshotRepository snapshots, TransactionTemplate transactions,
                        SignalDetector signalDetector, RecommendationEnqueuer enqueuer) {
        this.products = products;
        this.orders = orders;
        this.snapshots = snapshots;
        this.transactions = transactions;
        this.signalDetector = signalDetector;
        this.enqueuer = enqueuer;
    }

    public OrderEvent place(String productId, int quantity, String key) {
        return placeWithResult(productId, quantity, key).order();
    }

    public PlaceOrderResult placeWithResult(String productId, int quantity, String key) {
        if (quantity <= 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Quantity must be positive");
        }
        if (key != null && (key.isBlank() || key.length() > 128)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Idempotency-Key must contain 1 to 128 characters");
        }
        try {
            return transactions.execute(status -> placeInTransaction(productId, quantity, key));
        } catch (DataIntegrityViolationException exception) {
            if (key != null) {
                OrderEvent existing = orders.findByIdempotencyKey(key).orElse(null);
                if (existing != null) {
                    return new PlaceOrderResult(verifyReplay(existing, productId, quantity), false);
                }
            }
            throw exception;
        }
    }

    private PlaceOrderResult placeInTransaction(String productId, int quantity, String key) {
        if (key != null) {
            OrderEvent existing = orders.findByIdempotencyKey(key).orElse(null);
            if (existing != null) {
                return new PlaceOrderResult(verifyReplay(existing, productId, quantity), false);
            }
        }
        Product product = products.findForUpdate(productId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Product not found"));
        // A request for this product may have completed while this transaction waited for the lock.
        if (key != null) {
            OrderEvent existing = orders.findByIdempotencyKey(key).orElse(null);
            if (existing != null) {
                return new PlaceOrderResult(verifyReplay(existing, productId, quantity), false);
            }
        }
        if (product.getStatus() == ProductStatus.INACTIVE) {
            throw new ApiException(HttpStatus.CONFLICT, "Product is inactive");
        }
        if (quantity > product.getStockLevel()) {
            throw new ApiException(HttpStatus.CONFLICT, "Insufficient stock");
        }
        int before = product.getStockLevel();
        product.sell(quantity);
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        OrderEvent order = orders.saveAndFlush(new OrderEvent(productId, quantity, before, product.getStockLevel(), key, now));
        SignalDetector.Result signal = signalDetector.detect(product, now);
        String reasons = signal.reasons().stream().sorted().map(Enum::name).collect(Collectors.joining(","));
        order.setTriggerReasons(reasons);
        snapshots.save(new InventorySnapshot(order, now, signal.recentVelocity(), signal.baselineVelocity()));
        enqueuer.enqueueAutomatic(product, order.getId(), signal, now);
        return new PlaceOrderResult(order, true);
    }

    private OrderEvent verifyReplay(OrderEvent order, String productId, int quantity) {
        if (!order.getProductId().equals(productId) || order.getQuantity() != quantity) {
            throw new ApiException(HttpStatus.CONFLICT, "Idempotency key already used for a different order");
        }
        return order;
    }

    public record PlaceOrderResult(OrderEvent order, boolean created) {}
}
