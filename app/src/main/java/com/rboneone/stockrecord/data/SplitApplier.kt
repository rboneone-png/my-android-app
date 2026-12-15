package com.rboneone.stockrecord.data

import androidx.room.withTransaction
import com.rboneone.stockrecord.domain.SplitMath

/** 到了恢復交易日自動做股票分割調整（整批在同一個交易裡，要嘛全部完成、要嘛都不動） */
object SplitApplier {
    /** 執行所有已到期、還沒執行的分割，回傳執行了幾筆 */
    suspend fun applyDue(db: AppDatabase, today: Long): Int {
        val due = db.stockSplitDao().getAll().filter { SplitMath.isDue(it, today) }.sortedBy { it.resumeDate }
        for (split in due) adjust(db, split, forward = true)
        return due.size
    }

    /** 還原一筆已執行的分割（把股數與價格調回去），並刪除這筆分割紀錄 */
    suspend fun undo(db: AppDatabase, split: StockSplit) {
        if (split.applied) adjust(db, split, forward = false)
        db.stockSplitDao().delete(split)
    }

    /**
     * 重新執行一筆「已執行」的分割：資料明明標示已執行，買賣卻還是分割前的股數與價格時使用（例如還原備份之後）。
     * 先把狀態改回未執行，再調整一次。資料若本來就是分割後的，會被重複調整，所以要由使用者確認。
     */
    suspend fun reapply(db: AppDatabase, split: StockSplit) {
        db.withTransaction {
            val current = db.stockSplitDao().get(split.id) ?: return@withTransaction
            db.stockSplitDao().upsert(current.copy(applied = false))
        }
        adjust(db, split.copy(applied = false), forward = true, includePledges = false)
    }

    /** [includePledges] = false：不動質押股數（重新執行時質押另外逐筆判斷，避免重複調整） */
    private suspend fun adjust(db: AppDatabase, split: StockSplit, forward: Boolean, includePledges: Boolean = true) {
        db.withTransaction {
            // 在交易裡再確認一次狀態：同時有兩處（畫面與背景）檢查到期時，不會調整兩次
            val current = db.stockSplitDao().get(split.id) ?: return@withTransaction
            if (current.applied == forward) return@withTransaction
            val before = db.tradeDao().getAll()
            val dividendDates = db.dividendDao().getAll().associate { it.id to it.date }
            // 指定賣出批次的股數：賣出與買進（或配股）都在恢復交易日之前才要跟著換算
            val tradeInfo = before.associateBy { it.id }
            db.sellLotDao().getAll().forEach { l ->
                val sell = tradeInfo[l.sellId] ?: return@forEach
                if (sell.market != split.market || sell.symbol != split.symbol || sell.date >= split.resumeDate) return@forEach
                val buyDate = if (l.buyId > 0) tradeInfo[l.buyId]?.date else dividendDates[-l.buyId]
                if (buyDate == null || buyDate >= split.resumeDate) return@forEach
                val v = if (forward) l.shares * split.ratio else l.shares / split.ratio
                db.sellLotDao().updateShares(l.id, Math.round(v * 1_000_000) / 1_000_000.0)
            }
            before.forEach { t ->
                val n = SplitMath.adjustTrade(t, split, forward)
                if (n != t) db.tradeDao().upsert(n)
            }
            db.dividendDao().getAll().forEach { d ->
                val n = SplitMath.adjustDividend(d, split, forward)
                if (n != d) db.dividendDao().upsert(n)
            }
            if (includePledges) db.pledgeDao().getAll().forEach { p ->
                val n = SplitMath.adjustPledge(p, split, forward)
                if (n != p) db.pledgeDao().upsert(n)
            }
            db.alertDao().getAll().forEach { a ->
                val n = SplitMath.adjustAlert(a, split, forward)
                if (n != a) db.alertDao().upsert(n)
            }
            db.stockSplitDao().upsert(split.copy(applied = forward))
        }
    }
}
