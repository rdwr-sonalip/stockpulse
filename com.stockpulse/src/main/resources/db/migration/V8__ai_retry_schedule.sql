ALTER TABLE recommendation_jobs ADD COLUMN next_attempt_at TIMESTAMP WITH TIME ZONE;
CREATE INDEX idx_recommendation_jobs_retry ON recommendation_jobs(status, next_attempt_at);
