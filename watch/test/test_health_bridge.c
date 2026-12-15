// cc -std=c11 -Wall -Wextra -Werror -Iwatch/test -Iwatch watch/test/test_health_bridge.c -o /tmp/t && /tmp/t
// With a file name as argument, the bytes that were sent are written there for the Kotlin test.
#include "../health_bridge.c"
#include <assert.h>
#include <stdio.h>
#include <string.h>

static bool connected, create_fails, persist_fails;
static uint8_t sent[4096], stored[256];
static size_t sent_len, stored_len;
static int sessions;

DataLoggingSessionRef data_logging_create(uint32_t tag, DataLoggingItemType type, uint16_t length, bool resume) {
  assert(tag == 0x48425247 && type == DATA_LOGGING_BYTE_ARRAY && length == 24 && !resume);
  if (create_fails) return NULL;
  sessions++;
  return &sessions;
}
void data_logging_finish(DataLoggingSessionRef s) { assert(s); }
DataLoggingResult data_logging_log(DataLoggingSessionRef s, const void *data, uint32_t n) {
  assert(s && n > 0 && n <= 10);
  memcpy(sent + sent_len, data, n * 24);
  sent_len += n * 24;
  return DATA_LOGGING_SUCCESS;
}
bool persist_exists(const uint32_t key) { (void)key; return stored_len > 0; }
int persist_read_data(const uint32_t key, void *b, const size_t size) {
  (void)key; assert(size >= stored_len); memcpy(b, stored, stored_len); return (int)stored_len;
}
int persist_write_data(const uint32_t key, const void *d, const size_t size) {
  (void)key; if (persist_fails) return -1;
  assert(size <= 256); memcpy(stored, d, size); stored_len = size; return (int)size;
}
int persist_delete(const uint32_t key) { (void)key; stored_len = 0; return 0; }
bool connection_service_peek_pebble_app_connection(void) { return connected; }
uint16_t time_ms(time_t *t, uint16_t *ms) { (void)ms; *t = time(NULL); return 123; }

static void restart_app(void) { s_count = 0; s_persisted = false; s_ready = false; s_counter = 0; health_bridge_init(7); }

int main(int argc, char **argv) {
  assert(!health_bridge_add(HB_HYDRATION, 250));  // init is missing

  connected = true;
  restart_app();
  assert(health_bridge_add(HB_HYDRATION, 250) && sent_len == 24 && sessions == 1 && stored_len == 0);
  assert(health_bridge_subtract(HB_HYDRATION, 50) && sent_len == 48);

  connected = false;  // offline: kept across an app restart, sent on the next start
  assert(health_bridge_add(HB_HYDRATION, 300) && sent_len == 48 && stored_len == 24);
  restart_app();
  assert(s_count == 1 && health_bridge_add(HB_HYDRATION, 200) && stored_len == 48);
  connected = true;
  restart_app();
  assert(sent_len == 96 && sessions == 3 && stored_len == 0 && s_count == 0);
  size_t sample_len = sent_len;

  connected = false;  // 25 offline entries use two sessions, five stay in storage
  for (int i = 0; i < 25; i++) assert(health_bridge_add(HB_HYDRATION, 100 + i));
  assert(sessions == 5 && stored_len == 5 * 24);
  health_bridge_flush();
  assert(sessions == 5);

  create_fails = true;  // nowhere left to go: report it, keep the older entries
  for (int i = 0; i < 5; i++) assert(health_bridge_add(HB_HYDRATION, 1));
  assert(!health_bridge_add(HB_HYDRATION, 1) && stored_len == 240);
  create_fails = false;
  connected = true;
  health_bridge_flush();
  assert(sent_len == sample_len + 30 * 24 && stored_len == 0);

  connected = false; persist_fails = true;  // storage full: falls back to a session
  assert(health_bridge_add(HB_HYDRATION, 1) && s_count == 0);

  connected = true; persist_fails = false;  // a correction for an earlier time keeps that time
  assert(health_bridge_subtract_at(HB_HYDRATION, 50, 1800000000));
  const HbItem *last = (const HbItem *)(sent + sent_len - 24);
  assert(last->op_flags == HB_OP_SUB && last->end == 1800000000u && last->value == 50);

  for (size_t a = 0; a < sent_len; a += 24)
    for (size_t b = a + 24; b < sent_len; b += 24) assert(memcmp(sent + a, sent + b, 24) != 0);

  if (argc > 1) {
    FILE *f = fopen(argv[1], "wb");
    assert(f && fwrite(sent, 1, sample_len, f) == sample_len);
    fclose(f);
  }
  puts("watch library: ok");
  return 0;
}
