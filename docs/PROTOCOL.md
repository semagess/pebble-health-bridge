# Protocol, version 1

Only needed if you cannot use `watch/health_bridge.c`.

## Item

Every entry is 24 bytes, little endian.

| Offset | Type | Field | Meaning |
|---|---|---|---|
| 0 | uint8 | version | 1 |
| 1 | uint8 | op and flags | low 4 bits: 0 = add, 1 = subtract. `0x10` = measured automatically |
| 2 | uint16 | type | code from `HealthBridgeType` in `watch/health_bridge.h` |
| 4 | uint32 | end | Unix time in seconds, UTC |
| 8 | uint32 | duration | seconds before `end`, 0 = a single moment |
| 12 | int32 | value | unit depends on the type |
| 16 | int32 | value2 | diastolic pressure, otherwise 0 |
| 20 | uint16 | nonce | different for every start of the watchapp |
| 22 | uint16 | counter | goes up by one for every item |

The bridge recognises repeats by the content of the item together with the watchapp and the watch. Two separate entries must therefore differ in at least one byte, which nonce and counter ensure.

## Transport

**Data logging (recommended).** Session tag `0x48425247` ("HBRG"), type `DATA_LOGGING_BYTE_ARRAY`, item length 24. The watch stores the data until the phone has it. Call `data_logging_finish()` to have it sent at once. Otherwise the firmware waits up to 15 minutes while the app stays open.

**AppMessage.** Key `1212305991` (`0x48425247`, the same number as the tag), value: a byte array with one or more items. Works only while the watchapp is open and the phone is connected.

In both cases `package.json` has to name the bridge as `companionApp`, see the [README](../README.md).

## Rules

- `subtract` works for amounts and counts (types 1 to 3 and 30 to 36). It reduces the newest entries of the same watchapp, type and local day. What is left over is dropped.
- A time in the future is set to the time of arrival. More than 24 hours ahead is rejected.
- Items that are not valid are shown in the app with the reason. They do not stop the rest of the batch.
- Type codes and units never change. New types get new codes.
