package com.rboneone.stockrecord.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/**
 * 指定賣出批次：一筆賣出（[sellId]）賣掉的是哪一筆買進（[buyId]）的幾股（[shares]）。
 * [buyId] 為負數代表「配股」（股利紀錄的編號取負值）。
 * 一筆賣出可以對應多筆買進；沒有對應紀錄的賣出（舊版本留下的）用先進先出暫代。
 */
@Entity(tableName = "sell_lots")
data class SellLot(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sellId: Long,
    val buyId: Long,
    val shares: Double,
)

@Dao
interface SellLotDao {
    @Query("SELECT * FROM sell_lots")
    fun observeAll(): Flow<List<SellLot>>

    @Query("SELECT * FROM sell_lots")
    suspend fun getAll(): List<SellLot>

    @Query("DELETE FROM sell_lots WHERE sellId = :sellId")
    suspend fun deleteForSell(sellId: Long)

    @Query("DELETE FROM sell_lots WHERE buyId = :buyId")
    suspend fun deleteForBuy(buyId: Long)

    @Query("DELETE FROM sell_lots")
    suspend fun deleteAll()

    @Insert
    suspend fun insertAll(lots: List<SellLot>)

    @Query("UPDATE sell_lots SET shares = :shares WHERE id = :id")
    suspend fun updateShares(id: Long, shares: Double)

    /** 這筆賣出重新指定批次：先刪掉舊的再寫入新的 */
    @Transaction
    suspend fun replaceForSell(sellId: Long, lots: List<SellLot>) {
        deleteForSell(sellId)
        if (lots.isNotEmpty()) insertAll(lots)
    }
}
