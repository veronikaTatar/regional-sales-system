-- MAIN DOMAIN TABLES: physical-schema projection for ERwin reverse engineering.
-- Current application: MySQL 8.4. This is NOT a complete database installation script.
-- Excluded: auth_grants, refresh_secrets, statistics_imports,
-- oauth_identities, internal_data_imports and flyway_schema_history.
-- regional_statistics.statistics_import_id is omitted together with its external FK.
-- For compatibility with older ERwin MySQL parsers:
--   CHECK clauses, secondary INDEX clauses, engine/collation and fractional
--   datetime precision are omitted; BOOLEAN is represented as TINYINT(1).
--   Generated columns are ordinary columns ONLY in this diagram projection:
--   shipments.total_amount = ROUND(quantity * unit_price, 2);
--   plan_items.planned_amount = ROUND(planned_quantity * planned_unit_price, 2);
--   regional_plans.active_slot = CASE WHEN status = 'CANCELLED' THEN NULL ELSE 1 END.
-- Actual application constraints remain defined by the Flyway migrations.
-- Do not run this file against the application database.

-- User roles
CREATE TABLE roles (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  code VARCHAR(30) NOT NULL UNIQUE,
  name VARCHAR(100) NOT NULL
);

-- Employee accounts
CREATE TABLE app_users (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  role_id BIGINT NOT NULL,
  login VARCHAR(60) NOT NULL UNIQUE,
  email VARCHAR(254) NOT NULL UNIQUE,
  password_hash VARCHAR(255) NULL,
  full_name VARCHAR(150) NOT NULL,
  active TINYINT(1) NOT NULL DEFAULT 1,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  session_version BIGINT NOT NULL DEFAULT 0,
  CONSTRAINT fk_user_role FOREIGN KEY (role_id) REFERENCES roles(id) ON DELETE RESTRICT ON UPDATE CASCADE
);

-- Sales regions
CREATE TABLE regions (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  code VARCHAR(20) NOT NULL,
  name VARCHAR(100) NOT NULL,
  active TINYINT(1) NOT NULL DEFAULT 1,
  CONSTRAINT uk_region_code UNIQUE (code),
  CONSTRAINT uk_region_name UNIQUE (name)
);

-- Product catalogue
CREATE TABLE products (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  sku VARCHAR(50) NOT NULL,
  name VARCHAR(200) NOT NULL,
  category VARCHAR(100),
  unit VARCHAR(20) NOT NULL DEFAULT 'шт.',
  current_price DECIMAL(14,2) NOT NULL,
  active TINYINT(1) NOT NULL DEFAULT 1,
  description VARCHAR(500) NULL,
  price_as_of DATE NULL,
  CONSTRAINT uk_product_sku UNIQUE (sku)
);

