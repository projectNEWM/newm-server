package io.newm.chain.daemon

import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.server.application.ApplicationEnvironment
import io.newm.chain.util.getEpochSecondAtSlot
import io.newm.chain.util.config.Config
import io.newm.chain.database.entity.MonitoredAddressChain
import io.newm.chain.database.repository.ChainRepository
import io.newm.chain.database.repository.LedgerRepository
import io.newm.chain.database.table.AddressTxLogTable
import io.newm.chain.grpc.MonitorAddressResponse
import io.newm.chain.grpc.NativeAsset
import io.newm.chain.grpc.RedeemerTag
import io.newm.chain.grpc.Utxo
import io.newm.chain.grpc.exUnits
import io.newm.chain.grpc.redeemer
import io.newm.chain.logging.captureToSentry
import io.newm.chain.util.client.ChainSyncClient
import io.newm.chain.util.client.LedgerQueryClient
import io.newm.chain.util.model.ChainPoint
import io.newm.chain.util.model.ChainSyncEvent
import io.newm.chain.util.model.DecodedBlock
import io.newm.chain.util.toCreatedUtxoMap
import io.newm.chain.util.toSpentUtxoMap
import io.newm.shared.daemon.Daemon
import io.newm.shared.koin.inject
import io.newm.txbuilder.ktx.cborHexToPlutusData
import java.io.ByteArrayOutputStream
import java.time.Instant
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.system.measureTimeMillis
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greaterEq
import org.jetbrains.exposed.v1.jdbc.batchInsert
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction

