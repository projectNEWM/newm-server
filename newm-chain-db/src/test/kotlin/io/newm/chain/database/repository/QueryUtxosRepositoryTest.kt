package io.newm.chain.database.repository

import com.google.common.truth.Truth.assertThat
import com.zaxxer.hikari.HikariDataSource
import io.newm.chain.database.migration.V18__AddLedgerUtxosUnspentIndex
import io.newm.chain.database.table.LedgerAssetsTable
import io.newm.chain.database.table.LedgerTable
import io.newm.chain.database.table.LedgerUtxoAssetsTable
import io.newm.chain.database.table.LedgerUtxosTable
import io.newm.chain.model.NativeAsset
import java.math.BigInteger
import kotlinx.coroutines.test.runTest
import org.jetbrains.exposed.v1.core.statements.StatementType
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.insertAndGetId
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.testcontainers.containers.PostgreSQLContainer

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class QueryUtxosRepositoryTest {
    private val repository = LedgerRepositoryImpl()
    private val container =
        PostgreSQLContainer("postgres:12").apply {
            withDatabaseName("newm-chain-db")
            withUsername("tester")
            withPassword("newm1234")
        }

    private lateinit var hikariDataSource: HikariDataSource

    @BeforeAll
    fun beforeAll() {
        container.start()
        hikariDataSource =
            HikariDataSource().apply {
                driverClassName = container.driverClassName
                jdbcUrl = container.jdbcUrl
                username = container.username
                password = container.password
            }
        Database.connect(hikariDataSource)
        transaction {
            SchemaUtils.create(
                LedgerTable,
                LedgerAssetsTable,
                LedgerUtxosTable,
                LedgerUtxoAssetsTable,
            )
            exec("""CREATE INDEX IF NOT EXISTS "ledger_address_index" ON "ledger" (address)""")
            exec("""CREATE INDEX IF NOT EXISTS "ledger_stake_address_index" ON "ledger" (stake_address)""")
            exec("""CREATE INDEX IF NOT EXISTS "ledger_utxo_ledger_id_index" ON "ledger_utxos" (ledger_id)""")
            exec("""CREATE INDEX IF NOT EXISTS "ledger_utxo_block_spent_index" ON "ledger_utxos" (block_spent)""")
        }
        V18__AddLedgerUtxosUnspentIndex().migrate(null)
    }

    @AfterAll
    fun afterAll() {
        hikariDataSource.close()
        container.stop()
    }

    @BeforeEach
    fun beforeEach() {
        transaction {
            exec(
                "TRUNCATE ${listOf(LedgerUtxoAssetsTable, LedgerUtxosTable, LedgerAssetsTable, LedgerTable).joinToString(", ") { it.tableName }} RESTART IDENTITY CASCADE"
            )
        }
    }

    @Test
    fun `V18 migration creates partial unspent index on ledger_utxos`() {
        val indexDef =
            transaction {
                var definition: String? = null
                exec(
                    """
                    SELECT indexdef
                    FROM pg_indexes
                    WHERE tablename = 'ledger_utxos'
                      AND indexname = 'ledger_utxos_ledger_id_unspent_index'
                    """.trimIndent()
                ) { rs ->
                    if (rs.next()) {
                        definition = rs.getString(1)
                    }
                }
                definition
            }

        assertThat(indexDef).isNotNull()
        assertThat(indexDef).contains("(ledger_id)")
        assertThat(indexDef).contains("WHERE (block_spent IS NULL)")
    }

    @Test
    fun `queryUtxos returns only unspent utxos with hydrated native assets`() {
        val ledgerId = insertLedger(address = "addr_test_1", stakeAddress = "stake_test_1")
        val otherLedgerId = insertLedger(address = "addr_test_other", stakeAddress = "stake_test_other")
        val assetAId = insertAsset(policy = "policyA", name = "tokenA")
        val assetBId = insertAsset(policy = "policyB", name = "tokenB")

        val spentUtxoId =
            insertUtxo(
                ledgerId = ledgerId,
                txId = "tx-spent",
                txIx = 0,
                lovelace = "5000000",
                blockCreated = 10L,
                blockSpent = 20L,
            )
        insertUtxoAsset(spentUtxoId, assetAId, "999")

        val liveWithAssetsId =
            insertUtxo(
                ledgerId = ledgerId,
                txId = "tx-live-1",
                txIx = 0,
                lovelace = "2000000",
                blockCreated = 20L,
                datumHash = "datum-hash-1",
                datum = "d87980",
                isInlineDatum = true,
                scriptRef = "deadbeef",
                scriptRefVersion = 2,
            )
        insertUtxoAsset(liveWithAssetsId, assetAId, "10")
        insertUtxoAsset(liveWithAssetsId, assetBId, "25")

        insertUtxo(
            ledgerId = ledgerId,
            txId = "tx-live-2",
            txIx = 1,
            lovelace = "3000000",
            blockCreated = 21L,
        )

        insertUtxo(
            ledgerId = otherLedgerId,
            txId = "tx-other",
            txIx = 0,
            lovelace = "4000000",
            blockCreated = 22L,
        )

        val utxos = repository.queryUtxos("addr_test_1")

        assertThat(utxos).hasSize(2)
        val byOutRef = utxos.associateBy { it.hash to it.ix }

        val utxo1 = byOutRef.getValue("tx-live-1" to 0L)
        assertThat(utxo1.address).isEqualTo("addr_test_1")
        assertThat(utxo1.lovelace).isEqualTo(BigInteger("2000000"))
        assertThat(utxo1.datumHash).isEqualTo("datum-hash-1")
        assertThat(utxo1.datum).isEqualTo("d87980")
        assertThat(utxo1.isInlineDatum).isTrue()
        assertThat(utxo1.scriptRef).isEqualTo("deadbeef")
        assertThat(utxo1.scriptRefVersion).isEqualTo(2)
        assertThat(utxo1.nativeAssets).containsExactly(
            NativeAsset(policy = "policyA", name = "tokenA", amount = BigInteger("10")),
            NativeAsset(policy = "policyB", name = "tokenB", amount = BigInteger("25")),
        )

        val utxo2 = byOutRef.getValue("tx-live-2" to 1L)
        assertThat(utxo2.lovelace).isEqualTo(BigInteger("3000000"))
        assertThat(utxo2.nativeAssets).isEmpty()
    }

    @Test
    fun `queryUtxosByStakeAddress returns only unspent utxos across all addresses for stake key`() {
        val ledgerId1 = insertLedger(address = "addr_test_s1", stakeAddress = "stake_test_shared")
        val ledgerId2 = insertLedger(address = "addr_test_s2", stakeAddress = "stake_test_shared")
        val otherLedgerId = insertLedger(address = "addr_test_s3", stakeAddress = "stake_test_other")
        val assetId = insertAsset(policy = "policyS", name = "tokenS")

        insertUtxo(
            ledgerId = ledgerId1,
            txId = "tx-spent-stake",
            txIx = 0,
            lovelace = "1000000",
            blockCreated = 1L,
            blockSpent = 2L,
        )
        val live1 =
            insertUtxo(
                ledgerId = ledgerId1,
                txId = "tx-live-stake-1",
                txIx = 0,
                lovelace = "1500000",
                blockCreated = 3L,
            )
        insertUtxoAsset(live1, assetId, "42")

        insertUtxo(
            ledgerId = ledgerId2,
            txId = "tx-live-stake-2",
            txIx = 2,
            lovelace = "2500000",
            blockCreated = 4L,
        )
        insertUtxo(
            ledgerId = otherLedgerId,
            txId = "tx-other-stake",
            txIx = 0,
            lovelace = "9000000",
            blockCreated = 5L,
        )

        val utxos = repository.queryUtxosByStakeAddress("stake_test_shared")

        assertThat(utxos).hasSize(2)
        val byOutRef = utxos.associateBy { it.hash to it.ix }
        assertThat(byOutRef.getValue("tx-live-stake-1" to 0L).address).isEqualTo("addr_test_s1")
        assertThat(byOutRef.getValue("tx-live-stake-1" to 0L).nativeAssets).containsExactly(
            NativeAsset(policy = "policyS", name = "tokenS", amount = BigInteger("42"))
        )
        assertThat(byOutRef.getValue("tx-live-stake-2" to 2L).address).isEqualTo("addr_test_s2")
        assertThat(byOutRef.getValue("tx-live-stake-2" to 2L).nativeAssets).isEmpty()
    }

    @Test
    fun `queryLiveUtxos returns empty set when address has only spent or no utxos`() =
        runTest {
            val ledgerId = insertLedger(address = "addr_test_empty", stakeAddress = "stake_test_empty")
            insertUtxo(
                ledgerId = ledgerId,
                txId = "tx-only-spent",
                txIx = 0,
                lovelace = "1000000",
                blockCreated = 1L,
                blockSpent = 2L,
            )

            assertThat(repository.queryLiveUtxos("addr_test_empty")).isEmpty()
            assertThat(repository.queryLiveUtxos("addr_test_unknown")).isEmpty()
        }

    @Test
    fun `postgres planner uses partial unspent index for queryUtxos`() {
        val hotLedgerId = insertLedger(address = "addr_test_hot", stakeAddress = "stake_test_hot")
        transaction {
            for (i in 1..500) {
                LedgerUtxosTable.insert { row ->
                    row[LedgerUtxosTable.ledgerId] = hotLedgerId
                    row[LedgerUtxosTable.txId] = "spent-tx-$i"
                    row[LedgerUtxosTable.txIx] = 0
                    row[LedgerUtxosTable.lovelace] = "1000000"
                    row[LedgerUtxosTable.blockCreated] = i.toLong()
                    row[LedgerUtxosTable.blockSpent] = i.toLong() + 1L
                }
            }
            LedgerUtxosTable.insert { row ->
                row[LedgerUtxosTable.ledgerId] = hotLedgerId
                row[LedgerUtxosTable.txId] = "live-tx"
                row[LedgerUtxosTable.txIx] = 0
                row[LedgerUtxosTable.lovelace] = "2000000"
                row[LedgerUtxosTable.blockCreated] = 501L
                row[LedgerUtxosTable.blockSpent] = null
            }
            exec("ANALYZE ledger")
            exec("ANALYZE ledger_utxos")
        }

        val addressPlanLines =
            transaction {
                val lines = mutableListOf<String>()
                exec("SET LOCAL enable_seqscan = off")
                exec(
                    stmt =
                        """
                        EXPLAIN
                        SELECT ledger.address, ledger_utxos.id, ledger_utxos.tx_id, ledger_utxos.tx_ix,
                               ledger_utxos.lovelace, ledger_utxos.datum_hash, ledger_utxos.datum,
                               ledger_utxos.is_inline_datum, ledger_utxos.script_ref, ledger_utxos.script_ref_version
                        FROM ledger_utxos
                        INNER JOIN ledger ON ledger_utxos.ledger_id = ledger.id AND (ledger.address = 'addr_test_hot')
                        WHERE ledger_utxos.block_spent IS NULL
                        """.trimIndent(),
                    explicitStatementType = StatementType.SELECT,
                ) { rs ->
                    while (rs.next()) {
                        lines.add(rs.getString(1))
                    }
                }
                lines
            }

        val stakePlanLines =
            transaction {
                val lines = mutableListOf<String>()
                exec("SET LOCAL enable_seqscan = off")
                exec(
                    stmt =
                        """
                        EXPLAIN
                        SELECT ledger.address, ledger_utxos.id, ledger_utxos.tx_id, ledger_utxos.tx_ix,
                               ledger_utxos.lovelace, ledger_utxos.datum_hash, ledger_utxos.datum,
                               ledger_utxos.is_inline_datum, ledger_utxos.script_ref, ledger_utxos.script_ref_version
                        FROM ledger_utxos
                        INNER JOIN ledger ON ledger_utxos.ledger_id = ledger.id AND (ledger.stake_address = 'stake_test_hot')
                        WHERE ledger_utxos.block_spent IS NULL
                        """.trimIndent(),
                    explicitStatementType = StatementType.SELECT,
                ) { rs ->
                    while (rs.next()) {
                        lines.add(rs.getString(1))
                    }
                }
                lines
            }

        assertThat(addressPlanLines.joinToString("\n")).contains("ledger_utxos_ledger_id_unspent_index")
        assertThat(stakePlanLines.joinToString("\n")).contains("ledger_utxos_ledger_id_unspent_index")
    }

    private fun insertLedger(
        address: String,
        stakeAddress: String?,
    ): Long =
        transaction {
            LedgerTable
                .insertAndGetId { row ->
                    row[LedgerTable.address] = address
                    row[LedgerTable.stakeAddress] = stakeAddress
                    row[LedgerTable.addressType] = "00"
                }.value
        }

    private fun insertAsset(
        policy: String,
        name: String,
    ): Long =
        transaction {
            LedgerAssetsTable
                .insertAndGetId { row ->
                    row[LedgerAssetsTable.policy] = policy
                    row[LedgerAssetsTable.name] = name
                    row[LedgerAssetsTable.supply] = "1000"
                }.value
        }

    private fun insertUtxo(
        ledgerId: Long,
        txId: String,
        txIx: Int,
        lovelace: String,
        blockCreated: Long,
        blockSpent: Long? = null,
        datumHash: String? = null,
        datum: String? = null,
        isInlineDatum: Boolean? = null,
        scriptRef: String? = null,
        scriptRefVersion: Int? = null,
    ): Long =
        transaction {
            LedgerUtxosTable
                .insertAndGetId { row ->
                    row[LedgerUtxosTable.ledgerId] = ledgerId
                    row[LedgerUtxosTable.txId] = txId
                    row[LedgerUtxosTable.txIx] = txIx
                    row[LedgerUtxosTable.lovelace] = lovelace
                    row[LedgerUtxosTable.blockCreated] = blockCreated
                    row[LedgerUtxosTable.blockSpent] = blockSpent
                    row[LedgerUtxosTable.datumHash] = datumHash
                    row[LedgerUtxosTable.datum] = datum
                    row[LedgerUtxosTable.isInlineDatum] = isInlineDatum
                    row[LedgerUtxosTable.scriptRef] = scriptRef
                    row[LedgerUtxosTable.scriptRefVersion] = scriptRefVersion
                }.value
        }

    private fun insertUtxoAsset(
        ledgerUtxoId: Long,
        ledgerAssetId: Long,
        amount: String,
    ) {
        transaction {
            LedgerUtxoAssetsTable.insert { row ->
                row[LedgerUtxoAssetsTable.ledgerUtxoId] = ledgerUtxoId
                row[LedgerUtxoAssetsTable.ledgerAssetId] = ledgerAssetId
                row[LedgerUtxoAssetsTable.amount] = amount
            }
        }
    }
}
