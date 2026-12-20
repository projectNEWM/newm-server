package io.newm.chain.util.model

import java.math.BigDecimal
import java.math.BigInteger
import java.time.Instant

enum class CardanoNetworkEra(
    val ordinalRank: Int,
) {
    BYRON(0),
    SHELLEY(1),
    ALLEGRA(2),
    MARY(3),
    ALONZO(4),
    BABBAGE(5),
    CONWAY(6),
    DIJKSTRA(7),
    ;

    fun isAtLeast(other: CardanoNetworkEra): Boolean = ordinalRank >= other.ordinalRank
}

data class ChainPoint(
    val slot: Long,
    val hash: String,
) {
    companion object {
        val ORIGIN = ChainPoint(slot = 0L, hash = "")
    }
}

data class ChainTip(
    val slot: Long,
    val hash: String,
    val height: Long = 0L,
)

data class ShelleyGenesisConfig(
    val networkMagic: Long,
    val systemStart: Instant,
    val epochLength: Long,
    val slotLengthMilliseconds: Long,
    val securityParam: Int = 2160,
    val activeSlotsCoefficient: Double = 0.05,
) {
    val startTimeEpochSeconds: Long
        get() = systemStart.epochSecond
}

data class EraBound(
    val timeSeconds: Double,
    val slot: Long,
    val epoch: Long,
)

data class EraParameters(
    val epochLength: Long,
    val slotLengthMilliseconds: Long,
    val safeZone: Long,
)

data class EraSummary(
    val start: EraBound,
    val end: EraBound?,
    val parameters: EraParameters,
)

data class RationalNumber(
    val numerator: Long,
    val denominator: Long,
) {
    fun toDouble(): Double = numerator.toDouble() / denominator.toDouble()

    fun toBigDecimal(): BigDecimal = BigDecimal.valueOf(numerator).divide(BigDecimal.valueOf(denominator))
}

data class ProtocolParams(
    val minFeeCoefficient: Long,
    val minFeeConstant: Long,
    val maxBlockBodySize: Long,
    val maxTransactionSize: Long,
    val maxBlockHeaderSize: Long,
    val stakeCredentialDeposit: Long,
    val stakePoolDeposit: Long,
    val minUtxoDepositCoefficient: Long,
    val minFeeRefScriptCostPerByte: RationalNumber = RationalNumber(15L, 1L),
    val maxReferenceScriptsSize: Long = 204_800L,
    val minFeeRefScriptRange: Long = 25_600L,
    val minFeeRefScriptMultiplier: Double = 1.2,
    val collateralPercentage: Long = 150L,
    val maxCollateralInputs: Long = 3L,
    val maxValueSize: Long = 5000L,
    val scriptExecutionPricesMemory: RationalNumber = RationalNumber(577L, 10000L),
    val scriptExecutionPricesCpu: RationalNumber = RationalNumber(721L, 10000000L),
    val maxExecutionUnitsPerTxMemory: Long = 14_000_000L,
    val maxExecutionUnitsPerTxCpu: Long = 10_000_000_000L,
    val costModels: Map<String, List<Long>> = emptyMap(),
) {
    val plutusV1CostModel: List<Long>?
        get() = costModels["plutus:v1"]

    val plutusV2CostModel: List<Long>?
        get() = costModels["plutus:v2"]

    val plutusV3CostModel: List<Long>?
        get() = costModels["plutus:v3"]
}

data class TxEvalRedeemer(
    val tag: String,
    val index: Long,
    val memory: Long,
    val steps: Long,
)

data class TxEvalResult(
    val fee: Long = 0L,
    val redeemers: List<TxEvalRedeemer> = emptyList(),
    val errors: List<String> = emptyList(),
    val traces: List<String> = emptyList(),
) {
    val isSuccess: Boolean
        get() = errors.isEmpty()
}

sealed interface ChainMetadata

data class ChainMetadataMap(
    val entries: Map<ChainMetadata, ChainMetadata>,
) : ChainMetadata

data class ChainMetadataList(
    val items: List<ChainMetadata>,
) : ChainMetadata

data class ChainMetadataString(
    val value: String,
) : ChainMetadata

