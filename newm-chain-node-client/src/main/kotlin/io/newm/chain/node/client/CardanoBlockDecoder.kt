package io.newm.chain.node.client

import io.newm.chain.util.Blake2b
import io.newm.chain.util.model.CardanoNetworkEra
import io.newm.chain.util.model.ChainMetadata
import io.newm.chain.util.model.ChainMetadataBytes
import io.newm.chain.util.model.ChainMetadataInteger
import io.newm.chain.util.model.ChainMetadataList
import io.newm.chain.util.model.ChainMetadataMap
import io.newm.chain.util.model.ChainMetadataNull
import io.newm.chain.util.model.ChainMetadataString
import io.newm.chain.util.model.DecodedBlock
import io.newm.chain.util.model.DecodedNativeAsset
import io.newm.chain.util.model.DecodedRedeemer
import io.newm.chain.util.model.DecodedTransaction
import io.newm.chain.util.model.DecodedTxInput
import io.newm.chain.util.model.DecodedTxOutput
import io.newm.chain.util.toHexString
import technology.westberg.kotlinx.cbor.Cbor
import technology.westberg.kotlinx.cbor.cardano.CardanoEra
import technology.westberg.kotlinx.cbor.cardano.KeepRaw
import technology.westberg.kotlinx.cbor.cardano.ledger.ByronBlockHeader
import technology.westberg.kotlinx.cbor.cardano.ledger.CardanoTransaction
import technology.westberg.kotlinx.cbor.cardano.ledger.CardanoTransactionReader
import technology.westberg.kotlinx.cbor.cardano.ledger.CardanoTxOutput
import technology.westberg.kotlinx.cbor.cardano.ledger.DatumOption
import technology.westberg.kotlinx.cbor.cardano.ledger.ShelleyFamilyBlockHeader
import technology.westberg.kotlinx.cbor.model.CborArray
import technology.westberg.kotlinx.cbor.model.CborByteString
import technology.westberg.kotlinx.cbor.model.CborDataItem
import technology.westberg.kotlinx.cbor.model.CborInteger
import technology.westberg.kotlinx.cbor.model.CborMap
import technology.westberg.kotlinx.cbor.model.CborTextString
import utxorpc.v1.cardano.Cardano.Block
import utxorpc.v1.cardano.Cardano.BlockHeader
import utxorpc.v1.cardano.Cardano.Datum
import utxorpc.v1.cardano.Cardano.Script
import utxorpc.v1.cardano.Cardano.Tx
import utxorpc.v1.cardano.Cardano.TxOutput
import utxorpc.v1.sync.Sync.AnyChainBlock
import java.math.BigInteger

object CardanoBlockDecoder {
    fun decode(anyBlock: AnyChainBlock): DecodedBlock {
        val nativeBytes = anyBlock.nativeBytes.toByteArray()
        if (nativeBytes.isNotEmpty()) {
            return decodeNativeCbor(
                nativeBytes = nativeBytes,
                parsedHeader = if (anyBlock.hasCardano() && anyBlock.cardano.hasHeader()) anyBlock.cardano.header else null,
            )
        }
        if (anyBlock.hasCardano()) {
            return decodeParsedBlock(anyBlock.cardano)
        }
        throw IllegalArgumentException("AnyChainBlock has neither native_bytes nor parsed cardano block")
    }

