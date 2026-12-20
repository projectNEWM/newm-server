package io.newm.chain.node.client

import io.newm.chain.util.Bech32
import io.newm.chain.util.Constants
import io.newm.chain.util.config.Config
import io.newm.chain.util.model.ChainMetadata
import io.newm.chain.util.model.ChainMetadataBytes
import io.newm.chain.util.model.ChainMetadataInteger
import io.newm.chain.util.model.ChainMetadataList
import io.newm.chain.util.model.ChainMetadataMap
import io.newm.chain.util.model.ChainMetadataNull
import io.newm.chain.util.model.ChainMetadataString
import io.newm.chain.util.model.ChainPoint
import io.newm.chain.util.model.ChainTip
import io.newm.chain.util.model.EraBound
import io.newm.chain.util.model.EraParameters
import io.newm.chain.util.model.EraSummary
import io.newm.chain.util.model.ProtocolParams
import io.newm.chain.util.model.RationalNumber
import io.newm.chain.util.model.ShelleyGenesisConfig
import io.newm.chain.util.model.TxEvalRedeemer
import io.newm.chain.util.model.TxEvalResult
import io.newm.chain.util.toHexString
import utxorpc.v1.cardano.Cardano.BigInt
import utxorpc.v1.cardano.Cardano.EraSummaries
import utxorpc.v1.cardano.Cardano.Genesis
import utxorpc.v1.cardano.Cardano.Metadatum
import utxorpc.v1.cardano.Cardano.PParams
import utxorpc.v1.cardano.Cardano.RationalNumber as ProtoRationalNumber
import utxorpc.v1.cardano.Cardano.RedeemerPurpose
import utxorpc.v1.cardano.Cardano.TxEval
import utxorpc.v1.sync.Sync.BlockRef
import java.math.BigInteger
import java.time.Instant

internal object UtxoRpcMappers {
    fun bigIntToBigInteger(bigInt: BigInt?): BigInteger {
        if (bigInt == null) return BigInteger.ZERO
        return when (bigInt.bigIntCase) {
            BigInt.BigIntCase.INT -> BigInteger.valueOf(bigInt.int)
            BigInt.BigIntCase.BIG_U_INT -> BigInteger(1, bigInt.bigUInt.toByteArray())
            BigInt.BigIntCase.BIG_N_INT -> BigInteger.ONE.negate().subtract(BigInteger(1, bigInt.bigNInt.toByteArray()))
            BigInt.BigIntCase.BIGINT_NOT_SET, null -> BigInteger.ZERO
        }
    }

    fun bigIntToLong(
        bigInt: BigInt?,
        defaultValue: Long = 0L,
    ): Long {
        if (bigInt == null || bigInt.bigIntCase == BigInt.BigIntCase.BIGINT_NOT_SET) return defaultValue
        return bigIntToBigInteger(bigInt).toLong()
    }

    fun rationalToDomain(
        rational: ProtoRationalNumber?,
        defaultNumerator: Long,
        defaultDenominator: Long,
    ): RationalNumber {
        if (rational == null || rational.denominator == 0) {
            return RationalNumber(defaultNumerator, defaultDenominator)
        }
        return RationalNumber(
            numerator = rational.numerator.toLong(),
            denominator = rational.denominator.toLong(),
        )
    }

