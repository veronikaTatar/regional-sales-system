CREATE TABLE product_costs (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    product_id BIGINT NOT NULL,
    unit_cost DECIMAL(14,2) NOT NULL,
    valid_from DATE NOT NULL,
    CONSTRAINT uk_product_cost_date UNIQUE (product_id, valid_from),
    CONSTRAINT fk_cost_product FOREIGN KEY (product_id) REFERENCES products(id),
    CONSTRAINT ck_unit_cost CHECK (unit_cost > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
CREATE TABLE stock_balances (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    product_id BIGINT NOT NULL,
    snapshot_date DATE NOT NULL,
    warehouse VARCHAR(100) NOT NULL,
    quantity DECIMAL(14,3) NOT NULL,
    reserved_quantity DECIMAL(14,3) NOT NULL,
    CONSTRAINT uk_stock_snapshot UNIQUE (snapshot_date, warehouse, product_id),
    CONSTRAINT fk_stock_product FOREIGN KEY (product_id) REFERENCES products(id),
    CONSTRAINT ck_stock_quantities CHECK (quantity >= 0 AND reserved_quantity >= 0 AND reserved_quantity <= quantity)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
CREATE TABLE internal_data_imports (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    kind VARCHAR(10) NOT NULL,
    filename VARCHAR(255) NOT NULL,
    imported_at DATETIME(6) NOT NULL,
    imported_by_user_id BIGINT NOT NULL,
    row_count INT NOT NULL,
    snapshot_date DATE NULL,
    CONSTRAINT fk_internal_import_user FOREIGN KEY (imported_by_user_id) REFERENCES app_users(id),
    CONSTRAINT ck_internal_import_kind CHECK (kind IN ('COSTS', 'STOCKS')),
    CONSTRAINT ck_internal_import_rows CHECK (row_count > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
