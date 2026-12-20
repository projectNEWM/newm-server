package io.newm.chain.cardano

import io.newm.chain.util.model.DecodedNativeAsset

/**
 * Canonical Cbor sort. Shorter name lengths first, then lexicographically
 */
fun List<DecodedNativeAsset>.sortedWithCanonicalCbor(): List<DecodedNativeAsset> =
    this.sortedWith { nativeAsset, other ->
        var comparison = nativeAsset.policy.compareTo(other.policy)
        if (comparison == 0) {
            comparison = nativeAsset.name.length.compareTo(other.name.length)
            if (comparison == 0) {
                comparison = nativeAsset.name.compareTo(other.name)
            }
        }
        comparison
    }