    fun toProtocolParams(pp: PParams): ProtocolParams {
        val costModels = mutableMapOf<String, List<Long>>()
        if (pp.hasCostModels()) {
            val cm = pp.costModels
            if (cm.hasPlutusV1() && cm.plutusV1.valuesCount > 0) {
                costModels["plutus:v1"] = cm.plutusV1.valuesList
            }
            if (cm.hasPlutusV2() && cm.plutusV2.valuesCount > 0) {
                costModels["plutus:v2"] = cm.plutusV2.valuesList
            }
            if (cm.hasPlutusV3() && cm.plutusV3.valuesCount > 0) {
                costModels["plutus:v3"] = cm.plutusV3.valuesList
            }
            if (cm.hasPlutusV4() && cm.plutusV4.valuesCount > 0) {
                costModels["plutus:v4"] = cm.plutusV4.valuesList
            }
        }

        return ProtocolParams(
            minFeeCoefficient = bigIntToLong(pp.minFeeCoefficient),
            minFeeConstant = bigIntToLong(pp.minFeeConstant),
            maxBlockBodySize = pp.maxBlockBodySize,
            maxTransactionSize = pp.maxTxSize,
            maxBlockHeaderSize = pp.maxBlockHeaderSize,
            stakeCredentialDeposit = bigIntToLong(pp.stakeKeyDeposit),
            stakePoolDeposit = bigIntToLong(pp.poolDeposit),
            minUtxoDepositCoefficient = bigIntToLong(pp.coinsPerUtxoByte),
            minFeeRefScriptCostPerByte = rationalToDomain(pp.minFeeScriptRefCostPerByte, 15L, 1L),
            collateralPercentage = pp.collateralPercentage,
            maxCollateralInputs = pp.maxCollateralInputs,
            maxValueSize = pp.maxValueSize,
            scriptExecutionPricesMemory =
                if (pp.hasPrices()) {
                    rationalToDomain(pp.prices.memory, 577L, 10000L)
                } else {
                    RationalNumber(577L, 10000L)
                },
            scriptExecutionPricesCpu =
                if (pp.hasPrices()) {
                    rationalToDomain(pp.prices.steps, 721L, 10000000L)
                } else {
                    RationalNumber(721L, 10000000L)
                },
            maxExecutionUnitsPerTxMemory =
                if (pp.hasMaxExecutionUnitsPerTransaction()) {
                    pp.maxExecutionUnitsPerTransaction.memory
                } else {
                    14_000_000L
                },
            maxExecutionUnitsPerTxCpu =
                if (pp.hasMaxExecutionUnitsPerTransaction()) {
                    pp.maxExecutionUnitsPerTransaction.steps
                } else {
                    10_000_000_000L
                },
            costModels = costModels,
        )
    }

    fun toShelleyGenesisConfig(genesis: Genesis): ShelleyGenesisConfig {
        val systemStart =
            if (genesis.systemStart.isNotBlank()) {
                Instant.parse(genesis.systemStart)
            } else if (genesis.startTime > 0L) {
                Instant.ofEpochSecond(genesis.startTime)
            } else {
                Instant.EPOCH
            }
        // In utxorpc cardano.proto, slot_length is uint32 (seconds for Shelley, typically 1).
        val slotLengthMs =
            if (genesis.slotLength > 0) {
                genesis.slotLength.toLong() * 1000L
            } else {
                1000L
            }
        val activeSlotsCoeff =
            if (genesis.hasActiveSlotsCoeff() && genesis.activeSlotsCoeff.denominator != 0) {
                genesis.activeSlotsCoeff.numerator.toDouble() / genesis.activeSlotsCoeff.denominator.toDouble()
            } else {
                0.05
            }
        return ShelleyGenesisConfig(
            networkMagic = genesis.networkMagic.toLong() and 0xffffffffL,
            systemStart = systemStart,
            epochLength = genesis.epochLength.toLong() and 0xffffffffL,
            slotLengthMilliseconds = slotLengthMs,
            securityParam = genesis.securityParam,
            activeSlotsCoefficient = activeSlotsCoeff,
        )
    }

    fun toEraSummaries(eraSummaries: EraSummaries): List<EraSummary> =
        eraSummaries.summariesList.map { summary ->
            val start =
                EraBound(
                    timeSeconds = summary.start.time.toDouble() / 1000.0,
                    slot = summary.start.slot,
                    epoch = summary.start.epoch,
                )
            val end =
                if (summary.hasEnd()) {
                    EraBound(
                        timeSeconds = summary.end.time.toDouble() / 1000.0,
                        slot = summary.end.slot,
                        epoch = summary.end.epoch,
                    )
                } else {
                    null
                }
            val epochLength =
                if (end != null && end.epoch > start.epoch) {
                    (end.slot - start.slot) / (end.epoch - start.epoch)
                } else {
                    432_000L
                }
            val slotLengthMs =
                if (end != null && end.slot > start.slot) {
                    (summary.end.time - summary.start.time) / (end.slot - start.slot)
                } else {
                    1000L
                }
            EraSummary(
                start = start,
                end = end,
                parameters =
                    EraParameters(
                        epochLength = epochLength,
                        slotLengthMilliseconds = slotLengthMs,
                        safeZone = 0L,
                    ),
            )
        }

