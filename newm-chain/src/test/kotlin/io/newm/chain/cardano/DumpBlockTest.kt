package io.newm.chain.cardano

import com.google.common.truth.Truth.assertThat
import io.newm.chain.node.client.CardanoNodeChannelFactory
import io.newm.chain.node.client.CardanoNodeGrpcConfig
import io.newm.chain.node.client.CardanoNodeTransport
import io.newm.chain.node.client.UtxoRpcChainSyncClient
import io.newm.chain.node.client.UtxoRpcLedgerQueryClient
import io.newm.chain.util.config.Config
import io.newm.chain.util.model.ChainPoint
import io.newm.chain.util.model.ChainSyncEvent
import io.newm.chain.util.toCreatedUtxoSet
import io.newm.chain.util.toSpentUtxoSet
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test

@Disabled("This test is for manual use only")
class DumpBlockTest {
    companion object {
        private const val TEST_HOST = "localhost"
        private const val TEST_PORT = 50051
        private const val TEST_TLS = false
    }

    @Test
    fun `test dump block`() =
        runBlocking {
            CardanoNodeChannelFactory
                .create(
                    CardanoNodeGrpcConfig(
                        transport = CardanoNodeTransport.TCP,
                        host = TEST_HOST,
                        port = TEST_PORT,
                        useTls = TEST_TLS,
                    )
                ).use { handle ->
                    val queryClient = UtxoRpcLedgerQueryClient(handle.channel)
                    val syncClient = UtxoRpcChainSyncClient(handle.channel)
                    Config.genesis = queryClient.readGenesis()

                    val rollForward =
                        syncClient
                            .followTip(
                                listOf(
                                    ChainPoint(
                                        slot = 116522871L,
                                        hash = "ca1589ad47edf4c11d15fadbdc81f57d7dc61e13af1cd146f63d9e3cbadbd26d",
                                    ),
                                ),
                            ).first { it is ChainSyncEvent.RollForward } as ChainSyncEvent.RollForward

                    val block = rollForward.block
                    assertThat(block.slot).isEqualTo(116522878L)
                    assertThat(block.height).isEqualTo(9940326L)
                    println("--------createdUtxoSet--------")
                    block.toCreatedUtxoSet().forEach { utxo ->
                        println(utxo)
                    }
                    println("--------spentUtxoSet--------")
                    block.toSpentUtxoSet().forEach { utxo ->
                        println(utxo)
                    }
                }
            Unit
        }
}
