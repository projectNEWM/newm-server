package io.newm.chain.node.client

import com.google.common.truth.Truth.assertThat
import com.google.protobuf.ByteString
import io.grpc.inprocess.InProcessChannelBuilder
import io.grpc.inprocess.InProcessServerBuilder
import io.grpc.netty.NettyServerBuilder
import io.netty.channel.epoll.Epoll
import io.netty.channel.epoll.EpollEventLoopGroup
import io.netty.channel.epoll.EpollServerDomainSocketChannel
import io.netty.channel.unix.DomainSocketAddress
import io.newm.chain.util.Blake2b
import io.newm.chain.util.hexToByteArray
import io.newm.chain.util.model.CardanoNetworkEra
import io.newm.chain.util.model.ChainMetadataMap
import io.newm.chain.util.model.ChainMetadataString
import io.newm.chain.util.model.ChainPoint
import io.newm.chain.util.model.ChainSyncEvent
import io.newm.chain.util.toHexString
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import technology.westberg.kotlinx.cbor.Cbor
import technology.westberg.kotlinx.cbor.dsl.cborArray
import technology.westberg.kotlinx.cbor.dsl.cborMap
import technology.westberg.kotlinx.cbor.model.CborTag
import utxorpc.v1.cardano.Cardano.RedeemerPurpose
import utxorpc.v1.cardano.bigInt
import utxorpc.v1.cardano.block
import utxorpc.v1.cardano.blockBody
import utxorpc.v1.cardano.blockHeader
import utxorpc.v1.cardano.costModel
import utxorpc.v1.cardano.costModels
import utxorpc.v1.cardano.eraBoundary
import utxorpc.v1.cardano.eraSummaries
import utxorpc.v1.cardano.eraSummary
import utxorpc.v1.cardano.exPrices
import utxorpc.v1.cardano.exUnits
import utxorpc.v1.cardano.genesis
import utxorpc.v1.cardano.pParams
import utxorpc.v1.cardano.rationalNumber
import utxorpc.v1.cardano.redeemer
import utxorpc.v1.cardano.tx
import utxorpc.v1.cardano.txCommon
import utxorpc.v1.cardano.txEval
import utxorpc.v1.cardano.txInput
import utxorpc.v1.cardano.txOutput
import utxorpc.v1.query.Query.ReadEraSummaryRequest
import utxorpc.v1.query.Query.ReadEraSummaryResponse
import utxorpc.v1.query.Query.ReadGenesisRequest
import utxorpc.v1.query.Query.ReadGenesisResponse
import utxorpc.v1.query.Query.ReadParamsRequest
import utxorpc.v1.query.Query.ReadParamsResponse
import utxorpc.v1.query.QueryServiceGrpcKt
import utxorpc.v1.query.anyChainParams
import utxorpc.v1.query.readEraSummaryResponse
import utxorpc.v1.query.readGenesisResponse
import utxorpc.v1.query.readParamsResponse
import utxorpc.v1.submit.Submit.EvalTxRequest
import utxorpc.v1.submit.Submit.EvalTxResponse
import utxorpc.v1.submit.Submit.SubmitTxRequest
import utxorpc.v1.submit.Submit.SubmitTxResponse
import utxorpc.v1.submit.SubmitServiceGrpcKt
import utxorpc.v1.submit.anyChainEval
import utxorpc.v1.submit.evalTxResponse
import utxorpc.v1.submit.submitTxResponse
import utxorpc.v1.sync.Sync.FollowTipRequest
import utxorpc.v1.sync.Sync.FollowTipResponse
import utxorpc.v1.sync.Sync.ReadTipRequest
import utxorpc.v1.sync.Sync.ReadTipResponse
import utxorpc.v1.sync.SyncServiceGrpcKt
import utxorpc.v1.sync.anyChainBlock
import utxorpc.v1.sync.blockRef
import utxorpc.v1.sync.followTipResponse
import utxorpc.v1.sync.readTipResponse
import java.math.BigInteger
import java.net.ServerSocket
import java.nio.file.Path
import java.time.Instant
import java.util.UUID

