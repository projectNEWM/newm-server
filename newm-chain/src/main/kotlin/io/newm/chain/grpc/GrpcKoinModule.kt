package io.newm.chain.grpc

import io.ktor.server.application.ApplicationEnvironment
import io.newm.chain.node.client.CardanoNodeChannelFactory
import io.newm.chain.node.client.CardanoNodeChannelHandle
import io.newm.chain.node.client.CardanoNodeGrpcConfig
import io.newm.chain.node.client.CardanoNodeTransport
import io.newm.chain.node.client.UtxoRpcChainSyncClient
import io.newm.chain.node.client.UtxoRpcLedgerQueryClient
import io.newm.chain.node.client.UtxoRpcTxSubmissionClient
import io.newm.chain.util.client.ChainSyncClient
import io.newm.chain.util.client.LedgerQueryClient
import io.newm.chain.util.client.TxSubmissionClient
import io.newm.shared.ktx.getConfigBoolean
import io.newm.shared.ktx.getConfigInt
import io.newm.shared.ktx.getConfigLong
import io.newm.shared.ktx.getConfigString
import org.koin.dsl.bind
import org.koin.dsl.module
import org.koin.dsl.onClose

val grpcKoinModule =
    module {
        single {
            val env: ApplicationEnvironment = get()
            val transportStr = env.getConfigString("cardanoNode.grpc.transport").uppercase()
            val transport =
                when (transportStr) {
                    "UDS", "UNIX" -> CardanoNodeTransport.UDS
                    else -> CardanoNodeTransport.TCP
                }
            CardanoNodeGrpcConfig(
                transport = transport,
                socketPath = env.getConfigString("cardanoNode.grpc.socketPath"),
                host = env.getConfigString("cardanoNode.grpc.host"),
                port = env.getConfigInt("cardanoNode.grpc.port"),
                useTls = env.getConfigBoolean("cardanoNode.grpc.useTls"),
                keepAliveTimeSeconds = env.getConfigLong("cardanoNode.grpc.keepAliveTimeSeconds"),
                keepAliveTimeoutSeconds = env.getConfigLong("cardanoNode.grpc.keepAliveTimeoutSeconds"),
            )
        }
        single {
            CardanoNodeChannelFactory.create(get())
        } onClose { handle: CardanoNodeChannelHandle? ->
            handle?.close()
        }
        single { UtxoRpcChainSyncClient(get<CardanoNodeChannelHandle>().channel) } bind ChainSyncClient::class
        single { UtxoRpcLedgerQueryClient(get<CardanoNodeChannelHandle>().channel) } bind LedgerQueryClient::class
        single { UtxoRpcTxSubmissionClient(get<CardanoNodeChannelHandle>().channel) } bind TxSubmissionClient::class
    }
