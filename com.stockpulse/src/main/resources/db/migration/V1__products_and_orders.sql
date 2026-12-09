CREATE TABLE products (
    id VARCHAR(32) PRIMARY KEY,
    sku VARCHAR(64) NOT NULL UNIQUE,
    name VARCHAR(255) NOT NULL,
    category VARCHAR(32) NOT NULL,
    current_price DECIMAL(12, 2) NOT NULL CHECK (current_price > 0),
    currency VARCHAR(3) NOT NULL,
    stock_level INTEGER NOT NULL CHECK (stock_level >= 0),
    reorder_threshold INTEGER NOT NULL CHECK (reorder_threshold >= 0),
    seed_baseline_velocity DECIMAL(10, 2) NOT NULL CHECK (seed_baseline_velocity >= 0),
    status VARCHAR(32) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0
);

CREATE TABLE order_events (
    id VARCHAR(36) PRIMARY KEY,
    product_id VARCHAR(32) NOT NULL REFERENCES products(id),
    quantity INTEGER NOT NULL CHECK (quantity > 0),
    stock_before INTEGER NOT NULL,
    stock_after INTEGER NOT NULL,
    idempotency_key VARCHAR(128) UNIQUE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_orders_product_created ON order_events(product_id, created_at);

CREATE TABLE inventory_snapshots (
    id VARCHAR(36) PRIMARY KEY,
    product_id VARCHAR(32) NOT NULL REFERENCES products(id),
    order_id VARCHAR(36) NOT NULL UNIQUE REFERENCES order_events(id),
    stock_before INTEGER NOT NULL,
    stock_after INTEGER NOT NULL,
    quantity_sold INTEGER NOT NULL,
    recorded_at TIMESTAMP WITH TIME ZONE NOT NULL
);
