package io.newm.chain.util

import io.newm.chain.database.entity.ChainBlock
import io.newm.chain.database.entity.LedgerAsset
import io.newm.chain.database.entity.LedgerAssetMetadata
import io.newm.chain.database.entity.PaymentStakeAddress
import io.newm.chain.database.entity.RawTransaction
import io.newm.chain.database.entity.StakeDelegation
import io.newm.chain.database.entity.StakeRegistration
import io.newm.chain.model.CreatedUtxo
import io.newm.chain.model.NativeAsset
import io.newm.chain.model.SpentUtxo
import io.newm.chain.util.Constants.NFT_METADATA_KEY
import io.newm.chain.util.Constants.receiveAddressRegex
import io.newm.chain.util.config.Config
import io.newm.chain.util.model.CardanoNetworkEra
import io.newm.chain.util.model.ChainMetadata
import io.newm.chain.util.model.ChainMetadataBytes
import io.newm.chain.util.model.ChainMetadataInteger
import io.newm.chain.util.model.ChainMetadataList
import io.newm.chain.util.model.ChainMetadataMap
import io.newm.chain.util.model.ChainMetadataNull
import io.newm.chain.util.model.ChainMetadataString
import io.newm.chain.util.model.DecodedBlock
import io.newm.chain.util.model.DecodedCertificate
import io.newm.chain.util.model.DecodedTxOutput
import org.slf4j.LoggerFactory

private val log by lazy { LoggerFactory.getLogger("DbKtx") }

fun DecodedBlock.toChainBlock(): ChainBlock {
    require(this.era != CardanoNetworkEra.BYRON) { "Block is not a Praos block" }
    return ChainBlock(
        blockNumber = this.height,
        slotNumber = this.slot,
        hash = this.hash,
        prevHash = this.prevHash.orEmpty(),
        nodeVkey = this.issuerVkey,
        nodeVrfVkey = this.vrfVkey,
        blockVrf = this.blockVrf,
        blockVrfProof = this.blockVrfProof,
        etaVrf0 = this.etaVrf0,
        etaVrf1 = this.etaVrf1,
        leaderVrf0 = this.leaderVrf0,
        leaderVrf1 = this.leaderVrf1,
        blockSize = this.blockBodySize.toInt(),
        blockBodyHash = this.blockBodyHash,
        poolOpcert = this.poolOpcert,
        sequenceNumber = this.sequenceNumber,
        kesPeriod = this.kesPeriod,
        sigmaSignature = this.sigmaSignature,
        protocolMajorVersion = this.protocolVersionMajor,
        protocolMinorVersion = this.protocolVersionMinor,
        transactionDestAddresses = this.toTransactionDestAddressSet(),
        stakeDestAddresses = this.toPaymentStakeAddressSet(),
    )
}

private fun DecodedBlock.toTransactionDestAddressSet(): Set<String> {
    require(this.era != CardanoNetworkEra.BYRON) { "Block is not a Praos block" }
    return this.transactions
        .flatMap { tx ->
            tx.outputs.map { utxoOutput ->
                utxoOutput.address
            }
        }.toSet()
}

private fun DecodedBlock.toPaymentStakeAddressSet(): Set<PaymentStakeAddress> {
    require(this.era != CardanoNetworkEra.BYRON) { "Block is not a Praos block" }
    return this.transactions
        .flatMap { tx ->
            tx.outputs.toPaymentStakeAddressList()
        }.toSet()
}

private fun List<DecodedTxOutput>.toPaymentStakeAddressList() =
    this.mapNotNull { utxoOutput ->
        if (receiveAddressRegex.matches(utxoOutput.address)) {
            PaymentStakeAddress(
                receivingAddress = utxoOutput.address,
                stakeAddress = utxoOutput.address.extractStakeAddress(Config.isMainnet),
            )
        } else {
            null
        }
    }

private fun DecodedTxOutput.extractStakeAddressOrNull() =
    if (receiveAddressRegex.matches(this.address)) {
        this.address.extractStakeAddress(Config.isMainnet)
    } else {
        null
    }

fun DecodedBlock.toCreatedUtxoMap(): Map<String, Set<CreatedUtxo>> {
    require(this.era != CardanoNetworkEra.BYRON) { "Block is not a Praos block" }
    return this.transactions.associate { transaction ->
        transaction.id to
            transaction.outputs.toCreatedUtxoList(transaction.id, transaction.witnessDatums).toSet()
    }
}

fun DecodedBlock.toCreatedUtxoSet(): Set<CreatedUtxo> {
    require(this.era != CardanoNetworkEra.BYRON) { "Block is not a Praos block" }
    return this.transactions
        .flatMap { tx ->
            tx.outputs.toCreatedUtxoList(tx.id, tx.witnessDatums)
        }.toSet()
}

