package io.newm.chain.node.client

import com.google.protobuf.ByteString
import io.grpc.Channel
import io.newm.chain.util.client.TxSubmissionClient
import io.newm.chain.util.model.TxEvalResult
import io.newm.chain.util.toHexString
import utxorpc.v1.submit.SubmitServiceGrpcKt
import utxorpc.v1.submit.anyChainTx
import utxorpc.v1.submit.evalTxRequest
import utxorpc.v1.submit.submitTxRequest

class UtxoRpcTxSubmissionClient(
    channel: Channel,
) : TxSubmissionClient {
    private val submitStub = SubmitServiceGrpcKt.SubmitServiceCoroutineStub(channel)

    override suspend fun evalTx(cborBytes: ByteArray): TxEvalResult {
        val request =
            evalTxRequest {
                tx =
                    anyChainTx {
                        raw = ByteString.copyFrom(cborBytes)
                    }
            }
        val response = submitStub.evalTx(request)
        if (!response.hasReport() || !response.report.hasCardano()) {
            return TxEvalResult()
        }
        return UtxoRpcMappers.toTxEvalResult(response.report.cardano)
    }

    override suspend fun submitTx(cborBytes: ByteArray): String {
        val request =
            submitTxRequest {
                tx =
                    anyChainTx {
                        raw = ByteString.copyFrom(cborBytes)
                    }
            }
        val response = submitStub.submitTx(request)
        return response.ref.toByteArray().toHexString()
    }
}
