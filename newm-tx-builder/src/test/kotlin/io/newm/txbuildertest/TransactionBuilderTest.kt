package io.newm.txbuildertest

import com.google.common.truth.Truth.assertThat
import com.google.protobuf.ByteString
import io.newm.chain.grpc.RedeemerTag
import io.newm.chain.grpc.nativeAsset
import io.newm.chain.grpc.outputUtxo
import io.newm.chain.grpc.plutusData
import io.newm.chain.grpc.plutusDataList
import io.newm.chain.grpc.redeemer
import io.newm.chain.grpc.utxo
import io.newm.chain.util.Bech32
import io.newm.chain.util.Blake2b
import io.newm.chain.util.model.CardanoNetworkEra
import io.newm.chain.util.model.ProtocolParams
import io.newm.chain.util.model.RationalNumber
import io.newm.chain.util.model.TxEvalRedeemer
import io.newm.chain.util.model.TxEvalResult
import io.newm.chain.util.toHexString
import io.newm.txbuilder.TransactionBuilder.Companion.transactionBuilder
import io.newm.txbuilder.ktx.cborHexToPlutusData
import io.newm.txbuilder.ktx.extractTxCborFields
import io.newm.txbuilder.ktx.toCborByteArray
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import technology.westberg.kotlinx.cbor.Cbor
import technology.westberg.kotlinx.cbor.dsl.cborMap
import technology.westberg.kotlinx.cbor.model.CborArray
import technology.westberg.kotlinx.cbor.model.CborInteger
import technology.westberg.kotlinx.cbor.model.CborMap

class TransactionBuilderTest {
    private val sampleProtocolParams =
        ProtocolParams(
            minFeeCoefficient = 44L,
            minFeeConstant = 155_381L,
            maxBlockBodySize = 90_112L,
            maxTransactionSize = 16_384L,
            maxBlockHeaderSize = 1_100L,
            stakeCredentialDeposit = 2_000_000L,
            stakePoolDeposit = 500_000_000L,
            minUtxoDepositCoefficient = 4_310L,
            collateralPercentage = 150L,
            maxCollateralInputs = 3L,
            maxExecutionUnitsPerTxMemory = 14_000_000L,
            maxExecutionUnitsPerTxCpu = 10_000_000_000L,
            scriptExecutionPricesMemory = RationalNumber(577L, 10_000L),
            scriptExecutionPricesCpu = RationalNumber(721L, 10_000_000L),
            costModels =
                mapOf(
                    "plutus:v2" to listOf(100L, 200L, 300L),
                    "plutus:v3" to listOf(400L, 500L, 600L),
                ),
            maxReferenceScriptsSize = 204_800L,
            minFeeRefScriptCostPerByte = RationalNumber(15L, 1L),
            minFeeRefScriptRange = 25_600L,
            minFeeRefScriptMultiplier = 1.2,
        )

    @Test
    fun `builds valid conway transaction with tag 258 sets and metadata`() =
        runBlocking {
            val stakeAddress = "stake_test1upfa42cuzftdzkg4pmfx80kqsln2vyymgedsz58fuwa5y6gjft7zv"
            val (txId, cborBytes) =
                transactionBuilder(sampleProtocolParams, CardanoNetworkEra.CONWAY) {
                    sourceUtxos {
                        add(
                            utxo {
                                hash = "6a6b53d93e01a597e825844d2e524479c17cc4cf2285e0ca819177566a9015cc"
                                ix = 1
                                lovelace = "50885953403"
                            }
                        )
                    }
                    changeAddress =
                        "addr_test1qqa9e0qfjgge2r39lxrh4dat6c7s2m23t0tysga9m6pacfjnm243cyjk69v32rkjvwlvpplx5cgfk3jmq9gwncamgf5sg8turc"
                    ttlAbsoluteSlot = 123456L
                    requiredSigners {
                        add(Bech32.decode(stakeAddress).bytes.copyOfRange(1, 29))
                    }
                    transactionMetadata =
                        cborMap {
                            put(
                                674L,
                                cborMap {
                                    putArray("msg") {
                                        add("hello conway")
                                    }
                                }
                            )
                        }
                }

            val decoded = Cbor.decodeFull(cborBytes) as CborArray
            val txBody = decoded[0] as CborMap
            val inputs = txBody[CborInteger(0L)] as CborArray
            assertThat(inputs.tag?.tagNumber).isEqualTo(258L)
            assertThat(Blake2b.hash256(Cbor.encodeToByteArray(txBody)).toHexString()).isEqualTo(txId)

            val fields = cborBytes.extractTxCborFields()
            assertThat(fields.fee).isGreaterThan(155_381L)
            assertThat(fields.validityEndSlot).isEqualTo(123456L)
        }

