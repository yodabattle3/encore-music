package com.encore.music.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.dnsoverhttps.DnsOverHttps
import java.io.IOException
import java.net.InetAddress
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

object Net {
    const val USER_AGENT = "EncoreMusic/1.0 (Android)"

    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        explicitNulls = false
    }

    private val bootstrapClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    /** Secure DNS servers reached by IP address, so they work even when the phone's own DNS doesn't. */
    private val googleDns = DnsOverHttps.Builder()
        .client(bootstrapClient)
        .url("https://dns.google/dns-query".toHttpUrl())
        .bootstrapDnsHosts(InetAddress.getByName("8.8.8.8"), InetAddress.getByName("8.8.4.4"))
        .build()
    private val cloudflareDns = DnsOverHttps.Builder()
        .client(bootstrapClient)
        .url("https://cloudflare-dns.com/dns-query".toHttpUrl())
        .bootstrapDnsHosts(InetAddress.getByName("1.1.1.1"), InetAddress.getByName("1.0.0.1"))
        .build()

    /** Tries the phone's DNS first, then falls back to Google and Cloudflare secure DNS. */
    val dns: Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val system = runCatching { Dns.SYSTEM.lookup(hostname) }
            system.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
            runCatching { googleDns.lookup(hostname) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
            runCatching { cloudflareDns.lookup(hostname) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
            throw (system.exceptionOrNull() as? UnknownHostException) ?: UnknownHostException(hostname)
        }
    }

    /** Looks a host up using only the secure DNS servers (used by the connection check). */
    fun secureLookup(hostname: String): List<InetAddress> =
        runCatching { googleDns.lookup(hostname) }.getOrElse { cloudflareDns.lookup(hostname) }

    /** Shared HTTP client for the app, music streams and images. */
    val client: OkHttpClient = OkHttpClient.Builder()
        .dns(dns)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .addInterceptor { chain ->
            val req = chain.request()
            chain.proceed(if (req.header("User-Agent") == null) req.newBuilder().header("User-Agent", USER_AGENT).build() else req)
        }
        .build()

    data class Result(val code: Int, val body: String) {
        val ok: Boolean get() = code in 200..299
    }

    /** Retries brief network drops (not HTTP errors) a couple of times. */
    private suspend fun <T> withRetry(block: () -> T): T {
        var last: IOException? = null
        repeat(3) { attempt ->
            try {
                return block()
            } catch (e: IOException) {
                last = e
                if (attempt < 2) delay(700L * (attempt + 1))
            }
        }
        throw last ?: IOException("Network error")
    }

    /** General request that returns the status code and body instead of throwing on HTTP errors. */
    suspend fun request(
        method: String,
        url: String,
        headers: Map<String, String> = emptyMap(),
        body: String? = null,
        contentType: String = "application/json",
    ): Result = withContext(Dispatchers.IO) {
        val payload = body ?: if (method == "PUT" || method == "POST") "" else null
        val builder = Request.Builder().url(url).header("Accept", "application/json")
        headers.forEach { (k, v) -> builder.header(k, v) }
        builder.method(method, payload?.toRequestBody(contentType.toMediaType()))
        val request = builder.build()
        withRetry {
            client.newCall(request).execute().use { res -> Result(res.code, res.body?.string().orEmpty()) }
        }
    }

    suspend fun get(url: String): String {
        val res = request("GET", url)
        if (!res.ok) throw IOException("HTTP ${res.code}")
        return res.body
    }

    suspend fun getJson(url: String): JsonElement = json.parseToJsonElement(get(url))

    fun form(vararg pairs: Pair<String, String>): String =
        pairs.joinToString("&") { "${enc(it.first)}=${enc(it.second)}" }

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
}

internal fun JsonElement?.asObj(): JsonObject? = this as? JsonObject
internal fun JsonElement?.asArr(): JsonArray? = this as? JsonArray
internal fun JsonObject.str(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
internal fun JsonObject.num(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull
internal fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
internal fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
internal fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray
