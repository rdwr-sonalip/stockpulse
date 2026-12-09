CREATE TABLE pricing_suggestions (
    id VARCHAR(36) PRIMARY KEY,
    job_id VARCHAR(36) NOT NULL UNIQUE REFERENCES recommendation_jobs(id),
    product_id VARCHAR(32) NOT NULL REFERENCES products(id),
    price_at_generation DECIMAL(12, 2) NOT NULL,
    recommended_price DECIMAL(12, 2) NOT NULL CHECK (recommended_price > 0),
    reasoning VARCHAR(1000) NOT NULL,
    status VARCHAR(16) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    reviewed_at TIMESTAMP WITH TIME ZONE,
    review_note VARCHAR(500)
);

CREATE TABLE reorder_suggestions (
    id VARCHAR(36) PRIMARY KEY,
    job_id VARCHAR(36) NOT NULL UNIQUE REFERENCES recommendation_jobs(id),
    product_id VARCHAR(32) NOT NULL REFERENCES products(id),
    stock_at_generation INTEGER NOT NULL,
    recommended_quantity INTEGER NOT NULL CHECK (recommended_quantity >= 0),
    reasoning VARCHAR(1000) NOT NULL,
    status VARCHAR(16) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    reviewed_at TIMESTAMP WITH TIME ZONE,
    review_note VARCHAR(500)
);

CREATE INDEX idx_pricing_status ON pricing_suggestions(status, created_at);
CREATE INDEX idx_reorder_status ON reorder_suggestions(status, created_at);
ALTER TABLE recommendation_jobs ADD COLUMN last_error VARCHAR(500);