class MonitorAddressDaemon(
    private val environment: ApplicationEnvironment,
    private val chainRepository: ChainRepository,
    private val ledgerRepository: LedgerRepository,
    private val chainSyncClient: ChainSyncClient,
    private val ledgerQueryClient: LedgerQueryClient,
    private val monitorAddress: String,
) : Daemon {
    override val log = KotlinLogging.logger("Monitor(${monitorAddress.take(15)}...)")
    private val maxCatchupBlockBufferSize by lazy {
        environment.config
            .propertyOrNull("newmchain.maxCatchupBlockBufferSize")
            ?.getString()
            ?.toIntOrNull()
            ?.takeIf { it > 0 }
            ?: DEFAULT_MAX_CATCHUP_BLOCK_BUFFER_SIZE
    }
    private val blockDaemon by inject<BlockDaemon>()
    private val rollForwardFlow =
        MutableSharedFlow<ChainSyncEvent.RollForward>(
            replay = 0,
            extraBufferCapacity = 0,
            onBufferOverflow = BufferOverflow.SUSPEND
        )
    private var blockBufferSize = 1
    private val blockBuffer: MutableList<DecodedBlock> = mutableListOf()

    private var tipBlockHeight = 0L

    private var isTipReached = false

    override fun start() {
        log.info { "starting..." }
        startCheckSyncMode()
        startProcessBlock()
        startChainSync()
        log.info { "startup complete." }
    }

    override fun shutdown() {
        log.info { "shutdown complete." }
    }

    private fun startCheckSyncMode() {
        val pointDetailList = chainRepository.getFindIntersectPairsAddressChain(monitorAddress)
        if (pointDetailList.size == 1 && pointDetailList[0].slot < 0L) {
            // we're already on the tip for this particular address, so we don't need to sync from a different point
            // than the normal blockdaemon.
            log.info { "Use BlockDaemon to sync blockchain." }
            isTipReached = true
        }
    }

    private fun startChainSync() {
        if (isTipReached) {
            return
        }
        launch {
            // Fetch network genesis information
            var genesisBackoffMs = INITIAL_BACKOFF_MILLIS
            while (true) {
                try {
                    fetchNetworkInfo()
                    break
                } catch (e: Throwable) {
                    log.warn(e) { "Error querying genesis config from cardano-node gRPC!" }
                    log.info { "Wait ${genesisBackoffMs / 1000L} seconds to retry..." }
                    delay(genesisBackoffMs)
                    genesisBackoffMs = min(genesisBackoffMs * 2L, MAX_BACKOFF_MILLIS)
                }
            }

            var syncBackoffMs = INITIAL_BACKOFF_MILLIS
            while (!isTipReached) {
                try {
                    syncBlockchain {
                        syncBackoffMs = INITIAL_BACKOFF_MILLIS
                    }
                } catch (e: Throwable) {
                    log.warn(e) { "Error syncing blockchain!" }
                    if (e !is TimeoutCancellationException) {
                        e.captureToSentry()
                    }
                    log.info { "Wait ${syncBackoffMs / 1000L} seconds to retry..." }
                    try {
                        // clear out everything so far since we're going to retry...
                        blockBuffer.clear()
                    } catch (_: Throwable) {
                    }
                    try {
                        delay(syncBackoffMs)
                    } catch (_: Throwable) {
                    }
                    syncBackoffMs = min(syncBackoffMs * 2L, MAX_BACKOFF_MILLIS)
                }
            }
            // tip reached. mark it in the database
            log.info { "Tip reached. ChainSync Exiting..." }
            chainRepository.markTipMonitoredAddressChain(monitorAddress)
        }
    }

    private fun startProcessBlock() {
        var blockDaemonHeight = Long.MAX_VALUE
        launch {
            // Collect from blockDaemon
            blockDaemon.committedRollForwardFlow.collect { rollForward ->
                blockDaemonHeight = rollForward.block.height
                if (!isTipReached) {
                    return@collect
                }
                tipBlockHeight = max(blockDaemonHeight, rollForward.tip.height)
                val isTip = blockDaemonHeight == tipBlockHeight
                processBlock(rollForward.block, isTip)
            }
        }
        if (isTipReached) {
            return
        }
        launch {
            // Collect from local sync until we reach the tip
            rollForwardFlow.takeWhile { !isTipReached }.collect { rollForward ->
                val blockHeight = rollForward.block.height
                tipBlockHeight = max(blockHeight, rollForward.tip.height)
                val isTip = blockHeight == tipBlockHeight
                isTipReached = isTip || blockHeight >= blockDaemonHeight
                processBlock(rollForward.block, isTip)
            }
        }
    }

    private suspend fun processBlock(
        block: DecodedBlock,
        isTip: Boolean
    ) {
        blockBuffer.add(block)
        if (blockBuffer.size == blockBufferSize || isTip) {
            // Create a copy of the list
            val blocksToCommit = blockBuffer.toMutableList()
            blockBuffer.clear()
            withContext(NonCancellable) {
                commitBlocks(blocksToCommit, isTip)
            }
        }
    }

    private var lastLoggedCommit = Instant.EPOCH

    private suspend fun commitBlocks(
        blocksToCommit: List<DecodedBlock>,
        isTip: Boolean
    ) {
//        if (!isTip) {
//            log.warn("starting commitBlocks()...")
//        }
        var rollbackTime = 0L
        var createTime = 0L
        var pruneTime = 0L
        val firstBlock = blocksToCommit.first()
        val latestBlock = blocksToCommit.last()
        measureTimeMillis {
            suspendTransaction {
                warnLongQueriesDuration = 1000L
                rollbackTime +=
                    measureTimeMillis {
                        chainRepository.rollbackMonitoredAddressChain(monitorAddress, firstBlock.height)
                        AddressTxLogTable.deleteWhere {
                            (address eq monitorAddress) and (blockNumber greaterEq firstBlock.height)
                        }
                    }

                blocksToCommit.forEach { block ->
                    // Insert any monitor address tx log responses
                    createTime +=
                        measureTimeMillis {
                            commitMonitorAddressTransactions(block)
                        }
                }

                if (!isTipReached) {
                    createTime +=
                        measureTimeMillis {
                            // Insert the last processed block into the database
                            chainRepository.insertMonitoredAddressChain(
                                MonitoredAddressChain(
                                    address = monitorAddress,
                                    height = latestBlock.height,
                                    slot = latestBlock.slot,
                                    hash = latestBlock.hash,
                                )
                            )
                        }
                }

                // Prune any old stuff we don't need any longer
                pruneTime =
                    measureTimeMillis {
                        // only prune every 10000 blocks
                        if (latestBlock.height % 10_000L == 0L) {
                            chainRepository.pruneMonitoredAddressChainHistory(
                                monitorAddress,
                                latestBlock.height
                            )
                        }
                    }
            }
        }.also { totalTime ->
            val now = Instant.now()
            val tenSecondsAgo = now.minusSeconds(10L)
            if (isTip || tenSecondsAgo.isAfter(lastLoggedCommit)) {
                val blockHeight = latestBlock.height
                val percent = floor(blockHeight.toDouble() / tipBlockHeight.toDouble() * 10000.0) / 100.0
                if (percent < 100.0) {
                    log.info { "commitBlock: block $blockHeight of $tipBlockHeight: %.2f%% committed".format(percent) }
                }
                lastLoggedCommit = now
            }
            if ((isTip && totalTime > COMMIT_BLOCKS_WARN_LEVEL_MILLIS) || (totalTime > COMMIT_BLOCKS_ERROR_LEVEL_MILLIS)) {
                log.warn {
                    "commitBlocks(${blocksToCommit.size}) total: ${totalTime}ms, rollback: ${rollbackTime}ms, create: ${createTime}ms, prune: ${pruneTime}ms"
                }
            }

            // Adjust blockBufferSize based on how long it took to commit these blocks
            if (totalTime > COMMIT_BLOCKS_ERROR_LEVEL_MILLIS * 2) {
                val averageTimePerBlock = totalTime / blocksToCommit.size
                // get 10 seconds worth of blocks next time
                blockBufferSize = max(1, ((COMMIT_BLOCKS_ERROR_LEVEL_MILLIS * 2) / averageTimePerBlock).toInt())
            } else if (totalTime < COMMIT_BLOCKS_ERROR_LEVEL_MILLIS) {
                blockBufferSize++
            }
            if (!isTip && blockBufferSize > maxCatchupBlockBufferSize) {
                blockBufferSize = maxCatchupBlockBufferSize
            }
        }
    }

    private fun commitMonitorAddressTransactions(block: DecodedBlock) {
        val spentUtxoMap = block.toSpentUtxoMap()
        val createdUtxoMap = block.toCreatedUtxoMap()
        val transactionIds = spentUtxoMap.keys + createdUtxoMap.keys
        val monitorAddressResponsesMap = mutableMapOf<String, MutableList<MonitorAddressResponse>>()

        transactionIds.forEach { transactionId ->
            val spentAddressUtxos: List<Utxo> =
                spentUtxoMap[transactionId]
                    ?.mapNotNull { spentUtxo ->
                        ledgerRepository.queryUtxoHavingAddress(
                            monitorAddress,
                            spentUtxo.hash,
                            spentUtxo.ix.toInt()
                        )
                    }?.map { utxo ->
                        Utxo
                            .newBuilder()
                            .apply {
                                hash = utxo.hash
                                ix = utxo.ix
                                lovelace = utxo.lovelace.toString()
                                utxo.datumHash?.let { datumHash = it }
                                utxo.datum?.let {
                                    datum = it.cborHexToPlutusData()
                                }
                                utxo.nativeAssets.forEach { nativeAsset ->
                                    addNativeAssets(
                                        NativeAsset.newBuilder().apply {
                                            policy = nativeAsset.policy
                                            name = nativeAsset.name
                                            amount = nativeAsset.amount.toString()
                                        }
                                    )
                                }
                            }.build()
                    }.orEmpty()

            val createdAddressUtxos =
                createdUtxoMap[transactionId]
                    ?.filter { createdUtxo ->
                        createdUtxo.address == monitorAddress
                    }?.map { utxo ->
                        Utxo
                            .newBuilder()
                            .apply {
                                hash = utxo.hash
                                ix = utxo.ix
                                lovelace = utxo.lovelace.toString()
                                utxo.datumHash?.let { datumHash = it }
                                utxo.datum?.let {
                                    datum = it.cborHexToPlutusData()
                                }
                                utxo.nativeAssets.forEach { nativeAsset ->
                                    addNativeAssets(
                                        NativeAsset.newBuilder().apply {
                                            policy = nativeAsset.policy
                                            name = nativeAsset.name
                                            amount = nativeAsset.amount.toString()
                                        }
                                    )
                                }
                            }.build()
                    }.orEmpty()

            if (spentAddressUtxos.isNotEmpty() || createdAddressUtxos.isNotEmpty()) {
                val monitorAddressResponses =
                    monitorAddressResponsesMap[monitorAddress]
                        ?: mutableListOf<MonitorAddressResponse>().also {
                            monitorAddressResponsesMap[monitorAddress] = it
                        }
                monitorAddressResponses.add(
                    MonitorAddressResponse
                        .newBuilder()
                        .setBlock(block.height)
                        .setSlot(block.slot)
                        .setTxId(transactionId)
                        .addAllSpentUtxos(spentAddressUtxos)
                        .addAllCreatedUtxos(createdAddressUtxos)
                        .setTimestamp(getEpochSecondAtSlot(block.slot))
                        .apply {
                            val transaction = block.transactions.first { it.id == transactionId }
                            transaction.witnessDatums.takeIf { it.isNotEmpty() }?.let { datums ->
                                putAllDatums(
                                    datums.entries.associate { entry ->
                                        Pair(
                                            entry.key,
                                            entry.value.cborHexToPlutusData(),
                                        )
                                    }
                                )
                            }
                            transaction.redeemers.takeIf { it.isNotEmpty() }?.let { redeemers ->
                                putAllRedeemers(
                                    redeemers.associate { redeemer ->
                                        val key = "${redeemer.tag.lowercase()}:${redeemer.index}"
                                        val plutusData = redeemer.dataCborHex.cborHexToPlutusData()
                                        key to
                                            redeemer {
                                                tag =
                                                    when (redeemer.tag.lowercase()) {
                                                        "spend" -> RedeemerTag.SPEND

                                                        "mint" -> RedeemerTag.MINT

                                                        "cert", "certificate" -> RedeemerTag.CERT

                                                        "reward", "withdrawal" -> RedeemerTag.REWARD

                                                        else -> throw IllegalArgumentException(
                                                            "Unknown redeemer tag: ${redeemer.tag}"
                                                        )
                                                    }
                                                index = redeemer.index
                                                data = plutusData
                                                exUnits =
                                                    exUnits {
                                                        mem = redeemer.memory
                                                        steps = redeemer.steps
                                                    }
                                            }
                                    }
                                )
                            }
                        }.build()
                )
            }
        }
        val batch =
            monitorAddressResponsesMap.flatMap { (monitorAddress, monitorAddressResponsesList) ->
                monitorAddressResponsesList.map {
                    Pair(monitorAddress, it)
                }
            }

        AddressTxLogTable.batchInsert(
            data = batch,
            shouldReturnGeneratedValues = false
        ) { entry ->
            val (monitorAddress, monitorAddressResponse) = entry
            this[AddressTxLogTable.blockNumber] = block.height
            this[AddressTxLogTable.address] = monitorAddress
            this[AddressTxLogTable.txId] = monitorAddressResponse.txId
            val bos = ByteArrayOutputStream()
            monitorAddressResponse.writeTo(bos)
            this[AddressTxLogTable.monitorAddressResponseBytes] = bos.toByteArray()
        }
    }

    private suspend fun fetchNetworkInfo() {
        Config.genesis = ledgerQueryClient.readGenesis()
    }

    private suspend fun syncBlockchain(onEventReceived: () -> Unit) {
        val intersectPoints = buildIntersectPoints()
        var lastLogged = Instant.EPOCH
        chainSyncClient.followTip(intersectPoints).takeWhile { !isTipReached }.collect { event ->
            onEventReceived()
            when (event) {
                is ChainSyncEvent.RollBackward -> {
                    log.info { "RollBackward: ${event.point}" }
                }

                is ChainSyncEvent.Reset -> {
                    log.info { "Reset: ${event.point}" }
                }

                is ChainSyncEvent.RollForward -> {
                    val block = event.block
                    rollForwardFlow.emit(event)
                    val blockHeight = block.height
                    tipBlockHeight = max(blockHeight, event.tip.height)
                    val isTip = blockHeight == tipBlockHeight
                    val now = Instant.now()
                    val tenSecondsAgo = now.minusSeconds(10L)
                    if (isTip || tenSecondsAgo.isAfter(lastLogged)) {
                        val percent =
                            if (tipBlockHeight > 0L) {
                                floor(blockHeight.toDouble() / tipBlockHeight.toDouble() * 10000.0) / 100.0
                            } else {
                                100.0
                            }
                        log.info {
                            "RollForward: block $blockHeight of $tipBlockHeight: %.2f%% sync'd".format(
                                percent
                            )
                        }
                        lastLogged = now
                    }
                }
            }
        }
    }

    private fun buildIntersectPoints(): List<ChainPoint> {
        val intersectPoints =
            chainRepository.getFindIntersectPairsAddressChain(monitorAddress).toMutableList()
        val startSlot =
            environment.config
                .property("cardanoNode.grpc.startSlot")
                .getString()
                .toLong()
        if (startSlot > -1L) {
            intersectPoints.add(
                ChainPoint(
                    slot = startSlot,
                    hash = environment.config.property("cardanoNode.grpc.startHash").getString()
                )
            )
        } else {
            intersectPoints.add(ChainPoint.ORIGIN)
        }
        return intersectPoints
    }

    companion object {
        private const val COMMIT_BLOCKS_WARN_LEVEL_MILLIS = 1_000L
        private const val COMMIT_BLOCKS_ERROR_LEVEL_MILLIS = 5_000L
        private const val DEFAULT_MAX_CATCHUP_BLOCK_BUFFER_SIZE = 100
        private const val INITIAL_BACKOFF_MILLIS = 1_000L
        private const val MAX_BACKOFF_MILLIS = 30_000L
    }
}
