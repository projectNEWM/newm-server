package io.newm.txbuilder.ktx

import io.newm.chain.grpc.NativeScript
import technology.westberg.kotlinx.cbor.model.CborArray
import technology.westberg.kotlinx.cbor.model.CborByteString
import technology.westberg.kotlinx.cbor.model.CborDataItem
import technology.westberg.kotlinx.cbor.model.CborInteger

/**
 * Convert NativeScript into cbor so it can be included in a transaction.
 */
fun NativeScript.toCborObject(): CborDataItem =
    when (this.nativeScriptWrapperCase) {
        NativeScript.NativeScriptWrapperCase.NATIVE_SCRIPT_PUB_KEY -> {
            CborArray(
                mutableListOf(
                    NATIVE_SCRIPT_KEY_PUB_KEY_INDEX,
                    CborByteString(this.nativeScriptPubKey.addrKeyHash.toByteArray()),
                )
            )
        }

        NativeScript.NativeScriptWrapperCase.NATIVE_SCRIPT_ALL -> {
            CborArray(
                mutableListOf(
                    NATIVE_SCRIPT_ALL_INDEX,
                    CborArray(
                        this.nativeScriptAll.allList
                            .map { it.toCborObject() }
                            .toMutableList()
                    ),
                )
            )
        }

        NativeScript.NativeScriptWrapperCase.NATIVE_SCRIPT_ANY -> {
            CborArray(
                mutableListOf(
                    NATIVE_SCRIPT_ANY_INDEX,
                    CborArray(
                        this.nativeScriptAny.anyList
                            .map { it.toCborObject() }
                            .toMutableList()
                    ),
                )
            )
        }

        NativeScript.NativeScriptWrapperCase.NATIVE_SCRIPT_N_OF_K -> {
            CborArray(
                mutableListOf(
                    NATIVE_SCRIPT_N_OF_K_INDEX,
                    CborInteger(this.nativeScriptNOfK.n),
                    CborArray(
                        this.nativeScriptNOfK.kList
                            .map { it.toCborObject() }
                            .toMutableList()
                    ),
                )
            )
        }

        NativeScript.NativeScriptWrapperCase.NATIVE_SCRIPT_INVALID_BEFORE -> {
            CborArray(
                mutableListOf(
                    NATIVE_SCRIPT_INVALID_BEFORE_INDEX,
                    CborInteger(this.nativeScriptInvalidBefore.absoluteSlot),
                )
            )
        }

        NativeScript.NativeScriptWrapperCase.NATIVE_SCRIPT_INVALID_HEREAFTER -> {
            CborArray(
                mutableListOf(
                    NATIVE_SCRIPT_INVALID_HEREAFTER_INDEX,
                    CborInteger(this.nativeScriptInvalidHereafter.absoluteSlot),
                )
            )
        }

        else -> {
            throw IllegalArgumentException("NativeScript must have a body!")
        }
    }

private val NATIVE_SCRIPT_KEY_PUB_KEY_INDEX by lazy { CborInteger(0L) }
private val NATIVE_SCRIPT_ALL_INDEX by lazy { CborInteger(1L) }
private val NATIVE_SCRIPT_ANY_INDEX by lazy { CborInteger(2L) }
private val NATIVE_SCRIPT_N_OF_K_INDEX by lazy { CborInteger(3L) }
private val NATIVE_SCRIPT_INVALID_BEFORE_INDEX by lazy { CborInteger(4L) }
private val NATIVE_SCRIPT_INVALID_HEREAFTER_INDEX by lazy { CborInteger(5L) }