class UtxoRpcClientsTest {
    private val fakeQueryService =
        object : QueryServiceGrpcKt.QueryServiceCoroutineImplBase() {
            override suspend fun readParams(request: ReadParamsRequest): ReadParamsResponse =
                readParamsResponse {
                    values =
                        anyChainParams {
                            cardano =
                                pParams {
                                    minFeeCoefficient = bigInt { int = 44L }
                                    minFeeConstant = bigInt { int = 155381L }
                                    maxBlockBodySize = 90112L
                                    maxTxSize = 16384L
                                    maxBlockHeaderSize = 1100L
                                    stakeKeyDeposit = bigInt { int = 2000000L }
                                    poolDeposit = bigInt { int = 500000000L }
                                    coinsPerUtxoByte = bigInt { int = 4310L }
                                    collateralPercentage = 150L
                                    maxCollateralInputs = 3L
                                    maxValueSize = 5000L
                                    minFeeScriptRefCostPerByte =
                                        rationalNumber {
                                            numerator = 15
                                            denominator = 1
                                        }
                                    prices =
                                        exPrices {
                                            memory =
                                                rationalNumber {
                                                    numerator = 577
                                                    denominator = 10000
                                                }
                                            steps =
                                                rationalNumber {
                                                    numerator = 721
                                                    denominator = 10000000
                                                }
                                        }
                                    maxExecutionUnitsPerTransaction =
                                        exUnits {
                                            memory = 14000000L
                                            steps = 10000000000L
                                        }
                                    costModels =
                                        costModels {
                                            plutusV1 = costModel { values.addAll(listOf(1L, 2L)) }
                                            plutusV2 = costModel { values.addAll(listOf(3L, 4L)) }
                                            plutusV3 = costModel { values.addAll(listOf(5L, 6L)) }
                                        }
                                }
                        }
                }

            override suspend fun readGenesis(request: ReadGenesisRequest): ReadGenesisResponse =
                readGenesisResponse {
                    cardano =
                        genesis {
                            networkMagic = 1
                            epochLength = 432000
                            slotLength = 1
                            securityParam = 2160
                            systemStart = "2022-06-01T00:00:00Z"
                            activeSlotsCoeff =
                                rationalNumber {
                                    numerator = 1
                                    denominator = 20
                                }
                        }
                }

            override suspend fun readEraSummary(request: ReadEraSummaryRequest): ReadEraSummaryResponse =
                readEraSummaryResponse {
                    cardano =
                        eraSummaries {
                            summaries.add(
                                eraSummary {
                                    name = "conway"
                                    start =
                                        eraBoundary {
                                            time = 1000000L
                                            slot = 1000L
                                            epoch = 10L
                                        }
                                }
                            )
                        }
                }
        }

    private val fakeSubmitService =
        object : SubmitServiceGrpcKt.SubmitServiceCoroutineImplBase() {
            override suspend fun evalTx(request: EvalTxRequest): EvalTxResponse =
                evalTxResponse {
                    report =
                        anyChainEval {
                            cardano =
                                txEval {
                                    fee = bigInt { int = 200000L }
                                    redeemers.add(
                                        redeemer {
                                            purpose = RedeemerPurpose.REDEEMER_PURPOSE_SPEND
                                            index = 0
                                            exUnits =
                                                exUnits {
                                                    memory = 500000L
                                                    steps = 150000000L
                                                }
                                        }
                                    )
                                }
                        }
                }

            override suspend fun submitTx(request: SubmitTxRequest): SubmitTxResponse {
                val txId = Blake2b.hash256(request.tx.raw.toByteArray())
                return submitTxResponse {
                    ref = ByteString.copyFrom(txId)
                }
            }
        }

    private val fakeSyncService =
        object : SyncServiceGrpcKt.SyncServiceCoroutineImplBase() {
            override suspend fun readTip(request: ReadTipRequest): ReadTipResponse =
                readTipResponse {
                    tip =
                        blockRef {
                            slot = 123456L
                            height = 7890L
                            hash = ByteString.copyFrom("aa".repeat(32).hexToByteArray())
                        }
                }

            override fun followTip(request: FollowTipRequest): Flow<FollowTipResponse> {
                val hash1 = "11".repeat(32).hexToByteArray()
                val hash2 = "22".repeat(32).hexToByteArray()
                val txHash = "33".repeat(32).hexToByteArray()
                val addrBytes = ByteArray(29) { if (it == 0) 0x60 else 0x01 }
                val tipRef =
                    blockRef {
                        slot = 101L
                        height = 51L
                        hash = ByteString.copyFrom(hash2)
                    }
                return flowOf(
                    followTipResponse {
                        reset =
                            blockRef {
                                slot = 100L
                                hash = ByteString.copyFrom(hash1)
                            }
                        tip = tipRef
                    },
                    followTipResponse {
                        apply =
                            anyChainBlock {
                                cardano =
                                    block {
                                        header =
                                            blockHeader {
                                                slot = 101L
                                                height = 51L
                                                hash = ByteString.copyFrom(hash2)
                                            }
                                        body =
                                            blockBody {
                                                tx.add(
                                                    tx {
                                                        common =
                                                            txCommon {
                                                                hash = ByteString.copyFrom(txHash)
                                                                inputs.add(
                                                                    txInput {
                                                                        this.txHash = ByteString.copyFrom("44".repeat(32).hexToByteArray())
                                                                        outputIndex = 0
                                                                    }
                                                                )
                                                                outputs.add(
                                                                    txOutput {
                                                                        address = ByteString.copyFrom(addrBytes)
                                                                        coin = bigInt { int = 5000000L }
                                                                    }
                                                                )
                                                            }
                                                        fee = bigInt { int = 170000L }
                                                        successful = true
                                                    }
                                                )
                                            }
                                    }
                            }
                        tip = tipRef
                    },
                    followTipResponse {
                        undo =
                            anyChainBlock {
                                cardano =
                                    block {
                                        header =
                                            blockHeader {
                                                slot = 101L
                                                height = 51L
                                                hash = ByteString.copyFrom(hash2)
                                            }
                                    }
                            }
                        tip = tipRef
                    },
                )
            }
        }