    fun decodeNativeCbor(
        nativeBytes: ByteArray,
        parsedHeader: BlockHeader? = null,
    ): DecodedBlock {
        val outer = Cbor.decodeFull(nativeBytes)
        val (era, unwrappedBlockArray) = unwrapBlockArray(outer)

        if (era == CardanoEra.BYRON) {
            val headerItem = unwrappedBlockArray[0]
            val isEbb = (unwrappedBlockArray.size == 3)
            val byronHeader = ByronBlockHeader.fromDataItem(headerItem, isEpochBoundary = isEbb)
            val blockHash =
                parsedHeader
                    ?.hash
                    ?.toByteArray()
                    ?.takeIf { it.isNotEmpty() }
                    ?.toHexString()
                    ?: Blake2b.hash256(Cbor.encodeToByteArray(headerItem)).toHexString()
            return DecodedBlock(
                era = CardanoNetworkEra.BYRON,
                height = parsedHeader?.height ?: byronHeader.chainDifficulty,
                slot = parsedHeader?.slot ?: byronHeader.slotOrBoundaryIndex,
                hash = blockHash,
                prevHash = byronHeader.prevBlockHash().toHexString(),
                transactions = emptyList(),
            )
        }

        val headerItem = unwrappedBlockArray[0]
        val header = ShelleyFamilyBlockHeader.fromDataItem(headerItem, era)
        val headerBody = header.headerBody.value
        val blockHash =
            parsedHeader
                ?.hash
                ?.toByteArray()
                ?.takeIf { it.isNotEmpty() }
                ?.toHexString()
                ?: Blake2b.hash256(Cbor.encodeToByteArray(headerItem)).toHexString()

        val cardanoTxs = CardanoTransactionReader.decodeBlockTransactions(nativeBytes, era)
        val decodedTxs = cardanoTxs.map(::decodeCardanoTransaction)

        return DecodedBlock(
            era = era.toDomainEra(),
            height = parsedHeader?.height?.takeIf { it > 0L } ?: headerBody.blockNumber,
            slot = parsedHeader?.slot?.takeIf { it > 0L } ?: headerBody.slot,
            hash = blockHash,
            prevHash = headerBody.prevHash()?.toHexString(),
            issuerVkey = headerBody.issuerVkey().toHexString(),
            vrfVkey = headerBody.vrfVkey().toHexString(),
            blockBodySize = headerBody.blockBodySize,
            protocolVersionMajor = headerBody.protocolMajor,
            protocolVersionMinor = headerBody.protocolMinor,
            transactions = decodedTxs,
        )
    }

    private fun decodeCardanoTransaction(tx: CardanoTransaction): DecodedTransaction {
        val txBodyKeepRaw = tx.body
        val txId = Blake2b.hash256(txBodyKeepRaw.rawBytes()).toHexString()
        val body = txBodyKeepRaw.value

        val inputs =
            body.inputs.map { input ->
                DecodedTxInput(txId = input.txHash().toHexString(), index = input.index)
            }
        val collateralInputs =
            body.collateralInputs
                ?.map { input ->
                    DecodedTxInput(txId = input.txHash().toHexString(), index = input.index)
                }.orEmpty()
        val referenceInputs =
            body.referenceInputs
                ?.map { input ->
                    DecodedTxInput(txId = input.txHash().toHexString(), index = input.index)
                }.orEmpty()

        val outputs = body.outputs.map(::decodeCardanoTxOutput)

        val collateralReturn =
            body.rawFields[16L]?.let { colRetItem ->
                decodeCardanoTxOutput(CardanoTxOutput.fromDataItem(colRetItem, tx.era))
            }

        val mintAssets =
            body.mint
                ?.policies
                ?.flatMap { (policyId, assets) ->
                    assets.map { (assetName, qty) ->
                        DecodedNativeAsset(
                            policy = policyId,
                            name = assetName,
                            amount = BigInteger.valueOf(qty),
                        )
                    }
                }.orEmpty()

        val witnessDatums = mutableMapOf<String, String>()
        tx.witnessSet.rawPlutusData.forEach { rawDatum ->
            val rawBytes = rawDatum.rawBytes()
            val hash = Blake2b.hash256(rawBytes).toHexString()
            witnessDatums[hash] = rawBytes.toHexString()
        }
        if (witnessDatums.isEmpty()) {
            tx.witnessSet.plutusData?.forEach { datum ->
                val rawBytes = datum.encodeToByteArray()
                val hash = Blake2b.hash256(rawBytes).toHexString()
                witnessDatums[hash] = rawBytes.toHexString()
            }
        }

        val redeemers =
            tx.witnessSet.redeemers.map { redeemer ->
                DecodedRedeemer(
                    tag = redeemer.tag.name.lowercase(),
                    index = redeemer.index,
                    dataCborHex = redeemer.data.encodeToByteArray().toHexString(),
                    memory = redeemer.exUnits.mem,
                    steps = redeemer.exUnits.steps,
                )
            }

        val metadataMap = mutableMapOf<String, ChainMetadata>()
        tx.auxiliaryData?.value?.metadata?.forEach { (k, v) ->
            val label =
                when (k) {
                    is CborInteger -> k.value.toString()
                    is CborTextString -> k.value
                    else -> k.toString()
                }
            metadataMap[label] = cborDataItemToMetadata(v)
        }

        return DecodedTransaction(
            id = txId,
            inputs = inputs,
            collateralInputs = collateralInputs,
            referenceInputs = referenceInputs,
            outputs = outputs,
            collateralReturn = collateralReturn,
            fee = body.fee,
            ttl = body.ttl,
            validityIntervalStart = body.validityIntervalStart,
            mint = mintAssets,
            witnessDatums = witnessDatums,
            redeemers = redeemers,
            metadata = metadataMap,
            isValid = tx.isValid,
            rawCbor = null,
        )
    }

