-- Shared business database or 3309 only. Apply before upgrading mall-user.
CREATE TABLE IF NOT EXISTS t_message_receipt (
  event_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  routing_key VARCHAR(64) NOT NULL,
  received_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (event_id, routing_key),
  INDEX idx_receipt_time (received_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