    @Test
    fun `in-process utxorpc clients handle query submit and sync`() =
        runBlocking {
            val serverName = "utxorpc-test-${UUID.randomUUID()}"
            val server =
                InProcessServerBuilder
                    .forName(serverName)
                    .directExecutor()
                    .addService(fakeQueryService)
                    .addService(fakeSubmitService)
                    .addService(fakeSyncService)
                    .build()
                    .start()
            val channel = InProcessChannelBuilder.forName(serverName).directExecutor().build()

            try {
                val queryClient = UtxoRpcLedgerQueryClient(channel)
                val submitClient = UtxoRpcTxSubmissionClient(channel)
                val syncClient = UtxoRpcChainSyncClient(channel)

                val params = queryClient.readParams()
                assertThat(params.minFeeCoefficient).isEqualTo(44L)
                assertThat(params.minFeeConstant).isEqualTo(155381L)
                assertThat(params.minUtxoDepositCoefficient).isEqualTo(4310L)
                assertThat(params.costModels["plutus:v3"]).containsExactly(5L, 6L).inOrder()

                val genesisConfig = queryClient.readGenesis()
                assertThat(genesisConfig.networkMagic).isEqualTo(1L)
                assertThat(genesisConfig.epochLength).isEqualTo(432000L)
                assertThat(genesisConfig.slotLengthMilliseconds).isEqualTo(1000L)
                assertThat(genesisConfig.systemStart).isEqualTo(Instant.parse("2022-06-01T00:00:00Z"))

                val summaries = queryClient.readEraSummary()
                assertThat(summaries).hasSize(1)
                assertThat(summaries[0].start.slot).isEqualTo(1000L)

                val tip = queryClient.readTip()
                assertThat(tip.slot).isEqualTo(123456L)
                assertThat(tip.height).isEqualTo(7890L)

                val eval = submitClient.evalTx(byteArrayOf(0x84.toByte()))
                assertThat(eval.isSuccess).isTrue()
                assertThat(eval.fee).isEqualTo(200000L)
                assertThat(eval.redeemers).hasSize(1)
                assertThat(eval.redeemers[0].tag).isEqualTo("spend")
                assertThat(eval.redeemers[0].memory).isEqualTo(500000L)

                val payload = byteArrayOf(1, 2, 3, 4)
                val submittedId = submitClient.submitTx(payload)
                assertThat(submittedId).isEqualTo(Blake2b.hash256(payload).toHexString())

                val events = syncClient.followTip(listOf(ChainPoint.ORIGIN)).toList()
                assertThat(events).hasSize(3)
                assertThat(events[0]).isInstanceOf(ChainSyncEvent.Reset::class.java)
                val forward = events[1] as ChainSyncEvent.RollForward
                assertThat(forward.block.slot).isEqualTo(101L)
                assertThat(forward.block.transactions).hasSize(1)
                assertThat(
                    forward.block.transactions[0]
                        .outputs[0]
                        .lovelace
                ).isEqualTo(BigInteger.valueOf(5000000L))
                assertThat(events[2]).isInstanceOf(ChainSyncEvent.RollBackward::class.java)
            } finally {
                channel.shutdownNow()
                server.shutdownNow()
            }
        }

    @Test
    fun `tcp http2 channel factory connects to real netty grpc server`() =
        runBlocking {
            val port = ServerSocket(0).use { it.localPort }
            val server =
                NettyServerBuilder
                    .forPort(port)
                    .addService(fakeQueryService)
                    .addService(fakeSyncService)
                    .build()
                    .start()

            val handle =
                CardanoNodeChannelFactory.create(
                    CardanoNodeGrpcConfig(
                        transport = CardanoNodeTransport.TCP,
                        host = "127.0.0.1",
                        port = port,
                        useTls = false,
                    )
                )
            try {
                val queryClient = UtxoRpcLedgerQueryClient(handle.channel)
                val tip = queryClient.readTip()
                assertThat(tip.slot).isEqualTo(123456L)
                assertThat(queryClient.readParams().minFeeCoefficient).isEqualTo(44L)
            } finally {
                handle.close()
                server.shutdownNow()
            }
        }

