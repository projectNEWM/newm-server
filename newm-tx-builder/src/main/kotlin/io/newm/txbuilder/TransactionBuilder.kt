package io.newm.txbuilder

import com.google.common.annotations.VisibleForTesting
import io.newm.chain.grpc.NativeAsset
import io.newm.chain.grpc.NativeScript
import io.newm.chain.grpc.NetworkId
import io.newm.chain.grpc.OutputUtxo
import io.newm.chain.grpc.PlutusData
import io.newm.chain.grpc.Redeemer
import io.newm.chain.grpc.Signature
import io.newm.chain.grpc.SigningKey
import io.newm.chain.grpc.TransactionBuilderRequest
import io.newm.chain.grpc.Utxo
import io.newm.chain.grpc.exUnits
import io.newm.chain.grpc.outputUtxo
import io.newm.chain.grpc.redeemer
import io.newm.chain.util.Blake2b
import io.newm.chain.util.model.CardanoNetworkEra
import io.newm.chain.util.model.ProtocolParams
import io.newm.chain.util.model.TxEvalResult
import io.newm.chain.util.toHexString
import io.newm.txbuilder.ktx.PlutusLanguageKey
import io.newm.txbuilder.ktx.sign
import io.newm.txbuilder.ktx.toCborObject
import io.newm.txbuilder.ktx.toConwayCborObject
import io.newm.txbuilder.ktx.toNativeAssetCborMap
import io.newm.txbuilder.ktx.toNativeAssetMap
import io.newm.txbuilder.ktx.toRedeemerTagAndIndex
import io.newm.txbuilder.ktx.toSetTag
import io.newm.txbuilder.ktx.withMinUtxo
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import org.slf4j.LoggerFactory
import technology.westberg.kotlinx.cbor.Cbor
import technology.westberg.kotlinx.cbor.model.CborArray
import technology.westberg.kotlinx.cbor.model.CborByteString
import technology.westberg.kotlinx.cbor.model.CborDataItem
import technology.westberg.kotlinx.cbor.model.CborInteger
import technology.westberg.kotlinx.cbor.model.CborMap
import technology.westberg.kotlinx.cbor.model.CborSimpleValue
import technology.westberg.kotlinx.cbor.model.CborTag
import java.math.BigInteger
import java.security.SecureRandom
import kotlin.math.ceil

/**
 * A builder for cardano conway/dijkstra transactions.
 * reference: https://github.com/IntersectMBO/cardano-ledger/blob/master/eras/conway/impl/cddl-files/conway.cddl
 */
