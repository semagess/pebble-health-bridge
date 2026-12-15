package io.github.semagess.healthbridge.ui

import io.github.semagess.healthbridge.R
import io.github.semagess.healthbridge.core.Entry
import io.github.semagess.healthbridge.core.HealthType
import java.text.NumberFormat

fun HealthType.label(): Int = when (this) {
    HealthType.HYDRATION -> R.string.type_hydration
    HealthType.CAFFEINE -> R.string.type_caffeine
    HealthType.ENERGY_INTAKE -> R.string.type_energy_intake
    HealthType.WEIGHT -> R.string.type_weight
    HealthType.HEIGHT -> R.string.type_height
    HealthType.BODY_FAT -> R.string.type_body_fat
    HealthType.BODY_TEMPERATURE -> R.string.type_body_temperature
    HealthType.BLOOD_GLUCOSE -> R.string.type_blood_glucose
    HealthType.BLOOD_PRESSURE -> R.string.type_blood_pressure
    HealthType.HEART_RATE -> R.string.type_heart_rate
    HealthType.RESTING_HEART_RATE -> R.string.type_resting_heart_rate
    HealthType.HRV_RMSSD -> R.string.type_hrv
    HealthType.OXYGEN_SATURATION -> R.string.type_oxygen
    HealthType.RESPIRATORY_RATE -> R.string.type_respiratory_rate
    HealthType.VO2_MAX -> R.string.type_vo2_max
    HealthType.STEPS -> R.string.type_steps
    HealthType.DISTANCE -> R.string.type_distance
    HealthType.FLOORS -> R.string.type_floors
    HealthType.ELEVATION_GAINED -> R.string.type_elevation
    HealthType.ACTIVE_CALORIES -> R.string.type_active_calories
    HealthType.TOTAL_CALORIES -> R.string.type_total_calories
    HealthType.WHEELCHAIR_PUSHES -> R.string.type_wheelchair
    HealthType.SLEEP -> R.string.type_sleep
    HealthType.EXERCISE -> R.string.type_exercise
}

fun HealthType.format(entry: Entry): String {
    val number = NumberFormat.getInstance().apply { maximumFractionDigits = 2 }
    val whole = number.format(entry.value1)
    val hundredths = number.format(entry.value1 / 100.0)
    return when (this) {
        HealthType.HYDRATION -> "$whole ml"
        HealthType.CAFFEINE -> "$whole mg"
        HealthType.WEIGHT -> "${number.format(entry.value1 / 1000.0)} kg"
        HealthType.HEIGHT -> "${number.format(entry.value1 / 10.0)} cm"
        HealthType.BODY_FAT, HealthType.OXYGEN_SATURATION -> "$hundredths %"
        HealthType.BODY_TEMPERATURE -> "$hundredths °C"
        HealthType.BLOOD_GLUCOSE -> "$hundredths mmol/l"
        HealthType.BLOOD_PRESSURE -> "$whole/${entry.value2} mmHg"
        HealthType.HEART_RATE, HealthType.RESTING_HEART_RATE -> "$whole bpm"
        HealthType.HRV_RMSSD -> "$hundredths ms"
        HealthType.RESPIRATORY_RATE -> "$hundredths/min"
        HealthType.VO2_MAX -> "$hundredths ml/(kg·min)"
        HealthType.DISTANCE, HealthType.ELEVATION_GAINED -> "$whole m"
        HealthType.ENERGY_INTAKE, HealthType.ACTIVE_CALORIES, HealthType.TOTAL_CALORIES -> "$whole kcal"
        HealthType.STEPS, HealthType.FLOORS, HealthType.WHEELCHAIR_PUSHES -> whole
        HealthType.SLEEP, HealthType.EXERCISE -> "${entry.durationSec / 60} min"
    }
}