    fun toTxEvalResult(txEval: TxEval): TxEvalResult {
        val redeemers =
            txEval.redeemersList.map { redeemer ->
                TxEvalRedeemer(
                    tag = redeemerPurposeToTag(redeemer.purpose),
                    index = redeemer.index.toLong(),
                    memory = redeemer.exUnits.memory,
                    steps = redeemer.exUnits.steps,
                )
            }
        val errors = txEval.errorsList.map { it.msg }
        val traces = txEval.tracesList.map { it.msg }
        return TxEvalResult(
            fee = bigIntToLong(txEval.fee),
            redeemers = redeemers,
            errors = errors,
            traces = traces,
        )
    }

    fun redeemerPurposeToTag(purpose: RedeemerPurpose): String =
        when (purpose) {
            RedeemerPurpose.REDEEMER_PURPOSE_SPEND -> "spend"

            RedeemerPurpose.REDEEMER_PURPOSE_MINT -> "mint"

            RedeemerPurpose.REDEEMER_PURPOSE_CERT -> "publish"

            RedeemerPurpose.REDEEMER_PURPOSE_REWARD -> "withdraw"

            RedeemerPurpose.REDEEMER_PURPOSE_VOTE -> "vote"

            RedeemerPurpose.REDEEMER_PURPOSE_PROPOSE -> "propose"

            RedeemerPurpose.REDEEMER_PURPOSE_GUARDING -> "guard"

            RedeemerPurpose.REDEEMER_PURPOSE_UNSPECIFIED,
            RedeemerPurpose.UNRECOGNIZED,
            -> "spend"
        }

    fun toChainTip(blockRef: BlockRef): ChainTip =
        ChainTip(
            slot = blockRef.slot,
            hash = blockRef.hash.toByteArray().toHexString(),
            height = blockRef.height,
        )

    fun toChainPoint(blockRef: BlockRef): ChainPoint =
        ChainPoint(
            slot = blockRef.slot,
            hash = blockRef.hash.toByteArray().toHexString(),
        )

    fun toChainMetadata(metadatum: Metadatum): ChainMetadata =
        when (metadatum.metadatumCase) {
            Metadatum.MetadatumCase.INT -> {
                ChainMetadataInteger(BigInteger.valueOf(metadatum.int))
            }

            Metadatum.MetadatumCase.BYTES -> {
                ChainMetadataBytes(metadatum.bytes.toByteArray())
            }

            Metadatum.MetadatumCase.TEXT -> {
                ChainMetadataString(metadatum.text)
            }

            Metadatum.MetadatumCase.ARRAY -> {
                ChainMetadataList(metadatum.array.itemsList.map(::toChainMetadata))
            }

            Metadatum.MetadatumCase.MAP -> {
                ChainMetadataMap(
                    metadatum.map.pairsList.associate { pair ->
                        toChainMetadata(pair.key) to toChainMetadata(pair.value)
                    }
                )
            }

            Metadatum.MetadatumCase.METADATUM_NOT_SET, null -> {
                ChainMetadataNull
            }
        }

    fun encodeAddressBytes(addressBytes: ByteArray): String {
        if (addressBytes.isEmpty()) return ""
        val firstByte = addressBytes[0]
        // Byron addresses start with 0x82 (CBOR array of 2)
        if (firstByte == Constants.BYRON_ADDRESS_PREFIX) {
            return addressBytes.toHexString()
        }
        val networkId = firstByte.toInt() and 0x0f
        val isMainnet =
            when (networkId) {
                1 -> true
                0 -> false
                else -> runCatching { Config.isMainnet }.getOrDefault(true)
            }
        val headerType = (firstByte.toInt() and 0xf0) ushr 4
        val hrp =
            if (headerType == 0x0e || headerType == 0x0f) {
                if (isMainnet) "stake" else "stake_test"
            } else {
                if (isMainnet) "addr" else "addr_test"
            }
        return Bech32.encode(hrp, addressBytes)
    }
}
