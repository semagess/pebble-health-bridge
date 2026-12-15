// Pebble Health Bridge, watch side. Wire format: docs/PROTOCOL.md
// SPDX-License-Identifier: MIT
#include "health_bridge.h"

#define HB_TAG        0x48425247  // "HBRG"
#define HB_VERSION    1
#define HB_OP_ADD     0
#define HB_OP_SUB     1
#define HB_FLAG_AUTO  0x10
#define HB_MAX_ITEMS  10          // 240 bytes: fits one persist value and the data logging buffer

typedef struct __attribute__((__packed__)) {
  uint8_t  version;
  uint8_t  op_flags;
  uint16_t type;
  uint32_t end;
  uint32_t duration_s;
  int32_t  value;
  int32_t  value2;
  uint16_t nonce;    // nonce + counter make every item unique, so the phone can drop repeats
  uint16_t counter;
} HbItem;

_Static_assert(sizeof(HbItem) == 24, "HbItem must be 24 bytes");

static HbItem   s_items[HB_MAX_ITEMS];
static int      s_count;
static bool     s_persisted;  // storage holds entries that are still waiting
static bool     s_ready;
static uint32_t s_persist_key;
static uint16_t s_nonce;
static uint16_t s_counter;

// Hands all waiting items to the watch firmware, which stores them until the phone has them.
// data_logging_finish() makes the firmware send right away if the phone is connected.
static bool hand_over(void) {
  if (s_count == 0) return true;
  DataLoggingSessionRef session =
      data_logging_create(HB_TAG, DATA_LOGGING_BYTE_ARRAY, sizeof(HbItem), false);
  if (!session) return false;  // all sessions of the watch are in use
  DataLoggingResult result = data_logging_log(session, s_items, s_count);
  data_logging_finish(session);
  if (result != DATA_LOGGING_SUCCESS) return false;
  s_count = 0;
  if (s_persisted) {
    persist_delete(s_persist_key);
    s_persisted = false;
  }
  return true;
}

// The watch has only 20 logging sessions for all apps. Without a phone, entries are therefore
// collected here and handed over ten at a time.
static bool log_item(uint8_t op, const HealthBridgeEntry *e) {
  if (!s_ready) return false;
  if (s_count == HB_MAX_ITEMS && !hand_over()) return false;

  s_items[s_count++] = (HbItem){
    .version    = HB_VERSION,
    .op_flags   = op | (e->automatic ? HB_FLAG_AUTO : 0),
    .type       = e->type,
    .end        = (uint32_t)(e->end ? e->end : time(NULL)),
    .duration_s = e->duration_s,
    .value      = e->value,
    .value2     = e->value2,
    .nonce      = s_nonce,
    .counter    = s_counter++,
  };
  health_bridge_flush();
  if (s_count == 0) return true;

  int bytes = s_count * (int)sizeof(HbItem);
  if (persist_write_data(s_persist_key, s_items, bytes) == bytes) {
    s_persisted = true;
    return true;
  }
  return hand_over();  // storage full: use a logging session after all
}

void health_bridge_init(uint32_t persist_key) {
  time_t now;
  uint16_t ms = time_ms(&now, NULL);
  s_nonce       = (uint16_t)((uint32_t)now * 1000u + ms);
  s_persist_key = persist_key;
  s_ready       = true;
  if (persist_exists(persist_key)) {
    int bytes = persist_read_data(persist_key, s_items, sizeof(s_items));
    s_count     = bytes > 0 ? bytes / (int)sizeof(HbItem) : 0;
    s_persisted = true;
  }
  health_bridge_flush();
}

void health_bridge_flush(void) {
  if (s_count > 0 && connection_service_peek_pebble_app_connection()) hand_over();
}

bool health_bridge_log(const HealthBridgeEntry *entry) {
  return log_item(HB_OP_ADD, entry);
}

bool health_bridge_add(HealthBridgeType type, int32_t value) {
  return log_item(HB_OP_ADD, &(HealthBridgeEntry){ .type = type, .value = value });
}

bool health_bridge_subtract(HealthBridgeType type, int32_t value) {
  return health_bridge_subtract_at(type, value, 0);
}

bool health_bridge_subtract_at(HealthBridgeType type, int32_t value, time_t end) {
  return log_item(HB_OP_SUB, &(HealthBridgeEntry){ .type = type, .value = value, .end = end });
}