    private fun decodeCardanoTxOutput(output: CardanoTxOutput): DecodedTxOutput {
        val address = UtxoRpcMappers.encodeAddressBytes(output.address())
        val nativeAssets =
            output.typedMultiAsset
                ?.policies
                ?.flatMap { (policyId, assets) ->
                    assets.map { (assetName, qty) ->
                        DecodedNativeAsset(
                            policy = policyId,
                            name = assetName,
                            amount = qty,
                        )
                    }
                }.orEmpty()

        var datumHash: String? = null
        var inlineDatumCborHex: String? = null
        when (val datumOpt = output.datumOption) {
            is DatumOption.Hash -> {
                datumHash = datumOpt.hash().toHexString()
            }

            is DatumOption.Inline -> {
                inlineDatumCborHex = datumOpt.data.rawBytes().toHexString()
            }

            null -> {}
        }

        var scriptRefCborHex: String? = null
        var scriptRefVersion: Int? = null
        output.scriptRef?.let { rawScriptRef ->
            scriptRefCborHex = rawScriptRef.rawBytes().toHexString()
            val item = rawScriptRef.value
            if (item is CborArray && item.size >= 2 && item[0] is CborInteger) {
                scriptRefVersion = (item[0] as CborInteger).intValueExact()
            }
        }

        return DecodedTxOutput(
            address = address,
            lovelace = output.lovelace,
            nativeAssets = nativeAssets,
            datumHash = datumHash,
            inlineDatumCborHex = inlineDatumCborHex,
            scriptRefCborHex = scriptRefCborHex,
            scriptRefVersion = scriptRefVersion,
        )
    }

    fun decodeParsedBlock(block: Block): DecodedBlock {
        val header = block.header
        val txs = block.body.txList.map(::decodeParsedTx)
        return DecodedBlock(
            era = CardanoNetworkEra.CONWAY,
            height = header.height,
            slot = header.slot,
            hash = header.hash.toByteArray().toHexString(),
            prevHash = null,
            transactions = txs,
        )
    }