data class ChainMetadataInteger(
    val value: BigInteger,
) : ChainMetadata

data class ChainMetadataBytes(
    val value: ByteArray,
) : ChainMetadata {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ChainMetadataBytes) return false
        return value.contentEquals(other.value)
    }

    override fun hashCode(): Int = value.contentHashCode()
}

data object ChainMetadataNull : ChainMetadata

data class DecodedNativeAsset(
    val policy: String,
    val name: String,
    val amount: BigInteger,
)

data class DecodedTxInput(
    val txId: String,
    val index: Long,
)

data class DecodedTxOutput(
    val address: String,
    val lovelace: BigInteger,
    val nativeAssets: List<DecodedNativeAsset> = emptyList(),
    val datumHash: String? = null,
    val inlineDatumCborHex: String? = null,
    val scriptRefCborHex: String? = null,
    val scriptRefVersion: Int? = null,
    val rawCborHex: String? = null,
)

data class DecodedRedeemer(
    val tag: String,
    val index: Long,
    val dataCborHex: String,
    val memory: Long,
    val steps: Long,
)

data class DecodedCertificate(
    val type: Int,
    val stakeKeyHash: String? = null,
    val poolId: String? = null,
)

data class DecodedTransaction(
    val id: String,
    val inputs: List<DecodedTxInput>,
    val collateralInputs: List<DecodedTxInput> = emptyList(),
    val referenceInputs: List<DecodedTxInput> = emptyList(),
    val outputs: List<DecodedTxOutput> = emptyList(),
    val collateralReturn: DecodedTxOutput? = null,
    val fee: BigInteger = BigInteger.ZERO,
    val ttl: Long? = null,
    val validityIntervalStart: Long? = null,
    val mint: List<DecodedNativeAsset> = emptyList(),
    val witnessDatums: Map<String, String> = emptyMap(),
    val redeemers: List<DecodedRedeemer> = emptyList(),
    val certificates: List<DecodedCertificate> = emptyList(),
    val metadata: Map<String, ChainMetadata> = emptyMap(),
    val isValid: Boolean = true,
    val rawCbor: ByteArray? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DecodedTransaction) return false
        return id == other.id &&
            inputs == other.inputs &&
            collateralInputs == other.collateralInputs &&
            referenceInputs == other.referenceInputs &&
            outputs == other.outputs &&
            collateralReturn == other.collateralReturn &&
            fee == other.fee &&
            ttl == other.ttl &&
            validityIntervalStart == other.validityIntervalStart &&
            mint == other.mint &&
            witnessDatums == other.witnessDatums &&
            redeemers == other.redeemers &&
            certificates == other.certificates &&
            metadata == other.metadata &&
            isValid == other.isValid &&
            (rawCbor?.contentEquals(other.rawCbor) ?: (other.rawCbor == null))
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + inputs.hashCode()
        result = 31 * result + outputs.hashCode()
        result = 31 * result + isValid.hashCode()
        return result
    }
}

data class DecodedBlock(
    val era: CardanoNetworkEra,
    val height: Long,
    val slot: Long,
    val hash: String,
    val prevHash: String?,
    val issuerVkey: String = "",
    val vrfVkey: String = "",
    val blockVrf: String = "",
    val blockVrfProof: String = "",
    val etaVrf0: String = "",
    val etaVrf1: String = "",
    val leaderVrf0: String = "",
    val leaderVrf1: String = "",
    val blockBodySize: Long = 0L,
    val blockBodyHash: String = "",
    val poolOpcert: String = "",
    val sequenceNumber: Int = 0,
    val kesPeriod: Int = 0,
    val sigmaSignature: String = "",
    val protocolVersionMajor: Int = 0,
    val protocolVersionMinor: Int = 0,
    val transactions: List<DecodedTransaction> = emptyList(),
)

sealed interface ChainSyncEvent {
    data class RollForward(
        val block: DecodedBlock,
        val tip: ChainTip,
    ) : ChainSyncEvent

    data class RollBackward(
        val point: ChainPoint,
        val tip: ChainTip,
    ) : ChainSyncEvent

    data class Reset(
        val point: ChainPoint,
    ) : ChainSyncEvent
}
