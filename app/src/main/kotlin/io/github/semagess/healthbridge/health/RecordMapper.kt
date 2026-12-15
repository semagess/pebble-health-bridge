package io.github.semagess.healthbridge.health

import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.BloodGlucoseRecord
import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.BodyTemperatureRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ElevationGainedRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.FloorsClimbedRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.HeightRecord
import androidx.health.connect.client.records.HydrationRecord
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RespiratoryRateRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.Vo2MaxRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.WheelchairPushesRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.BloodGlucose
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Length
import androidx.health.connect.client.units.Mass
import androidx.health.connect.client.units.Percentage
import androidx.health.connect.client.units.Pressure
import androidx.health.connect.client.units.Temperature
import androidx.health.connect.client.units.Volume
import io.github.semagess.healthbridge.core.Entry
import io.github.semagess.healthbridge.core.HealthType
import java.time.Instant
import java.time.ZoneId
import kotlin.reflect.KClass

object RecordMapper {
    fun recordClass(type: HealthType): KClass<out Record> = when (type) {
        HealthType.HYDRATION -> HydrationRecord::class
        HealthType.CAFFEINE, HealthType.ENERGY_INTAKE -> NutritionRecord::class
        HealthType.WEIGHT -> WeightRecord::class
        HealthType.HEIGHT -> HeightRecord::class
        HealthType.BODY_FAT -> BodyFatRecord::class
        HealthType.BODY_TEMPERATURE -> BodyTemperatureRecord::class
        HealthType.BLOOD_GLUCOSE -> BloodGlucoseRecord::class
        HealthType.BLOOD_PRESSURE -> BloodPressureRecord::class
        HealthType.HEART_RATE -> HeartRateRecord::class
        HealthType.RESTING_HEART_RATE -> RestingHeartRateRecord::class
        HealthType.HRV_RMSSD -> HeartRateVariabilityRmssdRecord::class
        HealthType.OXYGEN_SATURATION -> OxygenSaturationRecord::class
        HealthType.RESPIRATORY_RATE -> RespiratoryRateRecord::class
        HealthType.VO2_MAX -> Vo2MaxRecord::class
        HealthType.STEPS -> StepsRecord::class
        HealthType.DISTANCE -> DistanceRecord::class
        HealthType.FLOORS -> FloorsClimbedRecord::class
        HealthType.ELEVATION_GAINED -> ElevationGainedRecord::class
        HealthType.ACTIVE_CALORIES -> ActiveCaloriesBurnedRecord::class
        HealthType.TOTAL_CALORIES -> TotalCaloriesBurnedRecord::class
        HealthType.WHEELCHAIR_PUSHES -> WheelchairPushesRecord::class
        HealthType.SLEEP -> SleepSessionRecord::class
        HealthType.EXERCISE -> ExerciseSessionRecord::class
    }

