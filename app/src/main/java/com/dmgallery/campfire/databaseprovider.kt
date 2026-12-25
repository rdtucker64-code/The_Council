package com.dmgallery.campfire

import android.content.Context
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import com.dmgallery.campfire.estimator.MIGRATION_17_18
import com.dmgallery.campfire.estimator.MIGRATION_18_19
import com.dmgallery.campfire.estimator.MIGRATION_19_20
import com.dmgallery.campfire.estimator.MIGRATION_21_22
import com.dmgallery.campfire.estimator.MIGRATION_22_23
import com.dmgallery.campfire.nudge.MIGRATION_26_27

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
                .addMigrations(
                    MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9,
                    MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13,
                    MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16, MIGRATION_16_17,
                    MIGRATION_17_18, MIGRATION_18_19, MIGRATION_19_20, MIGRATION_20_21,
                    MIGRATION_21_22, MIGRATION_22_23, MIGRATION_23_24, MIGRATION_24_25, MIGRATION_25_26,
                    MIGRATION_26_27, MIGRATION_27_28, MIGRATION_28_29, MIGRATION_29_30, MIGRATION_30_31,
                    MIGRATION_31_32, MIGRATION_32_33, MIGRATION_33_34, MIGRATION_34_35
                )
                .fallbackToDestructiveMigrationOnDowngrade(true)
                .fallbackToDestructiveMigration(true)
                .build()
                .also { instance = it }
        }
    }
}
