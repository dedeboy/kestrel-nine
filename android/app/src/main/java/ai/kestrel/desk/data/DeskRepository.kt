package ai.kestrel.desk.data

import android.content.Context
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.serialization.json.JsonObject
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.IOException

class DeskRepository(context: Context) {
    private val store = SecureStore(context)
    private val api = ApiClient()

    fun connection(): DeskConnection? = store.load()
    fun savedUrl(): String = store.savedUrl()

    fun ensureConnection(): DeskConnection {
        store.load()?.let { return it }
        val connection = DeskConnection(
            api.normalizedBase(ai.kestrel.desk.BuildConfig.DESK_URL),
            ai.kestrel.desk.BuildConfig.LOCAL_DESK_KEY,
        )
        store.save(connection.baseUrl, connection.accessKey)
        return connection
    }

    fun resetToLocal(): DeskConnection {
        store.clear()
        val connection = DeskConnection(
            api.normalizedBase(ai.kestrel.desk.BuildConfig.DESK_URL),
            ai.kestrel.desk.BuildConfig.LOCAL_DESK_KEY,
        )
        store.save(connection.baseUrl, connection.accessKey)
        return connection
    }

    suspend fun snapshot(connection: DeskConnection): Snapshot = api.snapshot(connection.baseUrl, connection.accessKey)

    suspend fun connect(connection: DeskConnection, payload: ConnectRequest): Snapshot =
        api.connect(connection.baseUrl, connection.accessKey, payload)

    suspend fun disconnect(connection: DeskConnection): Snapshot =
        api.disconnect(connection.baseUrl, connection.accessKey)

    suspend fun arm(connection: DeskConnection, armed: Boolean, flatten: Boolean = false): Snapshot =
        api.arm(connection.baseUrl, connection.accessKey, armed, flatten)

    suspend fun flatten(connection: DeskConnection): Snapshot =
        api.flatten(connection.baseUrl, connection.accessKey)

    suspend fun closePosition(connection: DeskConnection, positionId: String): Snapshot =
        api.closePosition(connection.baseUrl, connection.accessKey, positionId)

    suspend fun patchSettings(connection: DeskConnection, patch: JsonObject): Snapshot =
        api.patchSettings(connection.baseUrl, connection.accessKey, patch)

    suspend fun trades(connection: DeskConnection): TradesResponse =
        api.trades(connection.baseUrl, connection.accessKey)

    suspend fun tradeDetail(connection: DeskConnection, tradeId: Int): TradeDto =
        api.tradeDetail(connection.baseUrl, connection.accessKey, tradeId)

    fun liveFlow(connection: DeskConnection): Flow<Snapshot> = callbackFlow {
        val request = Request.Builder()
            .url(api.websocketUrl(connection.baseUrl))
            .header("Authorization", "Bearer ${connection.accessKey}")
            .build()
        val socket = api.client.newWebSocket(request, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching { api.json.decodeFromString<Snapshot>(text) }
                    .onSuccess { trySend(it) }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                if (code == 4401) {
                    close(ApiException(401, "Desk rejected this access key. Re-pair to continue."))
                } else {
                    close(IOException("Live socket closed ($code)"))
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                close(IOException(t.message ?: "Live socket failed", t))
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                close()
            }
        })
        awaitClose { socket.cancel() }
    }

    fun forget() = store.clear()
}