class TransactionBuilder(
    private val protocolParameters: ProtocolParams,
    private val cardanoEra: CardanoNetworkEra = CardanoNetworkEra.CONWAY,
    private val calculateTxExecutionUnits: (suspend (ByteArray) -> TxEvalResult)? = null,
    private val calculateReferenceScriptBytes: (suspend (Set<Utxo>) -> Long)? = null,
    private val calculateReferenceScriptsVersions: (suspend (Set<Utxo>) -> Set<Int>)? = null,
) {
    private val log by lazy { LoggerFactory.getLogger("TransactionBuilder") }
    private val secureRandom by lazy { SecureRandom() }

    private val txFeeFixed by lazy { protocolParameters.minFeeConstant }
    private val txFeePerByte by lazy { protocolParameters.minFeeCoefficient }
    private val utxoCostPerByte by lazy { protocolParameters.minUtxoDepositCoefficient }
    private val maxTxExecutionMemory by lazy { protocolParameters.maxExecutionUnitsPerTxMemory }
    private val maxTxExecutionSteps by lazy { protocolParameters.maxExecutionUnitsPerTxCpu }

    private var sourceUtxos: MutableSet<Utxo>? = null
    private var outputUtxos: MutableSet<OutputUtxo>? = null
    private var signingKeys: MutableSet<SigningKey>? = null
    private var signatures: MutableSet<Signature>? = null
    private var mintTokens: MutableList<NativeAsset>? = null
    private var referenceInputs: MutableSet<Utxo>? = null
    private var nativeScripts: MutableList<NativeScript>? = null
    private var plutusV1Scripts: MutableList<ByteArray>? = null
    private var plutusV2Scripts: MutableList<ByteArray>? = null
    private var plutusV3Scripts: MutableList<ByteArray>? = null
    private var auxNativeScripts: MutableList<NativeScript>? = null
    private var auxPlutusV1Scripts: MutableList<ByteArray>? = null
    private var auxPlutusV2Scripts: MutableList<ByteArray>? = null
    private var auxPlutusV3Scripts: MutableList<ByteArray>? = null
    private var collateralUtxos: MutableSet<Utxo>? = null
    private var requiredSigners: MutableSet<ByteArray>? = null
    private var redeemers: MutableList<Redeemer>? = null
    private var datums: MutableList<PlutusData>? = null

    var changeAddress: String? = null
    var fee: Long? = null
    var ttlAbsoluteSlot: Long? = null
    var auxDataHash: ByteArray? = null
    var validityIntervalStart: Long? = null
    var scriptDataHash: ByteArray? = null
    var networkId: NetworkId? = null
    var collateralReturnAddress: String? = null
    var collateralReturn: OutputUtxo? = null
    var totalCollateral: Long? = null
    var transactionMetadata: CborMap? = null

    private lateinit var _transactionId: ByteArray

    val transactionId: String
        get() = _transactionId.toHexString()

    fun sourceUtxos(block: MutableSet<Utxo>.() -> Unit) {
        if (this.sourceUtxos == null) {
            this.sourceUtxos = mutableSetOf()
        }
        block.invoke(this.sourceUtxos!!)
    }

    fun outputUtxos(block: MutableSet<OutputUtxo>.() -> Unit) {
        if (this.outputUtxos == null) {
            this.outputUtxos = mutableSetOf()
        }
        block.invoke(this.outputUtxos!!)
    }

    fun signingKeys(block: MutableSet<SigningKey>.() -> Unit) {
        if (this.signingKeys == null) {
            this.signingKeys = mutableSetOf()
        }
        block.invoke(this.signingKeys!!)
    }

    fun signatures(block: MutableSet<Signature>.() -> Unit) {
        if (this.signatures == null) {
            this.signatures = mutableSetOf()
        }
        block.invoke(this.signatures!!)
    }

    fun mintTokens(block: MutableList<NativeAsset>.() -> Unit) {
        if (this.mintTokens == null) {
            this.mintTokens = mutableListOf()
        }
        block.invoke(this.mintTokens!!)
    }

    fun collateralUtxos(block: MutableSet<Utxo>.() -> Unit) {
        if (this.collateralUtxos == null) {
            this.collateralUtxos = mutableSetOf()
        }
        block.invoke(this.collateralUtxos!!)
    }

    fun requiredSigners(block: MutableSet<ByteArray>.() -> Unit) {
        if (this.requiredSigners == null) {
            this.requiredSigners = mutableSetOf()
        }
        block.invoke(this.requiredSigners!!)
    }

    fun referenceInputs(block: MutableSet<Utxo>.() -> Unit) {
        if (this.referenceInputs == null) {
            this.referenceInputs = mutableSetOf()
        }
        block.invoke(this.referenceInputs!!)
    }

    fun nativeScripts(block: MutableList<NativeScript>.() -> Unit) {
        if (this.nativeScripts == null) {
            this.nativeScripts = mutableListOf()
        }
        block.invoke(this.nativeScripts!!)
    }

    fun plutusV1Scripts(block: MutableList<ByteArray>.() -> Unit) {
        if (this.plutusV1Scripts == null) {
            this.plutusV1Scripts = mutableListOf()
        }
        block.invoke(this.plutusV1Scripts!!)
    }

    fun plutusV2Scripts(block: MutableList<ByteArray>.() -> Unit) {
        if (this.plutusV2Scripts == null) {
            this.plutusV2Scripts = mutableListOf()
        }
        block.invoke(this.plutusV2Scripts!!)
    }

    fun plutusV3Scripts(block: MutableList<ByteArray>.() -> Unit) {
        if (this.plutusV3Scripts == null) {
            this.plutusV3Scripts = mutableListOf()
        }
        block.invoke(this.plutusV3Scripts!!)
    }

    fun auxNativeScripts(block: MutableList<NativeScript>.() -> Unit) {
        if (this.auxNativeScripts == null) {
            this.auxNativeScripts = mutableListOf()
        }
        block.invoke(this.auxNativeScripts!!)
    }

    fun auxPlutusV1Scripts(block: MutableList<ByteArray>.() -> Unit) {
        if (this.auxPlutusV1Scripts == null) {
            this.auxPlutusV1Scripts = mutableListOf()
        }
        block.invoke(this.auxPlutusV1Scripts!!)
    }

    fun auxPlutusV2Scripts(block: MutableList<ByteArray>.() -> Unit) {
        if (this.auxPlutusV2Scripts == null) {
            this.auxPlutusV2Scripts = mutableListOf()
        }
        block.invoke(this.auxPlutusV2Scripts!!)
    }

    fun auxPlutusV3Scripts(block: MutableList<ByteArray>.() -> Unit) {
        if (this.auxPlutusV3Scripts == null) {
            this.auxPlutusV3Scripts = mutableListOf()
        }
        block.invoke(this.auxPlutusV3Scripts!!)
    }

    fun redeemers(block: MutableList<Redeemer>.() -> Unit) {
        if (this.redeemers == null) {
            this.redeemers = mutableListOf()
        }
        block.invoke(this.redeemers!!)
    }

    fun datums(block: MutableList<PlutusData>.() -> Unit) {
        if (this.datums == null) {
            this.datums = mutableListOf()
        }
        block.invoke(this.datums!!)
    }

    /**
     * Build the final transaction cbor to submit.
     */
    suspend fun build(): ByteArray {
        validateInputs()
        val auxData: CborDataItem? = createAuxData()

        val scriptVersions = referenceInputs?.let { calculateReferenceScriptsVersions?.invoke(it) }

        val startingScriptDataHash = scriptDataHash
        createScriptDataHash(scriptVersions)
        calculateTemporaryCollateral()
        calculateTxFees(auxData)

        if (startingScriptDataHash == null) {
            // recalculate scriptDataHash now that we've calculated proper exUnits
            scriptDataHash = null
            createScriptDataHash(scriptVersions)
        }

        // assemble the final transaction now that fees and collateral are correct
        val txBody = createTxBody()
        _transactionId = Blake2b.hash256(Cbor.encodeToByteArray(txBody))
        return Cbor.encodeToByteArray(
            CborArray(
                mutableListOf(
                    txBody,
                    createTxWitnessSet(),
                    CborSimpleValue.TRUE,
                    auxData ?: CborSimpleValue.NULL,
                )
            )
        )
    }

    private fun validateInputs() {
        require(!sourceUtxos.isNullOrEmpty()) { "sourceUtxos must be defined!" }
        sourceUtxos?.forEach {
            require(it.lovelace.isNotBlank()) { "sourceUtxos must have lovelace defined!" }
        }
        if (outputUtxos.isNullOrEmpty()) {
            requireNotNull(changeAddress) { "outputUtxos or changeAddress must be defined!" }
        }
        if (changeAddress == null) {
            require(!outputUtxos.isNullOrEmpty()) { "outputUtxos or changeAddress must be defined!" }
        }
        if (!redeemers.isNullOrEmpty() || !referenceInputs.isNullOrEmpty()) {
            // There's some type of smart contract here. We must have collateral defined
            require(!collateralUtxos.isNullOrEmpty()) { "collateralUtxos must be defined!" }
            collateralUtxos?.forEach {
                require(it.lovelace.isNotBlank()) { "collateralUtxos must have lovelace defined!" }
            }
        }
    }

    private suspend fun updateFeesAndCollateral(
        cborByteSize: Int,
        computationalFee: Long?,
        referenceScriptBytes: Long?,
    ) {
        val referenceInputsFee: Long? =
            listOf(
                referenceScriptBytes?.takeIf { it > 0 },
                protocolParameters.maxReferenceScriptsSize,
                protocolParameters.minFeeRefScriptRange,
                protocolParameters.minFeeRefScriptCostPerByte.toDouble(),
                protocolParameters.minFeeRefScriptMultiplier,
            ).takeIf { it.all { item -> item != null } }?.let { (sb, mrsb, r, b, m) ->
                val scriptBytes: Long = sb!!.toLong()
                val maxReferenceScriptBytes: Long = mrsb!!.toLong()
                val range: Long = r!!.toLong()
                val base: Double = b!!.toDouble()
                val multiplier: Double = m!!.toDouble()

                require(scriptBytes <= maxReferenceScriptBytes) {
                    "referenceScriptBytes($scriptBytes) must be less than or equal to maxReferenceScriptsSize($maxReferenceScriptBytes)"
                }
                val rangeFlow: Flow<Pair<LongRange, Long>> = flow {
                    var rangeFrom = 1L
                    var rangeTo = range
                    var lovelacePerByte = base
                    while (true) {
                        emit(rangeFrom..rangeTo to ceil(lovelacePerByte).toLong())
                        rangeFrom += range
                        rangeTo += range
                        lovelacePerByte *= multiplier
                    }
                }
                val (_, lovelacePerByte) = rangeFlow.first { (range, _) -> scriptBytes in range }
                scriptBytes * lovelacePerByte
            }

        fee = (txFeeFixed + txFeePerByte * cborByteSize) + (computationalFee ?: 0L) + (referenceInputsFee ?: 0L)
        computationalFee?.let {
            totalCollateral = ceil(protocolParameters.collateralPercentage * fee!! / 100.0).toLong()

            // fix collateralReturn now that we have accurate totalCollateral
            val collateralReturnLovelace = collateralUtxos!!.sumOf { it.lovelace.toLong() } - totalCollateral!!
            collateralReturn =
                outputUtxo {
                    address = collateralReturnAddress!!
                    lovelace = collateralReturnLovelace.toString()
                    nativeAssets.addAll(
                        collateralUtxos!!
                            .map { it.nativeAssetsList }
                            .flatten()
                            .toNativeAssetMap()
                            .values
                            .flatten()
                    )
                }
        }
    }

    @VisibleForTesting
    internal fun createAuxData(): CborDataItem? {
        val entries = LinkedHashMap<CborDataItem, CborDataItem>()
        transactionMetadata?.let { entries[AUX_DATA_KEY_METADATA] = it }
        auxNativeScripts.takeUnless { it.isNullOrEmpty() }?.let {
            entries[AUX_DATA_KEY_NATIVE_SCRIPT] =
                CborArray(it.map { nativeScript -> nativeScript.toCborObject() }.toMutableList())
        }
        auxPlutusV1Scripts.takeUnless { it.isNullOrEmpty() }?.let {
            entries[AUX_DATA_KEY_PLUTUS_V1_SCRIPT] =
                CborArray(it.map { plutusV1Script -> CborByteString(plutusV1Script) }.toMutableList())
        }
        auxPlutusV2Scripts.takeUnless { it.isNullOrEmpty() }?.let {
            entries[AUX_DATA_KEY_PLUTUS_V2_SCRIPT] =
                CborArray(it.map { plutusV2Script -> CborByteString(plutusV2Script) }.toMutableList())
        }
        auxPlutusV3Scripts.takeUnless { it.isNullOrEmpty() }?.let {
            entries[AUX_DATA_KEY_PLUTUS_V3_SCRIPT] =
                CborArray(it.map { plutusV3Script -> CborByteString(plutusV3Script) }.toMutableList())
        }
        if (entries.isEmpty()) {
            return null
        }
        return CborMap(entries, AUX_DATA_TAG).also { auxData ->
            auxDataHash = Blake2b.hash256(Cbor.encodeToByteArray(auxData))
        }
    }

    private fun createScriptDataHash(scriptVersions: Set<Int>?) {
        if (scriptDataHash == null && (!redeemers.isNullOrEmpty() || !datums.isNullOrEmpty())) {
            // calculate the scriptDataHash - redeemerBytes + datumBytes + languageViewMap
            val redeemerBytes =
                createRedeemerWitnesses()?.let { Cbor.encodeToByteArray(it) } ?: ByteArray(1) { 0xa0.toByte() }
            val datumBytes =
                createDatumWitnesses()?.let { Cbor.encodeToByteArray(it) } ?: ByteArray(0)
            val languageViewMap =
                if (!redeemers.isNullOrEmpty()) {
                    if (!plutusV3Scripts.isNullOrEmpty() ||
                        !auxPlutusV3Scripts.isNullOrEmpty() ||
                        scriptVersions?.contains(3) == true
                    ) {
                        // Plutus V3
                        Cbor.encodeToByteArray(
                            protocolParameters.plutusV3CostModel!!
                                .toCborObject(PlutusLanguageKey.PLUTUSV3)
                        )
                    } else {
                        // Plutus V2
                        Cbor.encodeToByteArray(
                            protocolParameters.plutusV2CostModel!!
                                .toCborObject(PlutusLanguageKey.PLUTUSV2)
                        )
                    }
                } else {
                    // empty cbor map
                    ByteArray(1) { 0xa0.toByte() }
                }
            scriptDataHash = Blake2b.hash256(redeemerBytes + datumBytes + languageViewMap)
        }
    }

    private fun calculateTemporaryCollateral() {
        if (totalCollateral == null && !collateralUtxos.isNullOrEmpty()) {
            // set a dummy value of 4 ada
            totalCollateral = DUMMY_TOTAL_COLLATERAL
        }

        if (collateralReturnAddress != null && collateralReturn == null) {
            val collateralReturnLovelace = collateralUtxos!!.sumOf { it.lovelace.toLong() } - totalCollateral!!
            collateralReturn =
                outputUtxo {
                    address = collateralReturnAddress!!
                    lovelace = collateralReturnLovelace.toString()
                    nativeAssets.addAll(
                        collateralUtxos!!
                            .map { it.nativeAssetsList }
                            .flatten()
                            .toNativeAssetMap()
                            .values
                            .flatten()
                    )
                }
        }
    }

    private suspend fun calculateTxFees(auxData: CborDataItem?) {
        if (fee == null) {
            var txBody = createTxBody()
            // set a random _transactionId for dummy signing
            _transactionId = ByteArray(32)
            secureRandom.nextBytes(_transactionId)

            var dummyTxCbor =
                Cbor.encodeToByteArray(
                    CborArray(
                        mutableListOf(
                            txBody,
                            createTxWitnessSet(true),
                            CborSimpleValue.TRUE,
                            auxData ?: CborSimpleValue.NULL,
                        )
                    )
                )

            // Calculate minimum transaction fee
            val maxComputationalFee =
                if (totalCollateral != null) {
                    ceil(
                        protocolParameters.scriptExecutionPricesMemory.toDouble() * protocolParameters.maxExecutionUnitsPerTxMemory.toDouble() +
                            protocolParameters.scriptExecutionPricesCpu.toDouble() * protocolParameters.maxExecutionUnitsPerTxCpu.toDouble()
                    ).toLong()
                } else {
                    null
                }

            // Calculate referenceInputs fee
            val referenceScriptBytes: Long? =
                referenceInputs?.takeIf { it.isNotEmpty() }?.let { refInputs ->
                    calculateReferenceScriptBytes?.invoke(refInputs) ?: run {
                        log.warn("calculateReferenceScriptBytes is not defined, but referenceInputs exist!")
                        null
                    }
                }

            // Add in referenceInputs fee if we are spending a utxo that contains a reference script
            val referenceScriptInputBytes: Long? = sourceUtxos?.takeIf { it.isNotEmpty() }?.let { srcInputs ->
                calculateReferenceScriptBytes?.invoke(srcInputs)
            }

            val allReferenceScriptBytes =
                ((referenceScriptBytes ?: 0L) + (referenceScriptInputBytes ?: 0L)).takeIf { it > 0L }

            updateFeesAndCollateral(
                cborByteSize = dummyTxCbor.size,
                computationalFee = maxComputationalFee,
                referenceScriptBytes = allReferenceScriptBytes
            )

            if (totalCollateral != null && calculateTxExecutionUnits != null) {
                // calculate actual totalCollateral
                val evaluationResult = calculateTxExecutionUnits.invoke(dummyTxCbor)
                if (evaluationResult.errors.isNotEmpty()) {
                    throw IllegalStateException("Transaction evaluation failed: ${evaluationResult.errors.joinToString("; ")}")
                }

                var totalMemory = 0L
                var totalSteps = 0L
                evaluationResult.redeemers.forEach { evalRedeemer ->
                    totalMemory += evalRedeemer.memory
                    totalSteps += evalRedeemer.steps
                    val (redeemerTag, idx) = evalRedeemer.toRedeemerTagAndIndex()
                    redeemers?.replaceAll {
                        if (it.tag == redeemerTag && it.index == idx) {
                            // Update with new executionUnits
                            redeemer {
                                tag = redeemerTag
                                index = idx
                                data = it.data
                                exUnits =
                                    exUnits {
                                        mem = evalRedeemer.memory
                                        steps = evalRedeemer.steps
                                    }
                            }
                        } else {
                            // Leave unchanged
                            it
                        }
                    }
                }

                val computationalFee: Long =
                    ceil(
                        protocolParameters.scriptExecutionPricesMemory.toDouble() * totalMemory.toDouble() +
                            protocolParameters.scriptExecutionPricesCpu.toDouble() * totalSteps.toDouble()
                    ).toLong()
                updateFeesAndCollateral(
                    cborByteSize = dummyTxCbor.size,
                    computationalFee = computationalFee,
                    referenceScriptBytes = referenceScriptBytes
                )

                txBody = createTxBody()
                // set a random _transactionId for dummy signing
                _transactionId = ByteArray(32)
                secureRandom.nextBytes(_transactionId)

                dummyTxCbor =
                    Cbor.encodeToByteArray(
                        CborArray(
                            mutableListOf(
                                txBody,
                                createTxWitnessSet(true),
                                CborSimpleValue.TRUE,
                                auxData ?: CborSimpleValue.NULL,
                            )
                        )
                    )

                updateFeesAndCollateral(
                    cborByteSize = dummyTxCbor.size,
                    computationalFee = computationalFee,
                    referenceScriptBytes = referenceScriptBytes
                )
            }
        }
    }

    private fun createTxBody(): CborDataItem {
        val entries = LinkedHashMap<CborDataItem, CborDataItem>()
        sourceUtxos!!.toCborObject(cardanoEra)?.let { entries[TX_KEY_UTXO_INPUTS] = it }
        entries[TX_KEY_UTXO_OUTPUTS] = createOutputUtxos()
        entries[TX_KEY_FEE] = fee?.let { CborInteger(it) } ?: CborInteger(DUMMY_TX_FEE)
        ttlAbsoluteSlot?.let { entries[TX_KEY_TTL] = CborInteger(it) }
        auxDataHash?.let { entries[TX_KEY_AUX_DATA_HASH] = CborByteString(it) }
        validityIntervalStart?.let { entries[TX_KEY_VALIDITY_INTERVAL_START] = CborInteger(it) }
        mintTokens?.toNativeAssetCborMap()?.let { entries[TX_KEY_MINT] = it }
        scriptDataHash?.let { entries[TX_KEY_SCRIPT_DATA_HASH] = CborByteString(it) }
        collateralUtxos?.toCborObject(cardanoEra)?.let { entries[TX_KEY_COLLATERAL_INPUTS] = it }
        requiredSigners.takeUnless { it.isNullOrEmpty() }?.let {
            entries[TX_KEY_REQUIRED_SIGNERS] =
                CborArray(
                    it.map { requiredSigner -> CborByteString(requiredSigner) }.toMutableList(),
                    cardanoEra.toSetTag(),
                )
        }
        networkId?.number?.let { entries[TX_KEY_NETWORK_ID] = CborInteger(it) }
        collateralReturn?.toCborObject()?.let { entries[TX_KEY_COLLATERAL_RETURN] = it }
        totalCollateral?.let { entries[TX_KEY_TOTAL_COLLATERAL] = CborInteger(it) }
        referenceInputs?.toCborObject(cardanoEra)?.let { entries[TX_KEY_REFERENCE_INPUTS] = it }
        return CborMap(entries)
    }

    private fun createOutputUtxos(): CborDataItem {
        val changeNativeAssets = mutableListOf<NativeAsset>()
        var changeLovelace = 0L
        sourceUtxos!!.forEach { sourceUtxo ->
            changeLovelace += sourceUtxo.lovelace.toLong()
            changeNativeAssets.addAll(sourceUtxo.nativeAssetsList)
        }

        val changeNativeAssetMap = changeNativeAssets.toNativeAssetMap()

        // minting or burning tokens can change the amount available for change
        mintTokens.orEmpty().forEach { mintToken ->
            val changePolicyNativeAssets = changeNativeAssetMap[mintToken.policy]?.toMutableList()
            changePolicyNativeAssets?.find { it.name == mintToken.name }?.let { changeNativeAsset ->
                val amountRemaining = changeNativeAsset.amount.toBigInteger() + mintToken.amount.toBigInteger()
                if (amountRemaining < BigInteger.ZERO) {
                    throw IllegalStateException("amountRemaining for ${mintToken.policy}.${mintToken.name} == $amountRemaining")
                } else if (amountRemaining == BigInteger.ZERO) {
                    changePolicyNativeAssets.remove(changeNativeAsset)
                    if (changePolicyNativeAssets.isEmpty()) {
                        changeNativeAssetMap.remove(mintToken.policy)
                    } else {
                        changeNativeAssetMap[mintToken.policy] = changePolicyNativeAssets
                    }
                } else {
                    val index = changePolicyNativeAssets.indexOf(changeNativeAsset)
                    changePolicyNativeAssets[index] =
                        changeNativeAsset.toBuilder().setAmount(amountRemaining.toString()).build()
                    changeNativeAssetMap[mintToken.policy] = changePolicyNativeAssets
                }
            }
        }

        // output utxos can change the amount available for change
        outputUtxos.orEmpty().forEach { outputUtxo ->
            changeLovelace -= outputUtxo.withMinUtxo(utxoCostPerByte).lovelace.toLong()
            outputUtxo.nativeAssetsList.forEach { nativeAsset ->
                val changePolicyNativeAssets = changeNativeAssetMap[nativeAsset.policy]?.toMutableList()
                changePolicyNativeAssets?.find { it.name == nativeAsset.name }?.let { changeNativeAsset ->
                    val amountRemaining = changeNativeAsset.amount.toBigInteger() - nativeAsset.amount.toBigInteger()
                    if (amountRemaining < BigInteger.ZERO) {
                        throw IllegalStateException("amountRemaining for ${nativeAsset.policy}.${nativeAsset.name} == $amountRemaining")
                    } else if (amountRemaining == BigInteger.ZERO) {
                        changePolicyNativeAssets.remove(changeNativeAsset)
                        if (changePolicyNativeAssets.isEmpty()) {
                            changeNativeAssetMap.remove(nativeAsset.policy)
                        } else {
                            changeNativeAssetMap[nativeAsset.policy] = changePolicyNativeAssets
                        }
                    } else {
                        val index = changePolicyNativeAssets.indexOf(changeNativeAsset)
                        changePolicyNativeAssets[index] =
                            changeNativeAsset.toBuilder().setAmount(amountRemaining.toString()).build()
                        changeNativeAssetMap[nativeAsset.policy] = changePolicyNativeAssets
                    }
                }
            }
        }

        changeLovelace -= (fee ?: DUMMY_TX_FEE)

        val changeUtxos =
            if (changeLovelace > 0) {
                listOf(
                    OutputUtxo
                        .newBuilder()
                        .apply {
                            address = changeAddress
                            lovelace = changeLovelace.toString()
                            if (changeNativeAssetMap.isNotEmpty()) {
                                addAllNativeAssets(changeNativeAssetMap.values.flatten())
                            }
                        }.build()
                )
            } else {
                emptyList()
            }

        return CborArray(
            (outputUtxos.orEmpty() + changeUtxos)
                .map { outputUtxo -> outputUtxo.withMinUtxo(utxoCostPerByte) }
                .map { it.toCborObject() }
                .toMutableList()
        )
    }

    private fun createTxWitnessSet(isFeeCalculation: Boolean = false): CborDataItem {
        val entries = LinkedHashMap<CborDataItem, CborDataItem>()
        createVKeyWitnesses(isFeeCalculation)?.let { entries[WITNESS_SET_KEY_VKEYWITNESS] = it }
        createNativeScriptWitnesses()?.let { entries[WITNESS_SET_KEY_NATIVE_SCRIPT] = it }
        createPlutusV1ScriptWitnesses()?.let { entries[WITNESS_SET_KEY_PLUTUS_V1_SCRIPT] = it }
        createDatumWitnesses()?.let { entries[WITNESS_SET_KEY_PLUTUS_DATA] = it }
        createRedeemerWitnesses()?.let { entries[WITNESS_SET_KEY_REDEEMER] = it }
        createPlutusV2ScriptWitnesses()?.let { entries[WITNESS_SET_KEY_PLUTUS_V2_SCRIPT] = it }
        createPlutusV3ScriptWitnesses()?.let { entries[WITNESS_SET_KEY_PLUTUS_V3_SCRIPT] = it }
        return CborMap(entries)
    }

    private fun createVKeyWitnesses(isFeeCalculation: Boolean): CborDataItem? {
        val rawSignatures =
            signatures
                ?.map { signature ->
                    CborArray(
                        mutableListOf(
                            CborByteString(signature.vkey.toByteArray()),
                            CborByteString(signature.sig.toByteArray()),
                        )
                    )
                }.orEmpty()

        val keySignatures =
            signingKeys
                ?.map { signingKey ->
                    CborArray(
                        mutableListOf(
                            CborByteString(signingKey.vkey.toByteArray()),
                            CborByteString(signingKey.sign(_transactionId)),
                        )
                    )
                }.orEmpty()

        val requiredSignerDummySignatures =
            if (isFeeCalculation && rawSignatures.isEmpty() && keySignatures.isEmpty()) {
                // We have no signatures. Use dummy signatures to calculate the fee.
                requiredSigners
                    ?.map { _ ->
                        CborArray(
                            mutableListOf(
                                CborByteString(ByteArray(32) { 0 }),
                                CborByteString(ByteArray(64) { 0 }),
                            )
                        )
                    }.orEmpty()
            } else {
                emptyList()
            }

        return (rawSignatures + keySignatures + requiredSignerDummySignatures).takeUnless { it.isEmpty() }?.let {
            CborArray(it.toMutableList(), cardanoEra.toSetTag())
        }
    }

    private fun createNativeScriptWitnesses(): CborDataItem? =
        nativeScripts.takeUnless { it.isNullOrEmpty() }?.let {
            CborArray(
                it.map { nativeScript -> nativeScript.toCborObject() }.toMutableList(),
                cardanoEra.toSetTag(),
            )
        }

    private fun createPlutusV1ScriptWitnesses(): CborDataItem? =
        plutusV1Scripts.takeUnless { it.isNullOrEmpty() }?.let {
            CborArray(
                it.map { plutusV1Script -> CborByteString(plutusV1Script) }.toMutableList(),
                cardanoEra.toSetTag(),
            )
        }

    private fun createPlutusV2ScriptWitnesses(): CborDataItem? =
        plutusV2Scripts.takeUnless { it.isNullOrEmpty() }?.let {
            CborArray(
                it.map { plutusV2Script -> CborByteString(plutusV2Script) }.toMutableList(),
                cardanoEra.toSetTag(),
            )
        }

    private fun createPlutusV3ScriptWitnesses(): CborDataItem? =
        plutusV3Scripts.takeUnless { it.isNullOrEmpty() }?.let {
            CborArray(
                it.map { plutusV3Script -> CborByteString(plutusV3Script) }.toMutableList(),
                cardanoEra.toSetTag(),
            )
        }

    private fun createRedeemerWitnesses(): CborDataItem? =
        redeemers.takeUnless { it.isNullOrEmpty() }?.let {
            when (cardanoEra) {
                CardanoNetworkEra.CONWAY,
                CardanoNetworkEra.DIJKSTRA,
                -> {
                    val entries = LinkedHashMap<CborDataItem, CborDataItem>(it.size)
                    it.forEach { redeemer ->
                        val (k, v) = redeemer.toConwayCborObject(maxTxExecutionMemory, maxTxExecutionSteps)
                        entries[k] = v
                    }
                    CborMap(entries)
                }

                else -> {
                    CborArray(
                        it.map { redeemer -> redeemer.toCborObject(maxTxExecutionMemory, maxTxExecutionSteps) }.toMutableList()
                    )
                }
            }
        }

    private fun createDatumWitnesses(): CborDataItem? =
        datums.takeUnless { it.isNullOrEmpty() }?.let {
            CborArray(
                it.map { plutusData -> plutusData.toCborObject() }.toMutableList(),
                cardanoEra.toSetTag(),
            )
        }

    fun loadFrom(request: TransactionBuilderRequest) {
        sourceUtxos {
            addAll(request.sourceUtxosList)
        }

        outputUtxos {
            addAll(request.outputUtxosList)
        }

        signingKeys {
            addAll(request.signingKeysList)
        }

        signatures {
            addAll(request.signaturesList)
        }

        mintTokens {
            addAll(request.mintTokensList)
        }

        referenceInputs {
            addAll(request.referenceInputsList)
        }

        nativeScripts {
            addAll(request.nativeScriptsList)
        }

        plutusV1Scripts {
            addAll(request.plutusV1ScriptsList.map { it.toByteArray() })
        }

        plutusV2Scripts {
            addAll(request.plutusV2ScriptsList.map { it.toByteArray() })
        }

        plutusV3Scripts {
            addAll(request.plutusV3ScriptsList.map { it.toByteArray() })
        }

        auxNativeScripts {
            addAll(request.auxNativeScriptsList)
        }

        auxPlutusV1Scripts {
            addAll(request.auxPlutusV1ScriptsList.map { it.toByteArray() })
        }

        auxPlutusV2Scripts {
            addAll(request.auxPlutusV2ScriptsList.map { it.toByteArray() })
        }

        auxPlutusV3Scripts {
            addAll(request.auxPlutusV3ScriptsList.map { it.toByteArray() })
        }

        collateralUtxos {
            addAll(request.collateralUtxosList)
        }

        requiredSigners {
            addAll(request.requiredSignersList.map { it.toByteArray() })
        }

        redeemers {
            addAll(request.redeemersList)
        }

        datums {
            addAll(request.datumsList)
        }

        if (request.hasChangeAddress()) {
            changeAddress = request.changeAddress
        }

        if (request.hasFee()) {
            fee = request.fee
        }

        if (request.hasTtlAbsoluteSlot()) {
            ttlAbsoluteSlot = request.ttlAbsoluteSlot
        }

        if (request.hasAuxDataHash()) {
            auxDataHash = request.auxDataHash.toByteArray()
        }

        if (request.hasValidityIntervalStart()) {
            validityIntervalStart = request.validityIntervalStart
        }

        if (request.hasScriptDataHash()) {
            scriptDataHash = request.scriptDataHash.toByteArray()
        }

        if (request.hasNetworkId()) {
            networkId = request.networkId
        }

        if (request.hasCollateralReturnAddress()) {
            collateralReturnAddress = request.collateralReturnAddress
        }

        if (request.hasCollateralReturn()) {
            collateralReturn = request.collateralReturn
        }

        if (request.hasTotalCollateral()) {
            totalCollateral = request.totalCollateral
        }

        if (request.hasTransactionMetadataCbor()) {
            transactionMetadata =
                Cbor.decodeFull(request.transactionMetadataCbor.toByteArray()) as CborMap
        }
    }

    companion object {
        suspend fun transactionBuilder(
            protocolParameters: ProtocolParams,
            cardanoEra: CardanoNetworkEra = CardanoNetworkEra.CONWAY,
            calculateTxExecutionUnits: (suspend (ByteArray) -> TxEvalResult)? = null,
            calculateReferenceScriptBytes: (suspend (Set<Utxo>) -> Long)? = null,
            calculateReferenceScriptsVersions: (suspend (Set<Utxo>) -> Set<Int>)? = null,
            block: TransactionBuilder.() -> Unit
        ): Pair<String, ByteArray> {
            val transactionBuilder = TransactionBuilder(
                protocolParameters,
                cardanoEra,
                calculateTxExecutionUnits,
                calculateReferenceScriptBytes,
                calculateReferenceScriptsVersions,
            )
            block.invoke(transactionBuilder)
            val cborBytes = transactionBuilder.build()
            return Pair(transactionBuilder.transactionId, cborBytes)
        }

        private val TX_KEY_UTXO_INPUTS by lazy { CborInteger(0L) }
        private val TX_KEY_UTXO_OUTPUTS by lazy { CborInteger(1L) }
        private val TX_KEY_FEE by lazy { CborInteger(2L) }
        private val TX_KEY_TTL by lazy { CborInteger(3L) }
        private val TX_KEY_AUX_DATA_HASH by lazy { CborInteger(7L) }
        private val TX_KEY_VALIDITY_INTERVAL_START by lazy { CborInteger(8L) }
        private val TX_KEY_MINT by lazy { CborInteger(9L) }
        private val TX_KEY_SCRIPT_DATA_HASH by lazy { CborInteger(11L) }
        private val TX_KEY_COLLATERAL_INPUTS by lazy { CborInteger(13L) }
        private val TX_KEY_REQUIRED_SIGNERS by lazy { CborInteger(14L) }
        private val TX_KEY_NETWORK_ID by lazy { CborInteger(15L) }
        private val TX_KEY_COLLATERAL_RETURN by lazy { CborInteger(16L) }
        private val TX_KEY_TOTAL_COLLATERAL by lazy { CborInteger(17L) }
        private val TX_KEY_REFERENCE_INPUTS by lazy { CborInteger(18L) }

        internal val UTXO_OUTPUT_KEY_ADDRESS by lazy { CborInteger(0L) }
        internal val UTXO_OUTPUT_KEY_AMOUNT by lazy { CborInteger(1L) }
        internal val UTXO_OUTPUT_KEY_DATUM by lazy { CborInteger(2L) }
        internal val UTXO_OUTPUT_KEY_SCRIPTREF by lazy { CborInteger(3L) }

        private val WITNESS_SET_KEY_VKEYWITNESS by lazy { CborInteger(0L) }
        private val WITNESS_SET_KEY_NATIVE_SCRIPT by lazy { CborInteger(1L) }
        private val WITNESS_SET_KEY_PLUTUS_V1_SCRIPT by lazy { CborInteger(3L) }
        private val WITNESS_SET_KEY_PLUTUS_DATA by lazy { CborInteger(4L) }
        private val WITNESS_SET_KEY_REDEEMER by lazy { CborInteger(5L) }
        private val WITNESS_SET_KEY_PLUTUS_V2_SCRIPT by lazy { CborInteger(6L) }
        private val WITNESS_SET_KEY_PLUTUS_V3_SCRIPT by lazy { CborInteger(7L) }

        private val AUX_DATA_KEY_METADATA by lazy { CborInteger(0L) }
        private val AUX_DATA_KEY_NATIVE_SCRIPT by lazy { CborInteger(1L) }
        private val AUX_DATA_KEY_PLUTUS_V1_SCRIPT by lazy { CborInteger(2L) }
        private val AUX_DATA_KEY_PLUTUS_V2_SCRIPT by lazy { CborInteger(3L) }
        private val AUX_DATA_KEY_PLUTUS_V3_SCRIPT by lazy { CborInteger(4L) }

        internal val DATUM_KEY_HASH by lazy { CborInteger(0L) }
        internal val DATUM_KEY_INLINE by lazy { CborInteger(1L) }

        internal val SCRIPT_REF_TAG by lazy { CborTag(24L) }
        internal val INLINE_DATUM_TAG by lazy { CborTag(24L) }
        internal val AUX_DATA_TAG by lazy { CborTag(259L) }

        private const val DUMMY_TX_FEE = 2000000L // 2 ada
        private const val DUMMY_TOTAL_COLLATERAL = 4000000L // 4 ada
    }
}
