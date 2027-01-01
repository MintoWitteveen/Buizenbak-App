package nl.buizenbak.monitor

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

class Answer(val code: Int, val body: ByteArray) {
    val ok get() = code in 200..299
    val text get() = body.decodeToString()
}

/** Talks to the web server of a board. All functions throw IOException when there is no answer. */
class BoardClient(context: Context) {
    private val nsd = context.getSystemService(NsdManager::class.java)
    private val found = ConcurrentHashMap<String, InetAddress>()    // .local names that have been looked up

    /** Answers for [DEMO_ADDRESS]; null: no demo. */
    @Volatile var demo: DemoBoard? = null

    /** GET, or POST when [form] is given. */
    suspend fun request(address: String, path: String, form: Map<String, String>? = null): Answer {
        if (address == DEMO_ADDRESS) return demo?.answer(path, form) ?: throw IOException("No demo")
        val host = address.substringBefore(':')
        val port = address.substringAfter(':', "").let { if (it.isEmpty()) "" else ":$it" }
        val target = if (host.endsWith(".local", ignoreCase = true)) lookUp(host).hostAddress else host
        try {
            return withContext(Dispatchers.IO) { send(URL("http://$target$port$path"), form) }
        } catch (e: IOException) {
            found.remove(host)          // the board can have another IP address now
            throw e
        }
    }

    private fun send(url: URL, form: Map<String, String>?): Answer {
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 3000
            connection.readTimeout = 5000       // saving the settings can take a few seconds
            connection.useCaches = false
            if (form != null) {
                val body = form.entries.joinToString("&") { (name, value) ->
                    name + "=" + URLEncoder.encode(value, "UTF-8")
                }.toByteArray()
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(body.size)
                connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                connection.outputStream.use { it.write(body) }
            }
            val code = connection.responseCode
            val stream = if (code < 400) connection.inputStream else connection.errorStream
            return Answer(code, stream?.use { it.readBytes() } ?: ByteArray(0))
        } finally {
            connection.disconnect()
        }
    }

    /** Newer Android versions find .local names themselves; for the others the board announces itself as a service. */
    private suspend fun lookUp(host: String): InetAddress {
        found[host]?.let { return it }
        val address = withContext(Dispatchers.IO) {
            try {
                InetAddress.getAllByName(host).let { all -> all.firstOrNull { it is Inet4Address } ?: all.first() }
            } catch (_: UnknownHostException) {
                null
            }
        } ?: withTimeoutOrNull(5000) { findService(host.dropLast(".local".length)) }
            ?: throw UnknownHostException(host)
        found[host] = address
        return address
    }

    @Suppress("DEPRECATION")            // the replacements only exist from Android 14 on
    private suspend fun findService(name: String): InetAddress? = suspendCancellableCoroutine { result ->
        val service = NsdServiceInfo().apply {
            serviceName = name
            serviceType = "_http._tcp"
        }
        nsd.resolveService(service, object : NsdManager.ResolveListener {
            override fun onServiceResolved(info: NsdServiceInfo) {
                if (result.isActive) result.resume(info.host)
            }

            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                if (result.isActive) result.resume(null)
            }
        })
    }
}
