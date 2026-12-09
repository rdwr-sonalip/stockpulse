ALTER TABLE products ADD COLUMN velocity_observed_since TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP NOT NULL;
ALTER TABLE order_events ADD COLUMN trigger_reasons VARCHAR(64) DEFAULT '' NOT NULL;
ALTER TABLE inventory_snapshots ADD COLUMN recent_velocity DECIMAL(12, 4) DEFAULT 0 NOT NULL;
ALTER TABLE inventory_snapshots ADD COLUMN baseline_velocity DECIMAL(12, 4) DEFAULT 0 NOT NULL;

CREATE TABLE recommendation_jobs (
    id VARCHAR(36) PRIMARY KEY,
    product_id VARCHAR(32) NOT NULL REFERENCES products(id),
    order_id VARCHAR(36) NOT NULL UNIQUE REFERENCES order_events(id),
    source VARCHAR(16) NOT NULL,
    trigger_reasons VARCHAR(64) NOT NULL,
    strategy VARCHAR(32) NOT NULL,
    status VARCHAR(32) NOT NULL,
    product_name VARCHAR(255) NOT NULL,
    sku VARCHAR(64) NOT NULL,
    category VARCHAR(32) NOT NULL,
    price_at_trigger DECIMAL(12, 2) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    stock_at_trigger INTEGER NOT NULL,
    threshold_at_trigger INTEGER NOT NULL,
    recent_velocity DECIMAL(12, 4) NOT NULL,
    baseline_velocity DECIMAL(12, 4) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_recommendation_jobs_status_created ON recommendation_jobs(status, created_at);

CREATE TABLE recommendation_guards (
    product_id VARCHAR(32) NOT NULL REFERENCES products(id),
    suggestion_type VARCHAR(16) NOT NULL,
    job_id VARCHAR(36) NOT NULL REFERENCES recommendation_jobs(id),
    PRIMARY KEY (product_id, suggestion_type)
);
