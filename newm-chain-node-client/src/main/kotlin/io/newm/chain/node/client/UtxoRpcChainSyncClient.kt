package io.newm.chain.node.client

import com.google.protobuf.ByteString
import io.grpc.Channel
import io.newm.chain.util.client.ChainSyncClient
import io.newm.chain.util.hexToByteArray
import io.newm.chain.util.model.ChainPoint
import io.newm.chain.util.model.ChainSyncEvent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.mapNotNull
import com.utxorpc.v1beta.sync.FollowTipResponse
import com.utxorpc.v1beta.sync.SyncServiceGrpcKt
import com.utxorpc.v1beta.sync.blockRef
import com.utxorpc.v1beta.sync.followTipRequest

class UtxoRpcChainSyncClient(
    channel: Channel,
) : ChainSyncClient {
    private val syncStub = SyncServiceGrpcKt.SyncServiceCoroutineStub(channel)

    override fun followTip(intersect: List<ChainPoint>): Flow<ChainSyncEvent> {
        val request =
            followTipRequest {
                intersect.forEach { point ->
                    this.intersect.add(
                        blockRef {
                            slot = point.slot
                            if (point.hash.isNotBlank()) {
                                hash = ByteString.copyFrom(point.hash.hexToByteArray())
                            }
                        }
                    )
                }
            }

        return syncStub.followTip(request).mapNotNull { response ->
            val tip = UtxoRpcMappers.toChainTip(response.tip)
            when (response.actionCase) {
                FollowTipResponse.ActionCase.APPLY -> {
                    val block = CardanoBlockDecoder.decode(response.apply)
                    ChainSyncEvent.RollForward(block = block, tip = tip)
                }

                FollowTipResponse.ActionCase.UNDO -> {
                    val block = CardanoBlockDecoder.decode(response.undo)
                    ChainSyncEvent.RollBackward(
                        point = ChainPoint(slot = block.slot, hash = block.hash),
                        tip = tip,
                    )
                }

                FollowTipResponse.ActionCase.RESET -> {
                    ChainSyncEvent.Reset(point = UtxoRpcMappers.toChainPoint(response.reset))
                }

                FollowTipResponse.ActionCase.ACTION_NOT_SET, null -> {
                    null
                }
            }
        }
    }
}
