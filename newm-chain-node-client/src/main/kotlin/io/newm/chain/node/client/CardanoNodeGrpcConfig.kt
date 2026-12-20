package io.newm.chain.node.client

enum class CardanoNodeTransport {
    UDS,
    TCP,
}

data class CardanoNodeGrpcConfig(
    val transport: CardanoNodeTransport = CardanoNodeTransport.TCP,
    val socketPath: String = "/ipc/node.socket",
    val host: String = "localhost",
    val port: Int = 50051,
    val useTls: Boolean = false,
    val keepAliveTimeSeconds: Long = 30L,
    val keepAliveTimeoutSeconds: Long = 10L,
    val maxInboundMessageSizeBytes: Int = 64 * 1024 * 1024,
)