-- Dated manager access to regions
CREATE TABLE region_assignments (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  region_id BIGINT NOT NULL,
  manager_id BIGINT NOT NULL,
  start_date DATE NOT NULL,
  end_date DATE,
  CONSTRAINT uk_assignment_start UNIQUE (region_id, manager_id, start_date),
  CONSTRAINT fk_assignment_region FOREIGN KEY (region_id) REFERENCES regions(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT fk_assignment_manager FOREIGN KEY (manager_id) REFERENCES app_users(id) ON DELETE RESTRICT ON UPDATE CASCADE
);

-- Actual shipment lines
CREATE TABLE shipments (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  product_id BIGINT NOT NULL,
  region_id BIGINT NOT NULL,
  recorded_by_user_id BIGINT NOT NULL,
  shipment_date DATE NOT NULL,
  quantity DECIMAL(14,3) NOT NULL,
  unit_price DECIMAL(14,2) NOT NULL,
  total_amount DECIMAL(18,2),
  reference_number VARCHAR(80),
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uk_shipment_reference UNIQUE (reference_number),
  CONSTRAINT fk_shipment_product FOREIGN KEY (product_id) REFERENCES products(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT fk_shipment_region FOREIGN KEY (region_id) REFERENCES regions(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT fk_shipment_user FOREIGN KEY (recorded_by_user_id) REFERENCES app_users(id) ON DELETE RESTRICT ON UPDATE CASCADE
);

-- Statistical indicator definitions
CREATE TABLE statistical_indicators (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  code VARCHAR(50) NOT NULL,
  name VARCHAR(200) NOT NULL,
  unit VARCHAR(40) NOT NULL,
  periodicity VARCHAR(10) NOT NULL,
  CONSTRAINT uk_indicator_code UNIQUE (code)
);

-- Indicator values by region and period
CREATE TABLE regional_statistics (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  region_id BIGINT NOT NULL,
  statistical_indicator_id BIGINT NOT NULL,
  period_start DATE NOT NULL,
  period_end DATE NOT NULL,
  indicator_value DECIMAL(20,4) NOT NULL,
  source_url TEXT,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uk_statistic_region_indicator_period UNIQUE (region_id, statistical_indicator_id, period_start, period_end),
  CONSTRAINT fk_statistic_region FOREIGN KEY (region_id) REFERENCES regions(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT fk_statistic_indicator FOREIGN KEY (statistical_indicator_id) REFERENCES statistical_indicators(id) ON DELETE RESTRICT ON UPDATE CASCADE
);

-- Published calculation and reproducible input/result snapshot
CREATE TABLE purchasing_power_calculations (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  region_id BIGINT NOT NULL,
  period_start DATE NOT NULL,
  period_end DATE NOT NULL,
  method_version VARCHAR(40) NOT NULL,
  index_value DECIMAL(18,6) NOT NULL,
  calculated_by_user_id BIGINT NOT NULL,
  calculated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  notes TEXT,
  input_snapshot TEXT NULL,
  CONSTRAINT fk_calculation_region FOREIGN KEY (region_id) REFERENCES regions(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT fk_calculation_user FOREIGN KEY (calculated_by_user_id) REFERENCES app_users(id) ON DELETE RESTRICT ON UPDATE CASCADE
);

-- Analyst conclusions linked to calculations
CREATE TABLE analytical_recommendations (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  region_id BIGINT NOT NULL,
  purchasing_power_calculation_id BIGINT,
  author_user_id BIGINT NOT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  recommendation_text TEXT NOT NULL,
  CONSTRAINT fk_recommendation_region FOREIGN KEY (region_id) REFERENCES regions(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT fk_recommendation_calculation FOREIGN KEY (purchasing_power_calculation_id) REFERENCES purchasing_power_calculations(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT fk_recommendation_author FOREIGN KEY (author_user_id) REFERENCES app_users(id) ON DELETE RESTRICT ON UPDATE CASCADE
);

-- Planning assignment, lifecycle and approval
CREATE TABLE regional_plans (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  region_id BIGINT NOT NULL,
  period_start DATE NOT NULL,
  period_end DATE NOT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
  budget_limit DECIMAL(18,2),
  target_revenue DECIMAL(18,2),
  purchasing_power_calculation_id BIGINT,
  created_by_user_id BIGINT NOT NULL,
  approved_by_user_id BIGINT,
  approved_at DATETIME,
  review_comment TEXT,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  version BIGINT NOT NULL DEFAULT 0,
  assigned_manager_id BIGINT NULL,
  sent_to_manager_at DATETIME NULL,
  planning_comment TEXT NULL,
  max_discount_percent DECIMAL(5,2) NULL,
  updated_at DATETIME NULL,
  analytical_recommendation_id BIGINT NULL,
  validation_note MEDIUMTEXT NULL,
  active_slot TINYINT,
  sales_submitted_at DATETIME NULL,
  sales_shipment_count BIGINT NULL,
  sales_revenue DECIMAL(38,2) NULL,
  planning_check TEXT NULL,
  CONSTRAINT fk_plan_region FOREIGN KEY (region_id) REFERENCES regions(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT fk_plan_calculation FOREIGN KEY (purchasing_power_calculation_id) REFERENCES purchasing_power_calculations(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT fk_plan_creator FOREIGN KEY (created_by_user_id) REFERENCES app_users(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT fk_plan_approver FOREIGN KEY (approved_by_user_id) REFERENCES app_users(id) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT fk_plan_manager FOREIGN KEY (assigned_manager_id) REFERENCES app_users(id) ON DELETE RESTRICT,
  CONSTRAINT uk_plan_recommendation UNIQUE (analytical_recommendation_id),
  CONSTRAINT fk_plan_recommendation FOREIGN KEY (analytical_recommendation_id) REFERENCES analytical_recommendations(id) ON DELETE RESTRICT,
  CONSTRAINT uk_active_plan_region_period UNIQUE (region_id, period_start, period_end, active_slot)
);

-- Planned product quantities and prices
CREATE TABLE plan_items (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  regional_plan_id BIGINT NOT NULL,
  product_id BIGINT NOT NULL,
  planned_quantity DECIMAL(14,3) NOT NULL,
  planned_unit_price DECIMAL(14,2) NOT NULL,
  planned_amount DECIMAL(18,2),
  CONSTRAINT uk_plan_product UNIQUE (regional_plan_id, product_id),
  CONSTRAINT fk_plan_item_plan FOREIGN KEY (regional_plan_id) REFERENCES regional_plans(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT fk_plan_item_product FOREIGN KEY (product_id) REFERENCES products(id) ON DELETE RESTRICT ON UPDATE CASCADE
);

-- Product prices with validity periods
CREATE TABLE product_price_history (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  product_id BIGINT NOT NULL,
  valid_from DATE NOT NULL,
  valid_to DATE NOT NULL,
  unit_price DECIMAL(14,2) NOT NULL,
  vat_rate DECIMAL(5,2),
  price_with_vat DECIMAL(14,2),
  retail_price DECIMAL(14,2),
  price_list_code VARCHAR(50),
  CONSTRAINT uk_price_history_product_start UNIQUE (product_id, valid_from),
  CONSTRAINT fk_price_history_product FOREIGN KEY (product_id) REFERENCES products(id) ON DELETE RESTRICT
);

-- Dated product unit costs
CREATE TABLE product_costs (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  product_id BIGINT NOT NULL,
  unit_cost DECIMAL(14,2) NOT NULL,
  valid_from DATE NOT NULL,
  CONSTRAINT uk_product_cost_date UNIQUE (product_id, valid_from),
  CONSTRAINT fk_cost_product FOREIGN KEY (product_id) REFERENCES products(id)
);

-- Warehouse stock and reserve snapshots
CREATE TABLE stock_balances (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  product_id BIGINT NOT NULL,
  snapshot_date DATE NOT NULL,
  warehouse VARCHAR(100) NOT NULL,
  quantity DECIMAL(14,3) NOT NULL,
  reserved_quantity DECIMAL(14,3) NOT NULL,
  CONSTRAINT uk_stock_snapshot UNIQUE (snapshot_date, warehouse, product_id),
  CONSTRAINT fk_stock_product FOREIGN KEY (product_id) REFERENCES products(id)
);

