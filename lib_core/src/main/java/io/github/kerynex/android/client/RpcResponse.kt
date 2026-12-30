package io.github.kerynex.android.client

import com.google.protobuf.MessageLite
import com.google.protobuf.Parser
import io.github.kerynex.android.core.requestNative
import java.util.Base64
import org.json.JSONObject

internal typealias Headers = Map<String, List<String>>

internal class RpcResponse<T>(private val value: T, val headers: Headers) {
  fun requireMessage() = value
}

internal class Rpc(private val baseURL: String) {
  suspend fun <T : MessageLite> send(
    path: String,
    request: MessageLite,
    headers: Headers,
    parser: Parser<T>
  ): RpcResponse<T> {
    val packet = JSONObject()
      .put("op", "rpc")
      .put("path", path)
      .put("base", baseURL)
      .put("auth", headers["Authorization"]?.firstOrNull())
      .put("device", headers["x-kerynex-device-id"]?.firstOrNull()
        .orEmpty())
      .put("body", Base64.getEncoder()
        .encodeToString(request.toByteArray()))
    val result = requestNative(packet)
    return RpcResponse(
      parser.parseFrom(Base64.getDecoder()
        .decode(result.getString("body"))),
      mapOf("Kerynex-Disabled-Features" to listOf(result.optString("disabled")))
    )
  }
}
