-- Slice 2: money an admin has recorded for a creator. Amounts are DECIMAL with the currency next to them.
-- reference is case-sensitive (utf8mb4_bin); (creator_id, reference) is the idempotency key for recording an earning.
CREATE TABLE earnings (
    id         BIGINT                                              NOT NULL AUTO_INCREMENT,
    creator_id BIGINT                                              NOT NULL,
    reference  VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    period     CHAR(7)                                             NOT NULL,
    amount     DECIMAL(19, 2)                                      NOT NULL,
    currency   CHAR(3)                                             NOT NULL,
    status     VARCHAR(16)                                         NOT NULL,
    note       VARCHAR(200)                                        NULL,
    created_by BIGINT                                              NOT NULL,
    created_at TIMESTAMP(6)                                        NOT NULL,
    updated_at TIMESTAMP(6)                                        NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_earnings_creator_reference UNIQUE (creator_id, reference),
    CONSTRAINT fk_earnings_creator FOREIGN KEY (creator_id) REFERENCES users (id),
    CONSTRAINT fk_earnings_created_by FOREIGN KEY (created_by) REFERENCES users (id),
    CONSTRAINT ck_earnings_amount_positive CHECK (amount > 0),
    INDEX ix_earnings_creator_period (creator_id, period)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;
