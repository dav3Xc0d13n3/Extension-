package com.example.data

import androidx.room.TypeConverter
import com.example.recovery.FailureType
import com.example.recovery.RecoveryStrategy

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

    @TypeConverter
    fun fromSessionStatus(value: SessionStatus): String = value.name

    @TypeConverter
    fun toSessionStatus(value: String): SessionStatus =
        SessionStatus.entries.firstOrNull { it.name == value } ?: SessionStatus.IDLE

    @TypeConverter
    fun fromSessionHealthState(value: SessionHealthState): String = value.name

    @TypeConverter
    fun toSessionHealthState(value: String): SessionHealthState =
        SessionHealthState.entries.firstOrNull { it.name == value } ?: SessionHealthState.UNKNOWN

    @TypeConverter
    fun fromFailureType(value: FailureType): String = value.name

    @TypeConverter
    fun toFailureType(value: String): FailureType =
        FailureType.entries.firstOrNull { it.name == value } ?: FailureType.API_ERROR

    @TypeConverter
    fun fromRecoveryStrategy(value: RecoveryStrategy): String = value.name

    @TypeConverter
    fun toRecoveryStrategy(value: String): RecoveryStrategy =
        RecoveryStrategy.entries.firstOrNull { it.name == value } ?: RecoveryStrategy.PAUSE_SAFELY
}
