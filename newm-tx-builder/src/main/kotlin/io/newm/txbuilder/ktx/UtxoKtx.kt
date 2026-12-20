package io.newm.txbuilder.ktx

import io.newm.chain.grpc.NativeAsset
import io.newm.chain.grpc.OutputUtxo
import io.newm.chain.grpc.Utxo
import io.newm.chain.util.Bech32
import io.newm.chain.util.hexToByteArray
import io.newm.chain.util.model.CardanoNetworkEra
import io.newm.txbuilder.TransactionBuilder
import technology.westberg.kotlinx.cbor.Cbor
import technology.westberg.kotlinx.cbor.model.CborArray
import technology.westberg.kotlinx.cbor.model.CborByteString
import technology.westberg.kotlinx.cbor.model.CborDataItem
import technology.westberg.kotlinx.cbor.model.CborInteger
import technology.westberg.kotlinx.cbor.model.CborMap
import java.math.BigInteger

/**
 * Convert input utxos into cbor so it can be included in a transaction.
 */
fun Set<Utxo>.toCborObject(cardanoEra: CardanoNetworkEra): CborDataItem? {
    if (isEmpty()) {
        return null
    }
    return CborArray(
        map { sourceUtxo ->
            CborArray(
                mutableListOf(
                    CborByteString(sourceUtxo.hash.hexToByteArray()),
                    CborInteger(sourceUtxo.ix),
                )
            )
        }.toMutableList(),
        cardanoEra.toSetTag(),
    )
}

fun List<Utxo>.selectUtxos(
    @Suppress("UNUSED_PARAMETER")
    requiredLovelace: BigInteger,
    @Suppress("UNUSED_PARAMETER")
    requiredNativeAssets: List<NativeAsset> = emptyList()
): List<Utxo> {
    // FIXME: implement
    return emptyList()
}

/**
 * calculate the minUtxo based on bytes
 */
fun OutputUtxo.withMinUtxo(utxoCostPerByte: Long): OutputUtxo {
    // The constant overhead of 160 bytes accounts for the transaction input
    // and the entry in the UTxO map data structure (20 words * 8 bytes). CIP-0055
    val overheadConstant = 160L
    val cborSerializedLength =
        Cbor
            .encodeToByteArray(
                this
                    .toBuilder()
                    .setLovelace(
                        // dummy value of 5 ada to get the byte length correct
                        "5000000"
                    ).build()
                    .toCborObject()
            ).size
    val minUtxoLovelace = (overheadConstant + cborSerializedLength) * utxoCostPerByte

    val userDefinedLovelace = this.lovelace.takeUnless { it.isNullOrBlank() }?.toLong() ?: 0L
    return if (minUtxoLovelace > userDefinedLovelace) {
        this.toBuilder().setLovelace(minUtxoLovelace.toString()).build()
    } else {
        this
    }
}

/**
 * Convert an OutputUtxo to cbor for including in a transaction.
 */
fun OutputUtxo.toCborObject(): CborDataItem {
    val entries = LinkedHashMap<CborDataItem, CborDataItem>()
    entries[TransactionBuilder.UTXO_OUTPUT_KEY_ADDRESS] = CborByteString(Bech32.decode(address).bytes)
    entries[TransactionBuilder.UTXO_OUTPUT_KEY_AMOUNT] =
        if (nativeAssetsList?.isNotEmpty() == true) {
            CborArray(
                mutableListOf(
                    CborInteger(lovelace.toBigInteger()),
                    nativeAssetsList.toNativeAssetCborMap()!!,
                )
            )
        } else {
            CborInteger(lovelace.toBigInteger())
        }
    if (datumHash.isNotBlank()) {
        entries[TransactionBuilder.UTXO_OUTPUT_KEY_DATUM] =
            CborArray(
                mutableListOf(
                    TransactionBuilder.DATUM_KEY_HASH,
                    CborByteString(datumHash.hexToByteArray()),
                )
            )
    } else if (datum.isNotBlank()) {
        val datumBytes = datum.hexToByteArray()
        entries[TransactionBuilder.UTXO_OUTPUT_KEY_DATUM] =
            CborArray(
                mutableListOf(
                    TransactionBuilder.DATUM_KEY_INLINE,
                    CborByteString(datumBytes, TransactionBuilder.INLINE_DATUM_TAG),
                )
            )
    }
    if (scriptRef.isNotBlank()) {
        val scriptBytes = scriptRef.hexToByteArray()
        entries[TransactionBuilder.UTXO_OUTPUT_KEY_SCRIPTREF] =
            CborByteString(scriptBytes, TransactionBuilder.SCRIPT_REF_TAG)
    }
    return CborMap(entries)
}

fun List<Utxo>.sortByHashAndIx() =
    sortedWith { o1, o2 ->
        o1.hash.compareTo(o2.hash).let { if (it == 0) o1.ix.compareTo(o2.ix) else it }
    }
