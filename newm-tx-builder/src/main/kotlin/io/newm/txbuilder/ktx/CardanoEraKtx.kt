package io.newm.txbuilder.ktx

import io.newm.chain.util.model.CardanoNetworkEra
import technology.westberg.kotlinx.cbor.model.CborTag

fun CardanoNetworkEra.toSetTag(): CborTag? =
    when (this) {
        CardanoNetworkEra.CONWAY,
        CardanoNetworkEra.DIJKSTRA,
        -> CborTag(258L)

        else -> null
    }
