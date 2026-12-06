-- Slice 1: one row per Firebase account that has called the API.
-- role is recomputed from ADMIN_FIREBASE_UIDS on every authenticated request; this column is a record of the last value.
CREATE TABLE users (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    firebase_uid VARCHAR(128) NOT NULL,
    email        VARCHAR(320) NULL,
    role         VARCHAR(16)  NOT NULL,
    created_at   TIMESTAMP(6) NOT NULL,
    updated_at   TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_users_firebase_uid UNIQUE (firebase_uid)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;
