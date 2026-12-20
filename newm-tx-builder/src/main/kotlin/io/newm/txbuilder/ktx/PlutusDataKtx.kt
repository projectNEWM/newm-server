package io.newm.txbuilder.ktx

import com.google.protobuf.kotlin.toByteString
import com.google.protobuf.kotlin.toByteStringUtf8
import io.newm.chain.grpc.PlutusData
import io.newm.chain.grpc.PlutusDataList
import io.newm.chain.grpc.PlutusDataMap
import io.newm.chain.grpc.PlutusDataMapItem
import io.newm.chain.grpc.plutusData
import io.newm.chain.util.hexToByteArray
import io.newm.chain.util.toHexString
import technology.westberg.kotlinx.cbor.Cbor
import technology.westberg.kotlinx.cbor.CborDecoderConfig
import technology.westberg.kotlinx.cbor.DuplicateMapKeyPolicy
import technology.westberg.kotlinx.cbor.model.CborArray
import technology.westberg.kotlinx.cbor.model.CborByteString
import technology.westberg.kotlinx.cbor.model.CborDataItem
import technology.westberg.kotlinx.cbor.model.CborInteger
import technology.westberg.kotlinx.cbor.model.CborMap
import technology.westberg.kotlinx.cbor.model.CborTag

private val PLUTUS_DATA_DECODER_CONFIG =
    CborDecoderConfig(duplicateMapKeyPolicy = DuplicateMapKeyPolicy.OVERWRITE_WITH_LAST)

fun String.cborHexToPlutusData(): PlutusData = Cbor.decodeFull(this.hexToByteArray(), config = PLUTUS_DATA_DECODER_CONFIG).toPlutusData(this)

/**
 * Read on-chain data back into PlutusData for monitoring addresses.
 */
fun CborDataItem.toPlutusData(cborHex: String? = null): PlutusData {
    val fields = this
    return PlutusData
        .newBuilder()
        .apply {
            cborHex?.let {
                this.cborHex = it
            }
            fields.tag?.let { tag ->
                val tagNum = tag.tagNumber.toInt()
                constr =
                    if (tagNum >= 128) {
                        tagNum - 1273
                    } else {
                        tagNum - 121
                    }
            }

            when (fields) {
                is CborInteger -> {
                    int = fields.longValueExact()
                }

                is CborByteString -> {
                    bytes = fields.toByteArray().toByteString()
                }

                is CborArray -> {
                    list =
                        PlutusDataList
                            .newBuilder()
                            .apply {
                                addAllListItem(
                                    fields.map { it.toPlutusData() }
                                )
                            }.build()
                }

                is CborMap -> {
                    map =
                        PlutusDataMap
                            .newBuilder()
                            .apply {
                                addAllMapItem(
                                    fields.entries.map { (k, v) ->
                                        PlutusDataMapItem
                                            .newBuilder()
                                            .apply {
                                                mapItemKey = k.toPlutusData()
                                                mapItemValue = v.toPlutusData()
                                            }.build()
                                    }
                                )
                            }.build()
                }

                else -> {
                    throw IllegalArgumentException(
                        "plutus_data fields must be int, bytes, array, or map!: ${
                            Cbor.encodeToByteArray(fields).toHexString()
                        }, type: ${fields.javaClass.name}, cborHex: $cborHex"
                    )
                }
            }
        }.build()
}

/**
 * Convert PlutusData into cbor for including in a transaction.
 */
fun PlutusData.toCborObject(): CborDataItem {
    // cbor hex is already defined. Just return that.
    if (this.hasCborHex() && cborHex.isNotBlank()) {
        return Cbor.decodeFull(cborHex.hexToByteArray(), config = PLUTUS_DATA_DECODER_CONFIG)
    }

    // define the correct cborTag
    val cborTag: CborTag? =
        if (this.hasConstr()) {
            val tagValue =
                if (constr >= 7) {
                    constr + 1273L
                } else {
                    constr + 121L
                }
            CborTag(tagValue)
        } else {
            null
        }

    // build the stuff from objects
    return when (this.plutusDataWrapperCase) {
        PlutusData.PlutusDataWrapperCase.MAP -> {
            val entries = LinkedHashMap<CborDataItem, CborDataItem>(this.map.mapItemCount)
            this.map.mapItemList.forEach { plutusDataMapItem ->
                entries[plutusDataMapItem.mapItemKey.toCborObject()] =
                    plutusDataMapItem.mapItemValue.toCborObject()
            }
            CborMap(entries, cborTag)
        }

        PlutusData.PlutusDataWrapperCase.LIST -> {
            CborArray(
                list.listItemList.map { it.toCborObject() }.toMutableList(),
                cborTag,
            )
        }

        PlutusData.PlutusDataWrapperCase.INT -> {
            CborInteger(int, cborTag)
        }

        PlutusData.PlutusDataWrapperCase.BYTES -> {
            val rawBytes = bytes.toByteArray()
            if (rawBytes.size > 64) {
                val chunks =
                    rawBytes
                        .asList()
                        .chunked(64)
                        .map { chunk -> CborByteString(chunk.toByteArray()) }
                        .toMutableList()
                CborByteString(
                    tag = cborTag,
                    chunked = true,
                    chunks = chunks,
                    preserveChunkedFraming = true,
                )
            } else {
                CborByteString(rawBytes, cborTag)
            }
        }

        else -> {
            throw IllegalArgumentException("PlutusData must contain one of map, list, int, or bytes!")
        }
    }
}

/**
 * Encode PlutusData directly to CBOR bytes.
 */
fun PlutusData.toCborByteArray(): ByteArray = Cbor.encodeToByteArray(toCborObject())

fun String.toPlutusData(): PlutusData = plutusData { bytes = this@toPlutusData.toByteStringUtf8() }

fun Number.toPlutusData(): PlutusData = plutusData { int = this@toPlutusData.toLong() }

fun ByteArray.toPlutusData(): PlutusData = plutusData { bytes = this@toPlutusData.toByteString() }

operator fun PlutusDataMap.get(key: PlutusData): PlutusData? = this.mapItemList.find { it.mapItemKey == key }?.mapItemValue