    @Test
    fun `builds conway and dijkstra plutus transaction with map redeemers and evaluated exUnits`() =
        runBlocking {
            for (era in listOf(CardanoNetworkEra.CONWAY, CardanoNetworkEra.DIJKSTRA)) {
                val datum =
                    plutusData {
                        constr = 0
                        list =
                            plutusDataList {
                                listItem.add(plutusData { int = 12995617220001L })
                                listItem.add(
                                    plutusData {
                                        constr = 0
                                        list = plutusDataList {}
                                    }
                                )
                            }
                    }

                val (_, cborBytes) =
                    transactionBuilder(
                        protocolParameters = sampleProtocolParams,
                        cardanoEra = era,
                        calculateTxExecutionUnits = { _ ->
                            TxEvalResult(
                                fee = 250_000L,
                                redeemers =
                                    listOf(
                                        TxEvalRedeemer(
                                            tag = "spend",
                                            index = 0L,
                                            memory = 500_000L,
                                            steps = 120_000_000L,
                                        )
                                    ),
                            )
                        },
                    ) {
                        sourceUtxos {
                            add(
                                utxo {
                                    hash = "255b4eb8bdad7c5db9696f91c8b00e2c096805f60506c6b924d146fcf6173f21"
                                    ix = 0
                                    lovelace = "20000000"
                                }
                            )
                        }
                        collateralUtxos {
                            add(
                                utxo {
                                    hash = "19808ab3bbfd0b79f9af9073da38eb1a98eb61753597f1b174ebfe8c37211b6c"
                                    ix = 1
                                    lovelace = "10000000"
                                }
                            )
                        }
                        collateralReturnAddress =
                            "addr_test1qpn579cat6lq06k3fr4wnkxhcqdu594x6sh92nec3qczsqs9g7j6ca66pxu02ddz0qvz3u5ff59fjww6zxseyp0pap3qmqsmjv"
                        changeAddress =
                            "addr_test1qpn579cat6lq06k3fr4wnkxhcqdu594x6sh92nec3qczsqs9g7j6ca66pxu02ddz0qvz3u5ff59fjww6zxseyp0pap3qmqsmjv"
                        outputUtxos {
                            add(
                                outputUtxo {
                                    address = "addr_test1wrz6st9wd26jshznec6fu965vaxdq9ks2szdt3w899jst2cl3n8cz"
                                    lovelace = "2000000"
                                    nativeAssets.add(
                                        nativeAsset {
                                            policy = "0b64d6804e6f91a1521ab12a6ad3db0a9bab4ad44bdab2eb406c32dd"
                                            name = "5553444d"
                                            amount = "1"
                                        }
                                    )
                                    datumHash = Blake2b.hash256(datum.toCborByteArray()).toHexString()
                                }
                            )
                        }
                        datums { add(datum) }
                        redeemers {
                            add(
                                redeemer {
                                    tag = RedeemerTag.SPEND
                                    index = 0L
                                    data = plutusData { int = 42L }
                                }
                            )
                        }
                    }

                val fields = cborBytes.extractTxCborFields()
                assertThat(fields.redeemers).hasSize(1)
                assertThat(fields.redeemers[0].tag).isEqualTo(RedeemerTag.SPEND)
                assertThat(fields.redeemers[0].exUnits.mem).isEqualTo(500_000L)
                assertThat(fields.redeemers[0].exUnits.steps).isEqualTo(120_000_000L)
                assertThat(fields.totalCollateral).isGreaterThan(0L)
            }
        }

    @Test
    fun `plutus data roundtrips large byte strings above 64 bytes with indefinite chunking`() {
        val largeBytes = ByteArray(150) { (it % 256).toByte() }
        val original =
            plutusData {
                constr = 7
                list =
                    plutusDataList {
                        listItem.add(plutusData { bytes = ByteString.copyFrom(largeBytes) })
                        listItem.add(plutusData { int = -999L })
                    }
            }
        val encodedHex = original.toCborByteArray().toHexString()
        val decoded = encodedHex.cborHexToPlutusData()
        assertThat(decoded.constr).isEqualTo(7)
        assertThat(
            decoded.list.listItemList[0]
                .bytes
                .toByteArray()
        ).isEqualTo(largeBytes)
        assertThat(decoded.list.listItemList[1].int).isEqualTo(-999L)
    }
}