    /** Throws IllegalArgumentException if Health Connect does not accept the values. */
    fun toRecord(entry: Entry, zone: ZoneId = ZoneId.systemDefault()): Record {
        val type = requireNotNull(HealthType.fromCode(entry.typeCode)) { "unknown type ${entry.typeCode}" }
        val end = Instant.ofEpochSecond(entry.endSec)
        val start = end.minusSeconds(entry.durationSec.coerceAtLeast(1))
        val startOffset = zone.rules.getOffset(start)
        val endOffset = zone.rules.getOffset(end)
        val watch = Device(type = Device.TYPE_WATCH, manufacturer = "Pebble")
        val meta = if (entry.automatic) {
            Metadata.autoRecorded(device = watch, clientRecordId = entry.id, clientRecordVersion = entry.version)
        } else {
            Metadata.manualEntry(clientRecordId = entry.id, clientRecordVersion = entry.version, device = watch)
        }
        val count = entry.value1.toLong()
        val whole = entry.value1.toDouble()
        val hundredths = entry.value1 / 100.0

        return when (type) {
            HealthType.HYDRATION ->
                HydrationRecord(start, startOffset, end, endOffset, Volume.milliliters(whole), meta)
            HealthType.CAFFEINE ->
                NutritionRecord(
                    startTime = start, startZoneOffset = startOffset, endTime = end, endZoneOffset = endOffset,
                    metadata = meta, caffeine = Mass.milligrams(whole),
                )
            HealthType.ENERGY_INTAKE ->
                NutritionRecord(
                    startTime = start, startZoneOffset = startOffset, endTime = end, endZoneOffset = endOffset,
                    metadata = meta, energy = Energy.kilocalories(whole),
                )
            HealthType.WEIGHT -> WeightRecord(end, endOffset, Mass.grams(whole), meta)
            HealthType.HEIGHT -> HeightRecord(end, endOffset, Length.meters(whole / 1000), meta)
            HealthType.BODY_FAT -> BodyFatRecord(end, endOffset, Percentage(hundredths), meta)
            HealthType.BODY_TEMPERATURE ->
                BodyTemperatureRecord(
                    time = end, zoneOffset = endOffset, metadata = meta, temperature = Temperature.celsius(hundredths),
                )
            HealthType.BLOOD_GLUCOSE ->
                BloodGlucoseRecord(
                    time = end, zoneOffset = endOffset, metadata = meta,
                    level = BloodGlucose.millimolesPerLiter(hundredths),
                )
            HealthType.BLOOD_PRESSURE ->
                BloodPressureRecord(
                    time = end, zoneOffset = endOffset, metadata = meta,
                    systolic = Pressure.millimetersOfMercury(whole),
                    diastolic = Pressure.millimetersOfMercury(entry.value2.toDouble()),
                )
            HealthType.HEART_RATE ->
                HeartRateRecord(
                    start, startOffset, end, endOffset, listOf(HeartRateRecord.Sample(start, count)), meta,
                )
            HealthType.RESTING_HEART_RATE -> RestingHeartRateRecord(end, endOffset, count, meta)
            HealthType.HRV_RMSSD -> HeartRateVariabilityRmssdRecord(end, endOffset, hundredths, meta)
            HealthType.OXYGEN_SATURATION -> OxygenSaturationRecord(end, endOffset, Percentage(hundredths), meta)
            HealthType.RESPIRATORY_RATE -> RespiratoryRateRecord(end, endOffset, hundredths, meta)
            HealthType.VO2_MAX ->
                Vo2MaxRecord(
                    time = end, zoneOffset = endOffset, metadata = meta, vo2MillilitersPerMinuteKilogram = hundredths,
                )
            HealthType.STEPS -> StepsRecord(start, startOffset, end, endOffset, count, meta)
            HealthType.DISTANCE -> DistanceRecord(start, startOffset, end, endOffset, Length.meters(whole), meta)
            HealthType.FLOORS -> FloorsClimbedRecord(start, startOffset, end, endOffset, whole, meta)
            HealthType.ELEVATION_GAINED ->
                ElevationGainedRecord(start, startOffset, end, endOffset, Length.meters(whole), meta)
            HealthType.ACTIVE_CALORIES ->
                ActiveCaloriesBurnedRecord(start, startOffset, end, endOffset, Energy.kilocalories(whole), meta)
            HealthType.TOTAL_CALORIES ->
                TotalCaloriesBurnedRecord(start, startOffset, end, endOffset, Energy.kilocalories(whole), meta)
            HealthType.WHEELCHAIR_PUSHES -> WheelchairPushesRecord(start, startOffset, end, endOffset, count, meta)
            HealthType.SLEEP ->
                SleepSessionRecord(
                    startTime = start, startZoneOffset = startOffset, endTime = end, endZoneOffset = endOffset,
                    metadata = meta,
                )
            HealthType.EXERCISE ->
                ExerciseSessionRecord(
                    startTime = start, startZoneOffset = startOffset, endTime = end, endZoneOffset = endOffset,
                    metadata = meta, exerciseType = entry.value1,
                )
        }
    }
}