    private fun decodeParsedTx(tx: Tx): DecodedTransaction {
        val common = tx.common
        val txId = common.hash.toByteArray().toHexString()
        val inputs =
            common.inputsList.map { input ->
                DecodedTxInput(
                    txId = input.txHash.toByteArray().toHexString(),
                    index = input.outputIndex.toLong(),
                )
            }
        val collateralInputs =
            if (tx.hasCollateral()) {
                tx.collateral.collateralList.map { input ->
                    DecodedTxInput(
                        txId = input.txHash.toByteArray().toHexString(),
                        index = input.outputIndex.toLong(),
                    )
                }
            } else {
                emptyList()
            }
        val referenceInputs =
            common.referenceInputsList.map { input ->
                DecodedTxInput(
                    txId = input.txHash.toByteArray().toHexString(),
                    index = input.outputIndex.toLong(),
                )
            }
        val outputs = common.outputsList.map(::decodeParsedTxOutput)
        val collateralReturn =
            if (tx.hasCollateral() && tx.collateral.hasCollateralReturn()) {
                decodeParsedTxOutput(tx.collateral.collateralReturn)
            } else {
                null
            }
        val mintAssets =
            common.mintList.flatMap { multiAsset ->
                val policyHex = multiAsset.policyId.toByteArray().toHexString()
                multiAsset.assetsList.map { asset ->
                    DecodedNativeAsset(
                        policy = policyHex,
                        name = asset.name.toByteArray().toHexString(),
                        amount = UtxoRpcMappers.bigIntToBigInteger(asset.quantity),
                    )
                }
            }

        val witnessDatums = mutableMapOf<String, String>()

        val redeemers =
            if (common.hasWitnesses()) {
                common.witnesses.redeemersList.map { redeemer ->
                    DecodedRedeemer(
                        tag = UtxoRpcMappers.redeemerPurposeToTag(redeemer.purpose),
                        index = redeemer.index.toLong(),
                        dataCborHex = redeemer.originalCbor.toByteArray().toHexString(),
                        memory = redeemer.exUnits.memory,
                        steps = redeemer.exUnits.steps,
                    )
                }
            } else {
                emptyList()
            }

        val metadataMap = mutableMapOf<String, ChainMetadata>()
        if (common.hasAuxiliary()) {
            common.auxiliary.metadataList.forEach { entry ->
                metadataMap[entry.label.toString()] = UtxoRpcMappers.toChainMetadata(entry.value)
            }
        }

        val validityStart = if (common.hasValidity() && common.validity.start > 0L) common.validity.start else null
        val ttl = if (common.hasValidity() && common.validity.ttl > 0L) common.validity.ttl else null

        return DecodedTransaction(
            id = txId,
            inputs = inputs,
            collateralInputs = collateralInputs,
            referenceInputs = referenceInputs,
            outputs = outputs,
            collateralReturn = collateralReturn,
            fee = UtxoRpcMappers.bigIntToBigInteger(tx.fee),
            ttl = ttl,
            validityIntervalStart = validityStart,
            mint = mintAssets,
            witnessDatums = witnessDatums,
            redeemers = redeemers,
            metadata = metadataMap,
            isValid = tx.successful,
        )
    }

    private fun decodeParsedTxOutput(output: TxOutput): DecodedTxOutput {
        val address = UtxoRpcMappers.encodeAddressBytes(output.address.toByteArray())
        val nativeAssets =
            output.assetsList.flatMap { multiAsset ->
                val policyHex = multiAsset.policyId.toByteArray().toHexString()
                multiAsset.assetsList.map { asset ->
                    DecodedNativeAsset(
                        policy = policyHex,
                        name = asset.name.toByteArray().toHexString(),
                        amount = UtxoRpcMappers.bigIntToBigInteger(asset.quantity),
                    )
                }
            }
        var datumHash: String? = null
        var inlineDatumCborHex: String? = null
        if (output.hasDatum()) {
            val datum: Datum = output.datum
            val originalCbor = datum.originalCbor.toByteArray()
            if (originalCbor.isNotEmpty()) {
                inlineDatumCborHex = originalCbor.toHexString()
            } else if (!datum.hash.isEmpty) {
                datumHash = datum.hash.toByteArray().toHexString()
            }
        }

        var scriptRefCborHex: String? = null
        var scriptRefVersion: Int? = null
        if (output.hasScript()) {
            val script: Script = output.script
            when (script.scriptCase) {
                Script.ScriptCase.NATIVE -> {
                    scriptRefVersion = 0
                }

                Script.ScriptCase.PLUTUS_V1 -> {
                    scriptRefVersion = 1
                    scriptRefCborHex = script.plutusV1.toByteArray().toHexString()
                }

                Script.ScriptCase.PLUTUS_V2 -> {
                    scriptRefVersion = 2
                    scriptRefCborHex = script.plutusV2.toByteArray().toHexString()
                }

                Script.ScriptCase.PLUTUS_V3 -> {
                    scriptRefVersion = 3
                    scriptRefCborHex = script.plutusV3.toByteArray().toHexString()
                }

                Script.ScriptCase.PLUTUS_V4 -> {
                    scriptRefVersion = 4
                    scriptRefCborHex = script.plutusV4.toByteArray().toHexString()
                }

                Script.ScriptCase.SCRIPT_NOT_SET, null -> {}
            }
        }

        return DecodedTxOutput(
            address = address,
            lovelace = UtxoRpcMappers.bigIntToBigInteger(output.coin),
            nativeAssets = nativeAssets,
            datumHash = datumHash,
            inlineDatumCborHex = inlineDatumCborHex,
            scriptRefCborHex = scriptRefCborHex,
            scriptRefVersion = scriptRefVersion,
        )
    }

