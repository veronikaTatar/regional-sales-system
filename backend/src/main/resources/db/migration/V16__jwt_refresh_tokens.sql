CREATE TABLE auth_grants (
 id VARCHAR(36) NOT NULL PRIMARY KEY,
 user_id BIGINT NOT NULL,
 account_version BIGINT NOT NULL,
 expires_at DATETIME(6) NOT NULL,
 revoked BOOLEAN NOT NULL DEFAULT FALSE,
 CONSTRAINT fk_auth_grant_user FOREIGN KEY (user_id) REFERENCES app_users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
CREATE TABLE refresh_secrets (
 token_hash VARCHAR(64) NOT NULL PRIMARY KEY,
 grant_id VARCHAR(36) NOT NULL,
 used BOOLEAN NOT NULL DEFAULT FALSE,
 CONSTRAINT fk_refresh_grant FOREIGN KEY (grant_id) REFERENCES auth_grants(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
