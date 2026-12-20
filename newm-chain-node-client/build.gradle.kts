import com.google.protobuf.gradle.id
import org.gradle.kotlin.dsl.protobuf

plugins {
    `java-library`
    id(Dependencies.VersionsPlugin.ID)
    id(Dependencies.KtlintPlugin.ID)
    id(Dependencies.ProtobufPlugin.ID)
    kotlin(Dependencies.KotlinPlugin.JVM_ID)
}

java.sourceCompatibility = JavaVersion.VERSION_21
java.targetCompatibility = JavaVersion.VERSION_21

val protocArtifactClassifier =
    when (val osName = System.getProperty("os.name").lowercase()) {
        in listOf("linux") -> "linux"

        in listOf("mac os x", "darwin") -> "osx"

        else -> when {
            osName.startsWith("windows") -> "windows"
            else -> error("Unsupported OS for protoc artifacts: $osName")
        }
    } + "-" + when (val osArch = System.getProperty("os.arch").lowercase()) {
        "x86_64", "amd64" -> "x86_64"
        "aarch64", "arm64" -> "aarch_64"
        else -> error("Unsupported architecture for protoc artifacts: $osArch")
    }

ktlint {
    version.set(Dependencies.KtLint.VERSION)
    filter {
        exclude { entry ->
            entry.file.toString().contains("generated")
        }
    }
}

dependencies {
    compileOnly(Dependencies.Kotlin.REFLECTION)
    implementation(Dependencies.Kotlin.STDLIB_JDK8)

    implementation(project(":newm-chain-util"))

    implementation(Dependencies.Coroutines.CORE)
    implementation(Dependencies.Coroutines.JDK9)
    implementation(Dependencies.KotlinLogging.ALL)
    implementation(Dependencies.LogBack.CLASSIC)

    implementation(Dependencies.KotlinxCbor.CBOR)
    implementation(Dependencies.KotlinxCbor.CBOR_DSL)
    implementation(Dependencies.KotlinxCbor.CBOR_CARDANO)
    implementation(Dependencies.KotlinxCbor.CBOR_CARDANO_DSL)

    api(Dependencies.Grpc.API)
    api(Dependencies.Grpc.STUB)
    api(Dependencies.Grpc.PROTOBUF)
    api(Dependencies.Grpc.NETTY)
    api(Dependencies.Protobuf.JAVA_UTIL)
    api(Dependencies.Protobuf.KOTLIN)
    api(Dependencies.GrpcKotlin.STUB)

    api(platform(Dependencies.Netty.BOM))
    implementation(Dependencies.Netty.TRANSPORT_NATIVE_EPOLL_X86_64)
    implementation(Dependencies.Netty.TRANSPORT_NATIVE_EPOLL_AARCH_64)
    implementation(Dependencies.Netty.TRANSPORT_NATIVE_KQUEUE_X86_64)
    implementation(Dependencies.Netty.TRANSPORT_NATIVE_KQUEUE_AARCH_64)

    testImplementation(platform(Dependencies.JUnit.BOM))
    testImplementation(Dependencies.JUnit.JUPITER_API)
    testImplementation(Dependencies.JUnit.JUPITER_PARAMS)
    testRuntimeOnly(Dependencies.JUnit.JUPITER_ENGINE)
    testRuntimeOnly(Dependencies.JUnit.JUPITER_PLATFORM)
    testImplementation(Dependencies.Grpc.INPROCESS)
    testImplementation(Dependencies.Mockk.MOCKK)
    testImplementation(Dependencies.GoogleTruth.TRUTH)
    testImplementation(Dependencies.Coroutines.TEST)
}

protobuf {
    protoc {
        artifact = "${Dependencies.Protobuf.PROTOC}:$protocArtifactClassifier@exe"
    }
    plugins {
        id("grpc") {
            artifact = "${Dependencies.Grpc.GRPC}:$protocArtifactClassifier@exe"
        }
        id("grpckt") {
            artifact = Dependencies.GrpcKotlin.GRPCKT
        }
    }
    generateProtoTasks {
        all().forEach { task ->
            task.plugins {
                id("grpc")
                id("grpckt")
            }
            task.builtins {
                id("kotlin")
            }
        }
    }
}
