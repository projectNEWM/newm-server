package io.newm.txbuilder.ktx

import io.newm.chain.grpc.Redeemer
import io.newm.chain.grpc.RedeemerTag
import io.newm.chain.util.model.TxEvalRedeemer
import technology.westberg.kotlinx.cbor.model.CborArray
import technology.westberg.kotlinx.cbor.model.CborDataItem
import technology.westberg.kotlinx.cbor.model.CborInteger

/**
 * Convert a redeemer object into conway/dijkstra map entry cbor so it can be included in a transaction.
 */
fun Redeemer.toConwayCborObject(
    dummyExUnitsMemory: Long,
    dummyExUnitsSteps: Long
): Pair<CborDataItem, CborDataItem> {
    val key =
        CborArray(
            mutableListOf(
                // redeemer tag
                CborInteger(tag.number),
                // redeemer index
                CborInteger(index),
            )
        )
    val value =
        CborArray(
            mutableListOf(
                // plutus_data
                data.toCborObject(),
                // ex_units
                if (hasExUnits()) {
                    CborArray(
                        mutableListOf(
                            CborInteger(exUnits.mem),
                            CborInteger(exUnits.steps),
                        )
                    )
                } else {
                    // Dummy exUnits since we haven't calculated them with evaluateTx() yet.
                    // We need to provide something so it uses some bytes as a placeholder and the fee
                    // calculations based on byte size can be correct.
                    CborArray(
                        mutableListOf(
                            CborInteger(dummyExUnitsMemory),
                            CborInteger(dummyExUnitsSteps),
                        )
                    )
                }
            )
        )
    return key to value
}

/**
 * Convert a redeemer object into legacy array cbor so it can be included in a transaction.
 */
fun Redeemer.toCborObject(
    dummyExUnitsMemory: Long,
    dummyExUnitsSteps: Long
): CborDataItem =
    CborArray(
        mutableListOf(
            // redeemer tag
            CborInteger(tag.number),
            // redeemer index
            CborInteger(index),
            // plutus_data
            data.toCborObject(),
            // ex_units
            if (hasExUnits()) {
                CborArray(
                    mutableListOf(
                        CborInteger(exUnits.mem),
                        CborInteger(exUnits.steps),
                    )
                )
            } else {
                // Dummy exUnits since we haven't calculated them with evaluateTx() yet.
                // We need to provide something so it uses some bytes as a placeholder and the fee
                // calculations based on byte size can be correct.
                CborArray(
                    mutableListOf(
                        CborInteger(dummyExUnitsMemory),
                        CborInteger(dummyExUnitsSteps),
                    )
                )
            }
        )
    )

/**
 * Convert evaluated redeemer tag & index into gRPC RedeemerTag and index value.
 */
fun TxEvalRedeemer.toRedeemerTagAndIndex(): Pair<RedeemerTag, Long> =
    Pair(
        when (this.tag.lowercase()) {
            "spend" -> RedeemerTag.SPEND
            "mint" -> RedeemerTag.MINT
            "certificate", "publish", "cert" -> RedeemerTag.CERT
            "withdrawal", "withdraw", "reward" -> RedeemerTag.REWARD
            else -> throw IllegalArgumentException("Unknown redeemer tag: ${this.tag}")
        },
        this.index,
    )
