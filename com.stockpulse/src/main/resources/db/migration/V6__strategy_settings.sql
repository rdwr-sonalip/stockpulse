CREATE TABLE strategy_settings (
    id INTEGER PRIMARY KEY,
    pricing_strategy VARCHAR(32) NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT one_strategy_setting CHECK (id = 1)
);

INSERT INTO strategy_settings (id, pricing_strategy, updated_at, version)
VALUES (1, 'RULE_BASED', CURRENT_TIMESTAMP, 0);
