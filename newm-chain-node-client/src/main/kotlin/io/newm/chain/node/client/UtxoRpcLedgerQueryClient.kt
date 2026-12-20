package io.newm.chain.node.client

import io.grpc.Channel
import io.newm.chain.util.client.LedgerQueryClient
import io.newm.chain.util.model.ChainTip
import io.newm.chain.util.model.EraSummary
import io.newm.chain.util.model.ProtocolParams
import io.newm.chain.util.model.ShelleyGenesisConfig
import utxorpc.v1.query.QueryServiceGrpcKt
import utxorpc.v1.query.readEraSummaryRequest
import utxorpc.v1.query.readGenesisRequest
import utxorpc.v1.query.readParamsRequest
import utxorpc.v1.sync.SyncServiceGrpcKt
import utxorpc.v1.sync.readTipRequest

class UtxoRpcLedgerQueryClient(
    channel: Channel,
) : LedgerQueryClient {
    private val queryStub = QueryServiceGrpcKt.QueryServiceCoroutineStub(channel)
    private val syncStub = SyncServiceGrpcKt.SyncServiceCoroutineStub(channel)

    override suspend fun readParams(): ProtocolParams {
        val response = queryStub.readParams(readParamsRequest {})
        require(response.hasValues() && response.values.hasCardano()) {
            "ReadParams response did not contain Cardano protocol parameters"
        }
        return UtxoRpcMappers.toProtocolParams(response.values.cardano)
    }

    override suspend fun readGenesis(): ShelleyGenesisConfig {
        val response = queryStub.readGenesis(readGenesisRequest {})
        require(response.hasCardano()) {
            "ReadGenesis response did not contain Cardano genesis config"
        }
        return UtxoRpcMappers.toShelleyGenesisConfig(response.cardano)
    }

    override suspend fun readEraSummary(): List<EraSummary> {
        val response = queryStub.readEraSummary(readEraSummaryRequest {})
        require(response.hasCardano()) {
            "ReadEraSummary response did not contain Cardano era summaries"
        }
        return UtxoRpcMappers.toEraSummaries(response.cardano)
    }

    override suspend fun readTip(): ChainTip {
        val response = syncStub.readTip(readTipRequest {})
        return UtxoRpcMappers.toChainTip(response.tip)
    }
}
