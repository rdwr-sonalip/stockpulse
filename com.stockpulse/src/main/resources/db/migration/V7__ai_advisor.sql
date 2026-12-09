ALTER TABLE recommendation_jobs ADD COLUMN claim_token VARCHAR(36);
ALTER TABLE recommendation_jobs ADD COLUMN lease_until TIMESTAMP WITH TIME ZONE;
ALTER TABLE recommendation_jobs ADD COLUMN attempts INTEGER DEFAULT 0 NOT NULL;
ALTER TABLE pricing_suggestions ADD COLUMN confidence DECIMAL(4, 3);
ALTER TABLE reorder_suggestions ADD COLUMN confidence DECIMAL(4, 3);

CREATE INDEX idx_recommendation_jobs_lease ON recommendation_jobs(status, lease_until);