    private fun unwrapBlockArray(item: CborDataItem): Pair<CardanoEra, CborArray> {
        var current = item
        // Unwrap Tag 24 embedded CBOR if present
        while (current is CborByteString && current.tag?.tagNumber == 24L) {
            current = Cbor.decodeFull(current.toByteArray())
        }
        val arr = current as? CborArray ?: throw IllegalArgumentException("Expected CBOR array for Cardano block, got $current")
        // HFC envelope: [eraTag, block]
        if (arr.size == 2 && arr[0] is CborInteger) {
            val eraTag = (arr[0] as CborInteger).intValueExact()
            val era = hfcTagToEra(eraTag)
            var inner = arr[1]
            while (inner is CborByteString && inner.tag?.tagNumber == 24L) {
                inner = Cbor.decodeFull(inner.toByteArray())
            }
            val innerArr = inner as? CborArray ?: throw IllegalArgumentException("Expected CBOR array inside HFC block envelope")
            // Check for nested [eraTag, block] (e.g. BlockFetch [4, #6.24([hfc_tag, block])])
            if (innerArr.size == 2 && innerArr[0] is CborInteger) {
                return unwrapBlockArray(innerArr)
            }
            return era to innerArr
        }
        val inferredEra =
            when (arr.size) {
                2 -> CardanoEra.DIJKSTRA
                5 -> CardanoEra.CONWAY
                4 -> CardanoEra.MARY
                3 -> CardanoEra.BYRON
                else -> CardanoEra.CONWAY
            }
        return inferredEra to arr
    }

    private fun hfcTagToEra(tag: Int): CardanoEra =
        when (tag) {
            0, 1 -> CardanoEra.BYRON
            2 -> CardanoEra.SHELLEY
            3 -> CardanoEra.ALLEGRA
            4 -> CardanoEra.MARY
            5 -> CardanoEra.ALONZO
            6 -> CardanoEra.BABBAGE
            7 -> CardanoEra.CONWAY
            8 -> CardanoEra.DIJKSTRA
            else -> CardanoEra.CONWAY
        }

    private fun CardanoEra.toDomainEra(): CardanoNetworkEra =
        when (this) {
            CardanoEra.BYRON -> CardanoNetworkEra.BYRON
            CardanoEra.SHELLEY -> CardanoNetworkEra.SHELLEY
            CardanoEra.ALLEGRA -> CardanoNetworkEra.ALLEGRA
            CardanoEra.MARY -> CardanoNetworkEra.MARY
            CardanoEra.ALONZO -> CardanoNetworkEra.ALONZO
            CardanoEra.BABBAGE -> CardanoNetworkEra.BABBAGE
            CardanoEra.CONWAY -> CardanoNetworkEra.CONWAY
            CardanoEra.DIJKSTRA -> CardanoNetworkEra.DIJKSTRA
        }

    internal fun cborDataItemToMetadata(item: CborDataItem): ChainMetadata =
        when (item) {
            is CborMap -> {
                ChainMetadataMap(
                    item.entries.associate { (k, v) ->
                        cborDataItemToMetadata(k) to cborDataItemToMetadata(v)
                    }
                )
            }

            is CborArray -> {
                ChainMetadataList(item.map(::cborDataItemToMetadata))
            }

            is CborTextString -> {
                ChainMetadataString(item.value)
            }

            is CborInteger -> {
                ChainMetadataInteger(item.value)
            }

            is CborByteString -> {
                ChainMetadataBytes(item.toByteArray())
            }

            else -> {
                ChainMetadataNull
            }
        }
}
