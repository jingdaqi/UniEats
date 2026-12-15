CREATE TABLE IF NOT EXISTS cart_owner (user_id BIGINT PRIMARY KEY);
CREATE TABLE IF NOT EXISTS cart_line (
  user_id BIGINT NOT NULL, item_id BIGINT NOT NULL, flavor VARCHAR(160) NOT NULL,
  shop_id BIGINT NOT NULL, item_name VARCHAR(200) NOT NULL, price_cents BIGINT NOT NULL,
  quantity INT NOT NULL, PRIMARY KEY(user_id,item_id,flavor)
);
CREATE TABLE IF NOT EXISTS food_order (
  id VARCHAR(40) PRIMARY KEY, user_id BIGINT NOT NULL, shop_id BIGINT NOT NULL,
  request_id VARCHAR(80) NOT NULL, address_id BIGINT NOT NULL,
  recipient VARCHAR(100) NOT NULL, phone VARCHAR(50) NOT NULL, delivery_address VARCHAR(500) NOT NULL,
  note VARCHAR(300) NOT NULL, total_cents BIGINT NOT NULL, status VARCHAR(32) NOT NULL,
  reason VARCHAR(300) NOT NULL DEFAULT '', created_ms BIGINT NOT NULL, updated_ms BIGINT NOT NULL,
  payment_method VARCHAR(24) NOT NULL DEFAULT '', payment_reference VARCHAR(100),
  reminder_ms BIGINT NOT NULL DEFAULT 0, next_reserve_ms BIGINT NOT NULL DEFAULT 0,
  refund_status VARCHAR(16) NOT NULL DEFAULT 'NONE', UNIQUE(payment_reference),
  UNIQUE(user_id,request_id),
  INDEX ix_user_history(user_id,created_ms,id), INDEX ix_shop_history(shop_id,created_ms,id),
  INDEX ix_order_timer(status,updated_ms)
);
CREATE TABLE IF NOT EXISTS order_item (
  order_id VARCHAR(40) NOT NULL, item_id BIGINT NOT NULL, flavor VARCHAR(160) NOT NULL,
  item_name VARCHAR(200) NOT NULL, price_cents BIGINT NOT NULL, quantity INT NOT NULL,
  PRIMARY KEY(order_id,item_id,flavor), FOREIGN KEY(order_id) REFERENCES food_order(id)
);
CREATE TABLE IF NOT EXISTS order_outbox (
  seq BIGINT AUTO_INCREMENT PRIMARY KEY, event_id VARCHAR(40) NOT NULL UNIQUE, order_id VARCHAR(40) NOT NULL, kind VARCHAR(32) NOT NULL,
  payload TEXT NOT NULL, attempts INT NOT NULL DEFAULT 0, available_ms BIGINT NOT NULL,
  INDEX ix_outbox_due(available_ms,event_id)
);
CREATE TABLE IF NOT EXISTS order_delivery (
  order_id VARCHAR(40) PRIMARY KEY, merchandise_cents BIGINT NOT NULL,
  packaging_cents BIGINT NOT NULL, delivery_cents BIGINT NOT NULL,
  utensils INT NOT NULL, slot_ms BIGINT NOT NULL, FOREIGN KEY(order_id) REFERENCES food_order(id)
);