fun List<DecodedTxOutput>.toCreatedUtxoList(
    txId: String,
    datumsMap: Map<String, String>
) = this.mapIndexed { index, utxoOutput ->
    // Save off credential to txid mapping
    val credentials =
        if (utxoOutput.address.startsWith("addr")) {
            try {
                utxoOutput.address.extractCredentials()
            } catch (e: Throwable) {
                null
            }
        } else {
            null
        }

    val (datumHash, isInlineDatum) =
        utxoOutput.datumHash?.let { it to false } ?: utxoOutput.inlineDatumCborHex?.let { datum ->
            Blake2b.hash256(datum.hexToByteArray()).toHexString() to true
        } ?: (null to null)
    val datum =
        datumsMap[datumHash] ?: if (datumHash != utxoOutput.inlineDatumCborHex) {
            utxoOutput.inlineDatumCborHex
        } else {
            null
        }

    if (datum != null && datum == datumHash) {
        log.warn("Datum hash is the same as the datum itself: utxoOutput: $utxoOutput, datumsMap: $datumsMap")
    }

    CreatedUtxo(
        address = utxoOutput.address,
        addressType = utxoOutput.address.addressType(),
        stakeAddress = utxoOutput.extractStakeAddressOrNull(),
        hash = txId,
        ix = index.toLong(),
        lovelace = utxoOutput.lovelace,
        datumHash = datumHash,
        datum = datum,
        isInlineDatum = isInlineDatum,
        scriptRef =
            if (utxoOutput.scriptRefVersion == 2 || utxoOutput.scriptRefVersion == 3) {
                utxoOutput.scriptRefCborHex
            } else {
                null
            },
        scriptRefVersion = utxoOutput.scriptRefVersion,
        nativeAssets =
            utxoOutput.nativeAssets.map { asset ->
                NativeAsset(
                    policy = asset.policy,
                    name = asset.name,
                    amount = asset.amount,
                )
            },
        cbor = null,
        paymentCred = credentials?.first,
        stakeCred = credentials?.second,
    )
}

fun DecodedBlock.toSpentUtxoMap(): Map<String, Set<SpentUtxo>> {
    require(this.era != CardanoNetworkEra.BYRON) { "Block is not a Praos block" }
    return this.transactions.associate { transaction ->
        transaction.id to
            transaction.inputs
                .map { utxoInput ->
                    SpentUtxo(
                        transactionSpent = transaction.id,
                        hash = utxoInput.txId,
                        ix = utxoInput.index,
                    )
                }.toSet()
    }
}

fun DecodedBlock.toSpentUtxoSet(): Set<SpentUtxo> {
    require(this.era != CardanoNetworkEra.BYRON) { "Block is not a Praos block" }
    return this.transactions
        .flatMap { tx ->
            tx.inputs.map { utxoInput ->
                SpentUtxo(
                    transactionSpent = tx.id,
                    hash = utxoInput.txId,
                    ix = utxoInput.index,
                )
            }
        }.toSet()
}

fun DecodedBlock.toStakeRegistrationList(): List<StakeRegistration> {
    require(this.era != CardanoNetworkEra.BYRON) { "Block is not a Praos block" }
    return this.transactions.flatMapIndexed { txIndex, transaction ->
        transaction.certificates.mapIndexedNotNull { certIndex, certificate ->
            certificate.toStakeRegistrationOrNull(this.slot, txIndex, certIndex)
        }
    }
}

private fun DecodedCertificate.toStakeRegistrationOrNull(
    slot: Long,
    txIndex: Int,
    certIndex: Int
): StakeRegistration? =
    when {
        (type == 0 || type == 7) && !stakeKeyHash.isNullOrBlank() -> {
            StakeRegistration(
                slot = slot,
                txIndex = txIndex,
                certIndex = certIndex,
                stakeAddress = stakeKeyHash!!.credentialToStakeAddress(),
            )
        }

        else -> {
            null
        }
    }

private fun String.credentialToStakeAddress(): String =
    if (Config.isMainnet) {
        Bech32.encode(
            "stake",
            ByteArray(1) { Constants.STAKE_ADDRESS_KEY_PREFIX_MAINNET } + this.hexToByteArray()
        )
    } else {
        Bech32.encode(
            "stake_test",
            ByteArray(1) { Constants.STAKE_ADDRESS_KEY_PREFIX_TESTNET } + this.hexToByteArray()
        )
    }

fun DecodedBlock.toStakeDelegationList(epoch: Long): List<StakeDelegation> {
    require(this.era != CardanoNetworkEra.BYRON) { "Block is not a Praos block" }
    return this.transactions.flatMap { transaction ->
        transaction.certificates.mapNotNull { certificate ->
            certificate.toStakeDelegationOrNull(this.height, epoch)
        }
    }
}

fun DecodedBlock.toLedgerAssets(): List<LedgerAsset> {
    require(this.era != CardanoNetworkEra.BYRON) { "Block is not a Praos block" }
    return this.transactions.flatMap { transaction ->
        transaction.mint.map { asset ->
            LedgerAsset(
                policy = asset.policy,
                name = asset.name,
                supply = asset.amount,
                txId = transaction.id,
            )
        }
    }
}

