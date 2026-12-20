package io.newm.txbuilder.ktx

import technology.westberg.kotlinx.cbor.model.CborArray
import technology.westberg.kotlinx.cbor.model.CborDataItem
import technology.westberg.kotlinx.cbor.model.CborInteger
import technology.westberg.kotlinx.cbor.model.CborMap

/**
 * Convert Plutus cost model values into a CBOR map for scriptDataHash calculation.
 */
fun List<Long>.toCborObject(plutusLanguageKey: PlutusLanguageKey): CborDataItem {
    val map = LinkedHashMap<CborDataItem, CborDataItem>(1)
    map[plutusLanguageKey.key] = CborArray(this.map { CborInteger(it) }.toMutableList())
    return CborMap(map)
}

enum class PlutusLanguageKey(
    val key: CborInteger
) {
    PLUTUSV1(CborInteger(0L)),
    PLUTUSV2(CborInteger(1L)),
    PLUTUSV3(CborInteger(2L))
}
