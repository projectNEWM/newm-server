package io.newm.chain.util.config

import io.newm.chain.util.Constants
import io.newm.chain.util.model.ShelleyGenesisConfig

object Config {
    lateinit var genesis: ShelleyGenesisConfig
    val isMainnet: Boolean by lazy { genesis.networkMagic == Constants.NETWORK_MAGIC_MAINNET }

    lateinit var shelleyGenesisHash: String
}
