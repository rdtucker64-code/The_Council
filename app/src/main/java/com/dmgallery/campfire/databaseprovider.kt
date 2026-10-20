package com.dmgallery.campfire

import android.content.Context
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver

object DatabaseProvider {
    @Volatile
    private var instance: ChatDatabase? = null

    fun get(context: Context): ChatDatabase {
        return instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                ChatDatabase::class.java,
                "campfire.db"
            )
                .setDriver(AndroidSQLiteDriver())
                .addMigrations(MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11)
                .build()
                .also { instance = it }
        }
    }
}
