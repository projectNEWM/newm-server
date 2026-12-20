package io.newm.chain.util.client

import io.newm.chain.util.model.CardanoNetworkEra
import io.newm.chain.util.model.ChainPoint
import io.newm.chain.util.model.ChainSyncEvent
import io.newm.chain.util.model.ChainTip
import io.newm.chain.util.model.EraSummary
import io.newm.chain.util.model.ProtocolParams
import io.newm.chain.util.model.ShelleyGenesisConfig
import io.newm.chain.util.model.TxEvalResult
import kotlinx.coroutines.flow.Flow

interface ChainSyncClient {
    fun followTip(intersect: List<ChainPoint>): Flow<ChainSyncEvent>
}

interface LedgerQueryClient {
    suspend fun readParams(): ProtocolParams

    suspend fun readGenesis(): ShelleyGenesisConfig

    suspend fun readEraSummary(): List<EraSummary>

    suspend fun readTip(): ChainTip

    suspend fun readCurrentEra(): CardanoNetworkEra {
        val summaries = readEraSummary()
        if (summaries.isEmpty()) return CardanoNetworkEra.CONWAY
        val index = (summaries.size - 1).coerceIn(0, CardanoNetworkEra.entries.lastIndex)
        return CardanoNetworkEra.entries[index]
    }
}

interface TxSubmissionClient {
    suspend fun evalTx(cborBytes: ByteArray): TxEvalResult

    suspend fun submitTx(cborBytes: ByteArray): String
}
