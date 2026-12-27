package io.newm.chain.node.client

import com.google.protobuf.ByteString
import io.grpc.Channel
import io.newm.chain.util.client.TxSubmissionClient
import io.newm.chain.util.model.TxEvalResult
import io.newm.chain.util.toHexString
import com.utxorpc.v1beta.submit.SubmitServiceGrpcKt
import com.utxorpc.v1beta.submit.anyChainTx
import com.utxorpc.v1beta.submit.evalTxRequest
import com.utxorpc.v1beta.submit.submitTxRequest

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
