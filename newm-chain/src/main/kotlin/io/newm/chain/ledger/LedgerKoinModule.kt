package io.newm.chain.ledger

import io.newm.chain.util.model.DecodedBlock
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import org.koin.core.qualifier.named
import org.koin.dsl.bind
import org.koin.dsl.module

val ledgerKoinModule =
    module {
        single { SubmittedTransactionCacheImpl() } bind SubmittedTransactionCache::class
        single(qualifier = named("confirmedBlockFlow")) {
            MutableSharedFlow<DecodedBlock>(
                replay = 100,
                onBufferOverflow = BufferOverflow.DROP_OLDEST
            )
        }
    }
