package io.newm.chain.database.migration

import org.flywaydb.core.api.migration.BaseJavaMigration
import org.flywaydb.core.api.migration.Context
import org.jetbrains.exposed.v1.jdbc.transactions.transaction

@Suppress("unused")
class V18__AddLedgerUtxosUnspentIndex : BaseJavaMigration() {
    override fun migrate(context: Context?) {
        transaction {
            execInBatch(
                listOf(
                    """
                    CREATE INDEX IF NOT EXISTS "ledger_utxos_ledger_id_unspent_index" ON "ledger_utxos" (ledger_id) WHERE block_spent IS NULL
                    """.trimIndent(),
                )
            )
        }
    }
}
