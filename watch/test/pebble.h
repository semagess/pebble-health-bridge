// Minimal stand-in for the Pebble SDK, enough to run health_bridge.c on a computer.
#pragma once
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>
#include <time.h>
typedef void *DataLoggingSessionRef;
typedef enum { DATA_LOGGING_BYTE_ARRAY = 0 } DataLoggingItemType;
typedef enum { DATA_LOGGING_SUCCESS = 0, DATA_LOGGING_FULL = 2 } DataLoggingResult;
DataLoggingSessionRef data_logging_create(uint32_t tag, DataLoggingItemType type, uint16_t length, bool resume);
void data_logging_finish(DataLoggingSessionRef session);
DataLoggingResult data_logging_log(DataLoggingSessionRef session, const void *data, uint32_t num_items);
bool persist_exists(const uint32_t key);
int persist_read_data(const uint32_t key, void *buffer, const size_t size);
int persist_write_data(const uint32_t key, const void *data, const size_t size);
int persist_delete(const uint32_t key);
bool connection_service_peek_pebble_app_connection(void);
uint16_t time_ms(time_t *t_utc, uint16_t *out_ms);
