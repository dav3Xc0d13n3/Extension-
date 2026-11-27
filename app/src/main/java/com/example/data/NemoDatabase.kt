package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [
        AgentTask::class,
        TaskStep::class,
        TaskCheckpoint::class,
        TaskEvent::class
    ],
    version = 1,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class NemoDatabase : RoomDatabase() {
    abstract fun taskDao(): AgentTaskDao
    abstract fun stepDao(): TaskStepDao
    abstract fun checkpointDao(): TaskCheckpointDao
    abstract fun eventDao(): TaskEventDao

    companion object {
        fun build(context: Context): NemoDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                NemoDatabase::class.java,
                "nemo_ai.db"
            ).fallbackToDestructiveMigration().build()
        }
    }
}
