package io.newm.chain.node.client

import io.grpc.ManagedChannel
import io.grpc.netty.NettyChannelBuilder
import io.netty.channel.EventLoopGroup
import io.netty.channel.MultiThreadIoEventLoopGroup
import io.netty.channel.epoll.Epoll
import io.netty.channel.epoll.EpollDomainSocketChannel
import io.netty.channel.epoll.EpollIoHandler
import io.netty.channel.kqueue.KQueue
import io.netty.channel.kqueue.KQueueDomainSocketChannel
import io.netty.channel.kqueue.KQueueIoHandler
import io.netty.channel.unix.DomainSocketAddress
import java.io.Closeable
import java.util.concurrent.TimeUnit

class CardanoNodeChannelHandle(
    val channel: ManagedChannel,
    private val eventLoopGroup: EventLoopGroup? = null,
) : Closeable {
    override fun close() {
        try {
            channel.shutdown()
            if (!channel.awaitTermination(5L, TimeUnit.SECONDS)) {
                channel.shutdownNow()
            }
        } finally {
            eventLoopGroup?.shutdownGracefully(0L, 2L, TimeUnit.SECONDS)
        }
    }
}

object CardanoNodeChannelFactory {
    fun create(config: CardanoNodeGrpcConfig): CardanoNodeChannelHandle =
        when (config.transport) {
            CardanoNodeTransport.UDS -> createUdsChannel(config)
            CardanoNodeTransport.TCP -> createTcpChannel(config)
        }

    private fun createUdsChannel(config: CardanoNodeGrpcConfig): CardanoNodeChannelHandle {
        val address = DomainSocketAddress(config.socketPath)
        val eventLoopGroup: EventLoopGroup
        val builder: NettyChannelBuilder

        when {
            Epoll.isAvailable() -> {
                eventLoopGroup = MultiThreadIoEventLoopGroup(EpollIoHandler.newFactory())
                builder =
                    NettyChannelBuilder
                        .forAddress(address)
                        .eventLoopGroup(eventLoopGroup)
                        .channelType(EpollDomainSocketChannel::class.java)
            }

            KQueue.isAvailable() -> {
                eventLoopGroup = MultiThreadIoEventLoopGroup(KQueueIoHandler.newFactory())
                builder =
                    NettyChannelBuilder
                        .forAddress(address)
                        .eventLoopGroup(eventLoopGroup)
                        .channelType(KQueueDomainSocketChannel::class.java)
            }

            else -> {
                throw IllegalStateException(
                    "Unix domain socket transport requires Netty Epoll (Linux) or KQueue (macOS) native transport"
                )
            }
        }

        val channel =
            builder
                .usePlaintext()
                .keepAliveTime(config.keepAliveTimeSeconds, TimeUnit.SECONDS)
                .keepAliveTimeout(config.keepAliveTimeoutSeconds, TimeUnit.SECONDS)
                .keepAliveWithoutCalls(true)
                .maxInboundMessageSize(config.maxInboundMessageSizeBytes)
                .build()

        return CardanoNodeChannelHandle(channel = channel, eventLoopGroup = eventLoopGroup)
    }

    private fun createTcpChannel(config: CardanoNodeGrpcConfig): CardanoNodeChannelHandle {
        val builder =
            NettyChannelBuilder
                .forAddress(config.host, config.port)
                .keepAliveTime(config.keepAliveTimeSeconds, TimeUnit.SECONDS)
                .keepAliveTimeout(config.keepAliveTimeoutSeconds, TimeUnit.SECONDS)
                .keepAliveWithoutCalls(true)
                .maxInboundMessageSize(config.maxInboundMessageSizeBytes)

        if (config.useTls) {
            builder.useTransportSecurity()
        } else {
            builder.usePlaintext()
        }

        return CardanoNodeChannelHandle(channel = builder.build())
    }
}
