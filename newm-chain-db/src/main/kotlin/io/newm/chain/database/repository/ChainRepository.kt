package io.newm.chain.database.repository

import io.newm.chain.database.entity.ChainBlock
import io.newm.chain.database.entity.MonitoredAddressChain
import io.newm.chain.util.model.ChainPoint
import io.newm.chain.util.model.ChainTip

interface ChainRepository {
    fun getFindIntersectPairs(): List<ChainPoint>

    fun getPointAfterSlot(slot: Long): ChainPoint?

    fun getTip(): ChainPoint?

    fun getTipInfo(): ChainTip?

    fun getVrfByPoolId(poolId: String): String?

    fun getPaymentAddressByStakeAddress(stakeAddress: String): String?

    fun insertAll(blocks: List<ChainBlock>)

    fun insert(block: ChainBlock): Long

    fun rollback(blockNumber: Long): Int

    fun rollbackMonitoredAddressChain(
        address: String,
        blockNumber: Long
    ): Int

    fun pruneMonitoredAddressChainHistory(
        address: String,
        currentBlockNumber: Long
    ): Int

    fun getFindIntersectPairsAddressChain(address: String): List<ChainPoint>

    fun insertMonitoredAddressChain(monitoredAddressChain: MonitoredAddressChain): Long

    fun markTipMonitoredAddressChain(address: String): Long
}
