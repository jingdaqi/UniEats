CREATE TABLE IF NOT EXISTS menu_shop (
    id BIGINT PRIMARY KEY,
    shop_name VARCHAR(100) NOT NULL,
    shop_open BOOLEAN NOT NULL DEFAULT TRUE,
    catalog_version BIGINT NOT NULL DEFAULT 1
);
CREATE TABLE IF NOT EXISTS menu_category (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    shop_id BIGINT NOT NULL,
    category_name VARCHAR(80) NOT NULL,
    sort_order INT NOT NULL,
    enabled BOOLEAN NOT NULL,
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    FOREIGN KEY (shop_id) REFERENCES menu_shop(id),
    INDEX ix_category_shop (shop_id, deleted, sort_order)
);
CREATE TABLE IF NOT EXISTS menu_item (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    shop_id BIGINT NOT NULL,
    category_id BIGINT NOT NULL,
    item_kind VARCHAR(8) NOT NULL,
    item_name VARCHAR(100) NOT NULL,
    description VARCHAR(400) NOT NULL,
    image_url VARCHAR(1000) NOT NULL,
    price_cents BIGINT NOT NULL,
    stock_qty INT NOT NULL,
    on_sale BOOLEAN NOT NULL,
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    flavors_json TEXT NOT NULL,
    FOREIGN KEY (shop_id) REFERENCES menu_shop(id),
    FOREIGN KEY (category_id) REFERENCES menu_category(id),
    INDEX ix_menu_shop (shop_id, deleted, category_id),
    CHECK (price_cents >= 0),
    CHECK (stock_qty >= 0)
);
CREATE TABLE IF NOT EXISTS menu_component (
    combo_id BIGINT NOT NULL,
    item_id BIGINT NOT NULL,
    quantity INT NOT NULL,
    PRIMARY KEY (combo_id, item_id),
    FOREIGN KEY (combo_id) REFERENCES menu_item(id),
    FOREIGN KEY (item_id) REFERENCES menu_item(id),
    CHECK (quantity > 0)
);
CREATE TABLE IF NOT EXISTS menu_reservation (
    reservation_id VARCHAR(80) PRIMARY KEY,
    reservation_state VARCHAR(12) NOT NULL,
    shop_id BIGINT,
    request_hash VARCHAR(64),
    receipt_json MEDIUMTEXT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE IF NOT EXISTS menu_movement (
    reservation_id VARCHAR(80) NOT NULL,
    item_id BIGINT NOT NULL,
    quantity INT NOT NULL,
    PRIMARY KEY (reservation_id, item_id),
    FOREIGN KEY (reservation_id) REFERENCES menu_reservation(reservation_id),
    FOREIGN KEY (item_id) REFERENCES menu_item(id)
);
CREATE TABLE IF NOT EXISTS menu_seed (seed_id INT PRIMARY KEY);
