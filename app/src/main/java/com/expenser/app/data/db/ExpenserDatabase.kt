package com.expenser.app.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.expenser.app.data.db.dao.CategoryDao
import com.expenser.app.data.db.dao.LoanDao
import com.expenser.app.data.db.dao.TransactionDao
import com.expenser.app.data.db.dao.UserDao
import com.expenser.app.data.db.entity.CategoryEntity
import com.expenser.app.data.db.entity.LoanEntryEntity
import com.expenser.app.data.db.entity.LoanPersonEntity
import com.expenser.app.data.db.entity.TransactionEntity
import com.expenser.app.data.db.entity.UserEntity

/** Any schema change needs a version bump and a migration in [MIGRATIONS], or existing installs crash on open. */
@Database(
    entities = [
        UserEntity::class,
        CategoryEntity::class,
        TransactionEntity::class,
        LoanPersonEntity::class,
        LoanEntryEntity::class,
    ],
    version = 3,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class ExpenserDatabase : RoomDatabase() {
    abstract fun userDao(): UserDao
    abstract fun categoryDao(): CategoryDao
    abstract fun transactionDao(): TransactionDao
    abstract fun loanDao(): LoanDao

    companion object {
        // v1.0.0 databases still have this index; fresh v2.0.0 ones don't, hence IF EXISTS.
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP INDEX IF EXISTS `index_categories_name`")
            }
        }

        // Borrowed & lent: people plus their entries. SQL copied from schemas/.../3.json.
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `loan_people` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `nameKey` TEXT NOT NULL, " +
                        "`direction` TEXT NOT NULL, `userId` TEXT NOT NULL, PRIMARY KEY(`id`))",
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_loan_people_nameKey_userId` ON `loan_people` (`nameKey`, `userId`)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `loan_entries` (`id` TEXT NOT NULL, `personId` TEXT NOT NULL, " +
                        "`direction` TEXT NOT NULL, `amountMinor` INTEGER NOT NULL, `date` TEXT NOT NULL, `note` TEXT, " +
                        "`createdAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`id`), FOREIGN KEY(`personId`) REFERENCES `loan_people`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE )",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_loan_entries_personId` ON `loan_entries` (`personId`)")
            }
        }

        val MIGRATIONS: List<Migration> = listOf(MIGRATION_1_2, MIGRATION_2_3)
    }
}