    @Test
    fun `uds channel factory connects over unix domain socket when epoll is available`(
        @TempDir tempDir: Path,
    ) = runBlocking {
        if (!Epoll.isAvailable()) {
            return@runBlocking
        }
        val socketPath = tempDir.resolve("cardano-node.sock").toAbsolutePath().toString()
        val bossGroup = EpollEventLoopGroup(1)
        val workerGroup = EpollEventLoopGroup(1)
        val server =
            NettyServerBuilder
                .forAddress(DomainSocketAddress(socketPath))
                .bossEventLoopGroup(bossGroup)
                .workerEventLoopGroup(workerGroup)
                .channelType(EpollServerDomainSocketChannel::class.java)
                .addService(fakeSyncService)
                .addService(fakeQueryService)
                .build()
                .start()

        val handle =
            CardanoNodeChannelFactory.create(
                CardanoNodeGrpcConfig(
                    transport = CardanoNodeTransport.UDS,
                    socketPath = socketPath,
                )
            )
        try {
            val queryClient = UtxoRpcLedgerQueryClient(handle.channel)
            val tip = queryClient.readTip()
            assertThat(tip.slot).isEqualTo(123456L)
            assertThat(queryClient.readGenesis().networkMagic).isEqualTo(1L)
        } finally {
            handle.close()
            server.shutdownNow()
            bossGroup.shutdownGracefully()
            workerGroup.shutdownGracefully()
        }
    }

    @Test
    fun `native conway cbor block decodes transactions with KeepRaw txId and metadata`() {
        val addrBytes = ByteArray(29) { if (it == 0) 0x60 else 0x07 }
        val inputHash = "aa".repeat(32)
        val txBodyItem =
            cborMap {
                put(
                    0L,
                    cborArray(tag = CborTag(258L)) {
                        array {
                            add(inputHash.hexToByteArray())
                            add(1L)
                        }
                    },
                )
                putArray(1L) {
                    array {
                        add(addrBytes)
                        add(2_500_000L)
                    }
                }
                put(2L, 180_000L)
            }
        val txBodyBytes = Cbor.encodeToByteArray(txBodyItem)
        val expectedTxId = Blake2b.hash256(txBodyBytes).toHexString()

        val headerBody =
            cborArray {
                add(42L) // blockNumber
                add(987654L) // slot
                add(ByteArray(32) { 0x01 }) // prevHash
                add(ByteArray(32) { 0x02 }) // issuerVkey
                add(ByteArray(32) { 0x03 }) // vrfVkey
                array {
                    add(ByteArray(64) { 0x04 }) // vrf output
                    add(ByteArray(80) { 0x05 }) // vrf proof
                }
                add(512L) // blockBodySize
                add(ByteArray(32) { 0x06 }) // blockBodyHash
                array {
                    add(ByteArray(32) { 0x07 })
                    add(0L)
                    add(0L)
                    add(ByteArray(64) { 0x08 })
                }
                array {
                    add(10L)
                    add(0L)
                }
            }
        val header =
            cborArray {
                add(headerBody)
                add(ByteArray(448) { 0x09 })
            }
        val auxMetadata =
            cborMap {
                put(
                    674L,
                    cborMap {
                        put("msg", "hello")
                    },
                )
            }
        val conwayBlock =
            cborArray {
                add(7L) // HFC tag for Conway
                array {
                    add(header)
                    array { add(txBodyItem) } // transaction_bodies
                    array { map {} } // transaction_witness_sets
                    map { put(0L, auxMetadata) } // auxiliary_data_set
                    array {} // invalid_transactions
                }
            }
        val blockBytes = Cbor.encodeToByteArray(conwayBlock)
        val decoded = CardanoBlockDecoder.decodeNativeCbor(blockBytes)

        assertThat(decoded.era).isEqualTo(CardanoNetworkEra.CONWAY)
        assertThat(decoded.height).isEqualTo(42L)
        assertThat(decoded.slot).isEqualTo(987654L)
        assertThat(decoded.transactions).hasSize(1)
        val decodedTx = decoded.transactions[0]
        assertThat(decodedTx.id).isEqualTo(expectedTxId)
        assertThat(decodedTx.inputs).hasSize(1)
        assertThat(decodedTx.inputs[0].txId).isEqualTo(inputHash)
        assertThat(decodedTx.inputs[0].index).isEqualTo(1L)
        assertThat(decodedTx.outputs).hasSize(1)
        assertThat(decodedTx.outputs[0].lovelace).isEqualTo(BigInteger.valueOf(2_500_000L))
        assertThat(decodedTx.isValid).isTrue()
        val msg674 = decodedTx.metadata["674"] as ChainMetadataMap
        assertThat(msg674.entries[ChainMetadataString("msg")]).isEqualTo(ChainMetadataString("hello"))
    }
}