fun DecodedBlock.toAssetMetadataList(ledgerAssets: List<LedgerAsset>): List<LedgerAssetMetadata> {
    require(this.era != CardanoNetworkEra.BYRON) { "Block is not a Praos block" }
    return this.transactions.flatMap { transaction ->
        val assetMetadatas = transaction.metadata[NFT_METADATA_KEY] as? ChainMetadataMap
        assetMetadatas.extractAssetMetadata(ledgerAssets)
    }
}

fun ChainMetadataMap?.extractAssetMetadata(ledgerAssets: List<LedgerAsset>): List<LedgerAssetMetadata> =
    this
        ?.entries
        ?.flatMap { (policyIdKey, assetMetadataValue) ->
            val policyId =
                when (policyIdKey) {
                    is ChainMetadataString -> policyIdKey.value
                    is ChainMetadataBytes -> policyIdKey.value.toHexString()
                    else -> null
                }
            policyId
                ?.let {
                    (assetMetadataValue as? ChainMetadataMap)
                        ?.let { assetMetadataMap ->
                            assetMetadataMap.entries.flatMap { (nameMetadataValue, detailsMetadataValue) ->
                                val name =
                                    when (nameMetadataValue) {
                                        is ChainMetadataString -> nameMetadataValue.value
                                        is ChainMetadataBytes -> nameMetadataValue.value.toHexString()
                                        else -> null
                                    }
                                name
                                    ?.let {
                                        val hexName = it.toByteArray().toHexString()
                                        val ledgerAsset =
                                            ledgerAssets.find { asset ->
                                                asset.policy == policyId &&
                                                    (asset.name == hexName || asset.name == it)
                                            }

                                        ledgerAsset
                                            ?.let {
                                                (detailsMetadataValue as? ChainMetadataMap)
                                                    ?.entries
                                                    ?.mapNotNull { (keyMetadataValue, valueMetadataValue) ->
                                                        buildAssetMetadata(
                                                            it.id!!,
                                                            keyMetadataValue,
                                                            valueMetadataValue,
                                                            0
                                                        )
                                                    }
                                            }.orEmpty()
                                    }.orEmpty()
                            }
                        }.orEmpty()
                }.orEmpty()
        }.orEmpty()

private fun buildAssetMetadata(
    assetId: Long,
    keyMetadataValue: ChainMetadata,
    valueMetadataValue: ChainMetadata,
    nestLevel: Int
): LedgerAssetMetadata? {
    val (key, keyType) =
        when (keyMetadataValue) {
            is ChainMetadataString -> Pair(keyMetadataValue.value, "string")
            is ChainMetadataBytes -> Pair(keyMetadataValue.value.toHexString(), "bytestring")
            is ChainMetadataInteger -> Pair(keyMetadataValue.value.toString(), "integer")
            else -> return null // ignore maps or lists for keys
        }

    val (value, valueType) =
        when (valueMetadataValue) {
            is ChainMetadataString -> Pair(valueMetadataValue.value, "string")
            is ChainMetadataBytes -> Pair(valueMetadataValue.value.toHexString(), "bytestring")
            is ChainMetadataInteger -> Pair(valueMetadataValue.value.toString(), "integer")
            is ChainMetadataList -> Pair("", "array")
            is ChainMetadataMap -> Pair("", "map")
            ChainMetadataNull -> Pair("", "null")
        }

    return LedgerAssetMetadata(
        assetId = assetId,
        keyType = keyType,
        key = key,
        valueType = valueType,
        value = value,
        nestLevel = nestLevel,
        children =
            when (valueType) {
                "array" -> {
                    (valueMetadataValue as ChainMetadataList).items.mapNotNull { subValueMetadata ->
                        buildAssetMetadata(assetId, keyMetadataValue, subValueMetadata, nestLevel + 1)
                    }
                }

                "map" -> {
                    (valueMetadataValue as ChainMetadataMap).entries.mapNotNull { (subKeyMetadata, subValueMetadata) ->
                        buildAssetMetadata(assetId, subKeyMetadata, subValueMetadata, nestLevel + 1)
                    }
                }

                else -> {
                    emptyList()
                }
            }
    )
}

fun DecodedBlock.toRawTransactionList(): List<RawTransaction> {
    require(this.era != CardanoNetworkEra.BYRON) { "Block is not a Praos block" }
    return this.transactions.map { transaction ->
        RawTransaction(
            blockNumber = this.height,
            slotNumber = this.slot,
            blockSize = this.blockBodySize.toInt(),
            blockBodyHash = this.blockBodyHash,
            protocolVersionMajor = this.protocolVersionMajor,
            protocolVersionMinor = this.protocolVersionMinor,
            txId = transaction.id,
            tx = transaction.rawCbor ?: ByteArray(0),
        )
    }
}

private fun DecodedCertificate.toStakeDelegationOrNull(
    blockNumber: Long,
    epoch: Long
): StakeDelegation? =
    when {
        !poolId.isNullOrBlank() && !stakeKeyHash.isNullOrBlank() -> {
            StakeDelegation(
                blockNumber = blockNumber,
                stakeAddress = stakeKeyHash!!.credentialToStakeAddress(),
                poolId = poolId!!,
                epoch = epoch,
            )
        }

        else -> {
            null
        }
    }
