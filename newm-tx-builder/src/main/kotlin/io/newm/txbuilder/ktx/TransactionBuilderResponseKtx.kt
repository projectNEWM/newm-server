package io.newm.txbuilder.ktx

import io.newm.chain.grpc.Redeemer
import io.newm.chain.grpc.TransactionBuilderResponse
import io.newm.chain.grpc.exUnits
import io.newm.chain.grpc.redeemer
import technology.westberg.kotlinx.cbor.Cbor
import technology.westberg.kotlinx.cbor.model.CborArray
import technology.westberg.kotlinx.cbor.model.CborInteger
import technology.westberg.kotlinx.cbor.model.CborMap

private val KEY_FEE: CborInteger = CborInteger(2L)
private val KEY_TOTAL_COLLATERAL = CborInteger(17L)
private val KEY_REDEEMERS: CborInteger = CborInteger(5L)
private val KEY_VALIDITY_INTERVAL_START: CborInteger = CborInteger(8L)
private val KEY_TTL: CborInteger = CborInteger(3L)

interface TxFields {
    val fee: Long
    val totalCollateral: Long
    val redeemers: List<Redeemer>
    val validityStartSlot: Long?
    val validityEndSlot: Long?
}

fun ByteArray.extractTxCborFields(): TxFields {
    val tx = Cbor.decodeFull(this) as CborArray
    val txBody = tx[0] as CborMap
    val witnessSet = tx[1] as CborMap
    return object : TxFields {
        override val fee: Long by lazy {
            (txBody[KEY_FEE] as CborInteger).longValueExact()
        }

        override val totalCollateral: Long by lazy {
            (txBody[KEY_TOTAL_COLLATERAL] as CborInteger).longValueExact()
        }

        override val validityStartSlot: Long? by lazy {
            (txBody[KEY_VALIDITY_INTERVAL_START] as? CborInteger)?.longValueExact()
        }

        override val validityEndSlot: Long? by lazy {
            (txBody[KEY_TTL] as? CborInteger)?.longValueExact()
        }

        override val redeemers: List<Redeemer> by lazy {
            when (val redeemersItem = witnessSet[KEY_REDEEMERS]) {
                is CborArray -> {
                    redeemersItem.map {
                        redeemer {
                            val redeemerArray = it as CborArray
                            tagValue = (redeemerArray[0] as CborInteger).intValueExact()
                            index = (redeemerArray[1] as CborInteger).longValueExact()
                            data = redeemerArray[2].toPlutusData()
                            exUnits = exUnits {
                                val exUnitsArray = redeemerArray[3] as CborArray
                                mem = (exUnitsArray[0] as CborInteger).longValueExact()
                                steps = (exUnitsArray[1] as CborInteger).longValueExact()
                            }
                        }
                    }
                }

                is CborMap -> {
                    redeemersItem.entries.map { (key, value) ->
                        redeemer {
                            val keyArray = key as CborArray
                            val redeemerArray = value as CborArray
                            tagValue = (keyArray[0] as CborInteger).intValueExact()
                            index = (keyArray[1] as CborInteger).longValueExact()
                            data = redeemerArray[0].toPlutusData()
                            exUnits = exUnits {
                                val exUnitsArray = redeemerArray[1] as CborArray
                                mem = (exUnitsArray[0] as CborInteger).longValueExact()
                                steps = (exUnitsArray[1] as CborInteger).longValueExact()
                            }
                        }
                    }
                }

                else -> {
                    throw IllegalStateException("Expected redeemers to be a CborArray or CborMap")
                }
            }
        }

        override fun toString(): String = "TxFields(fee=$fee, totalCollateral=$totalCollateral, validityStartSlot=$validityStartSlot, validityEndSlot=$validityEndSlot, redeemers=$redeemers)"
    }
}

fun TransactionBuilderResponse.extractFields(): TxFields = transactionCbor.toByteArray().extractTxCborFields()
