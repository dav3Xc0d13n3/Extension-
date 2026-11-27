package com.example.data

import androidx.room.TypeConverter

class Converters {
    @TypeConverter
    fun fromTaskStatus(value: TaskStatus): String = value.name

    @TypeConverter
    fun toTaskStatus(value: String): TaskStatus =
        TaskStatus.entries.firstOrNull { it.name == value } ?: TaskStatus.FAILED

    @TypeConverter
    fun fromStepPhase(value: StepPhase): String = value.name

    @TypeConverter
    fun toStepPhase(value: String): StepPhase =
        StepPhase.entries.firstOrNull { it.name == value } ?: StepPhase.EXECUTE

    @TypeConverter
    fun fromStepStatus(value: StepStatus): String = value.name

    @TypeConverter
    fun toStepStatus(value: String): StepStatus =
        StepStatus.entries.firstOrNull { it.name == value } ?: StepStatus.PENDING
}
