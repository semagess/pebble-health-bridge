// Pebble Health Bridge, watch side. Copy health_bridge.h and health_bridge.c into src/c/.
// https://github.com/semagess/pebble-health-bridge
// SPDX-License-Identifier: MIT
#pragma once
#include <pebble.h>

// Values are integers. The unit is part of the type.
typedef enum {
  HB_HYDRATION          = 1,   // ml
  HB_CAFFEINE           = 2,   // mg
  HB_ENERGY_INTAKE      = 3,   // kcal
  HB_WEIGHT             = 10,  // g
  HB_HEIGHT             = 11,  // mm
  HB_BODY_FAT           = 12,  // 0.01 %
  HB_BODY_TEMPERATURE   = 13,  // 0.01 degrees Celsius
  HB_BLOOD_GLUCOSE      = 14,  // 0.01 mmol/l
  HB_BLOOD_PRESSURE     = 15,  // value = systolic mmHg, value2 = diastolic mmHg
  HB_HEART_RATE         = 20,  // bpm
  HB_RESTING_HEART_RATE = 21,  // bpm
  HB_HRV_RMSSD          = 22,  // 0.01 ms
  HB_OXYGEN_SATURATION  = 23,  // 0.01 %
  HB_RESPIRATORY_RATE   = 24,  // 0.01 breaths per minute
  HB_VO2_MAX            = 25,  // 0.01 ml/(kg*min)
  HB_STEPS              = 30,  // count
  HB_DISTANCE           = 31,  // m
  HB_FLOORS             = 32,  // count
  HB_ELEVATION_GAINED   = 33,  // m
  HB_ACTIVE_CALORIES    = 34,  // kcal
  HB_TOTAL_CALORIES     = 35,  // kcal
  HB_WHEELCHAIR_PUSHES  = 36,  // count
  HB_SLEEP              = 40,  // value = 0, set duration_s
  HB_EXERCISE           = 41,  // value = Health Connect EXERCISE_TYPE_*, set duration_s
} HealthBridgeType;

typedef struct {
  HealthBridgeType type;
  int32_t  value;
  int32_t  value2;      // only for HB_BLOOD_PRESSURE
  time_t   end;         // 0 = now
  uint32_t duration_s;  // 0 = a single moment
  bool     automatic;   // true = measured by a sensor, false = entered by the user
} HealthBridgeEntry;

// Call once in init(). persist_key must be a key that your app does not use: entries made
// without a phone connection are kept there. Also sends what is still waiting.
void health_bridge_init(uint32_t persist_key);

// Log a value now. Returns false only if the entry could not be kept anywhere.
bool health_bridge_add(HealthBridgeType type, int32_t value);

// Take an amount back, for example after a wrong button press. Reduces the newest entries of the
// same day. For amounts and counts only (1-3 and 30-36).
bool health_bridge_subtract(HealthBridgeType type, int32_t value);

// The same for an earlier time, which decides the day that is corrected.
bool health_bridge_subtract_at(HealthBridgeType type, int32_t value, time_t end);

// Log a value with its own time, duration or second value.
bool health_bridge_log(const HealthBridgeEntry *entry);

// Send waiting entries if the phone is connected. Optional, init and every new entry do it too.
void health_bridge_flush(void);
