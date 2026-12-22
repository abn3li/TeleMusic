package com.abn3li.telemusic.data.network

import com.abn3li.telemusic.data.settings.DnsResolver
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * The DNS picked in Settings > Connection, for everything the app loads from the web: YouTube,
 * lyrics, artwork, song streams, Spotify and updates. Telegram doesn't go through it (it reaches
 * its servers by address; a blocked Telegram needs the proxy).
 *
 * Asks the picked servers directly (plain DNS on port 53), keeps each answer for as long as it's
 * valid, and falls back to the phone's own DNS when the servers don't answer. Nothing runs until
 * a name is looked up.
 */
object AppDns : Dns {
    /** The saved choice; set once when the app starts. Read on each look-up, so a change applies at once. */
    @Volatile var settings: () -> Pair<DnsResolver, String> = { DnsResolver.SYSTEM to "" }

    private class Answer(val addresses: List<InetAddress>, val until: Long)
    private val answers = ConcurrentHashMap<String, Answer>()
    // Servers that didn't answer, and until when they're left alone: the phone's DNS is used at
    // once meanwhile, instead of waiting on them for every name.
    private val silent = ConcurrentHashMap<InetAddress, Long>()
    private const val SILENT_MS = 5 * 60_000L

    private const val TIMEOUT_MS = 2500
    private const val TYPE_A = 1
    private const val TYPE_AAAA = 28

    /** The servers asked for the current choice; empty means the phone's own DNS. */
    fun servers(): List<InetAddress> {
        val (resolver, custom) = runCatching { settings() }.getOrDefault(DnsResolver.SYSTEM to "")
        val raw = if (resolver == DnsResolver.CUSTOM) custom else resolver.dnsIps
        return raw.split(',', ' ', ';').map { it.trim() }.filter { it.isNotEmpty() }
            .mapNotNull { ip -> runCatching { if (isAddress(ip)) InetAddress.getByName(ip) else null }.getOrNull() }
    }

    override fun lookup(hostname: String): List<InetAddress> {
        val servers = servers()
        if (servers.isEmpty() || isAddress(hostname) || hostname == "localhost") return Dns.SYSTEM.lookup(hostname)
        val key = servers.joinToString(",") { it.hostAddress.orEmpty() } + "|" + hostname.lowercase()
        answers[key]?.let { if (it.until > System.currentTimeMillis()) return it.addresses else answers.remove(key) }
        val now = System.currentTimeMillis()
        for (server in servers) {
            if ((silent[server] ?: 0L) > now) continue
            val v4 = runCatching { query(server, hostname, TYPE_A) }.getOrNull()
            if (v4 == null) { silent[server] = System.currentTimeMillis() + SILENT_MS; continue }
            silent.remove(server)
            if (v4.missing) throw UnknownHostException("$hostname not found")
            val v6 = if (v4.addresses.isEmpty()) runCatching { query(server, hostname, TYPE_AAAA) }.getOrNull() else null
            val found = v4.addresses + v6?.addresses.orEmpty()
            if (found.isEmpty()) continue
            val ttl = minOf(v4.ttl, v6?.ttl ?: Long.MAX_VALUE).coerceIn(30, 3600)
            answers[key] = Answer(found, System.currentTimeMillis() + ttl * 1000)
            return found
        }
        // The picked servers didn't answer (or are blocked): the phone's own DNS rather than nothing.
        return Dns.SYSTEM.lookup(hostname)
    }

    private class Reply(val addresses: List<InetAddress>, val ttl: Long, val missing: Boolean)

    /** One question to one server over UDP. */
    private fun query(server: InetAddress, name: String, type: Int): Reply {
        val id = Random.nextInt(0x10000)
        val question = buildQuery(id, name, type)
        DatagramSocket().use { socket ->
            socket.soTimeout = TIMEOUT_MS
            socket.send(DatagramPacket(question, question.size, InetSocketAddress(server, 53)))
            val buffer = ByteArray(4096)
            while (true) {
                val packet = DatagramPacket(buffer, buffer.size)
                socket.receive(packet)
                if (packet.length < 12 || u16(buffer, 0) != id) continue
                return parse(buffer, packet.length, type)
            }
        }
    }

    private fun buildQuery(id: Int, name: String, type: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        fun short(v: Int) { out.write(v shr 8 and 0xFF); out.write(v and 0xFF) }
        short(id); short(0x0100); short(1); short(0); short(0); short(0)
        name.trimEnd('.').split('.').forEach { label ->
            val bytes = java.net.IDN.toASCII(label).toByteArray(Charsets.US_ASCII)
            require(bytes.size in 1..63)
            out.write(bytes.size); out.write(bytes)
        }
        out.write(0)
        short(type); short(1)
        return out.toByteArray()
    }

    private fun parse(b: ByteArray, length: Int, type: Int): Reply {
        val rcode = b[3].toInt() and 0x0F
        if (rcode == 3) return Reply(emptyList(), 60, missing = true)
        if (rcode != 0) error("DNS error $rcode")
        val questions = u16(b, 4)
        val answers = u16(b, 6)
        var at = 12
        repeat(questions) { at = skipName(b, at, length) + 4 }
        val found = ArrayList<InetAddress>()
        var ttl = Long.MAX_VALUE
        repeat(answers) {
            at = skipName(b, at, length)
            if (at + 10 > length) return@repeat
            val rType = u16(b, at)
            val rTtl = ((b[at + 4].toLong() and 0xFF) shl 24) or ((b[at + 5].toLong() and 0xFF) shl 16) or
                ((b[at + 6].toLong() and 0xFF) shl 8) or (b[at + 7].toLong() and 0xFF)
            val size = u16(b, at + 8)
            val data = at + 10
            if (data + size > length) return@repeat
            if (rType == type && (rType == TYPE_A && size == 4 || rType == TYPE_AAAA && size == 16)) {
                found += InetAddress.getByAddress(b.copyOfRange(data, data + size))
                ttl = minOf(ttl, rTtl)
            }
            at = data + size
        }
        return Reply(found, if (ttl == Long.MAX_VALUE) 60 else ttl, missing = false)
    }

    /** Past a name: plain labels, or a pointer back into the message (two bytes). */
    private fun skipName(b: ByteArray, start: Int, length: Int): Int {
        var at = start
        while (at < length) {
            val len = b[at].toInt() and 0xFF
            if (len == 0) return at + 1
            if (len and 0xC0 == 0xC0) return at + 2
            at += len + 1
        }
        return length
    }

    private fun u16(b: ByteArray, at: Int) = ((b[at].toInt() and 0xFF) shl 8) or (b[at + 1].toInt() and 0xFF)

    /** A literal IPv4 or IPv6 address (looked up as-is, never sent to a DNS server). */
    private val ipv4 = Regex("""\d{1,3}(\.\d{1,3}){3}""")
    private fun isAddress(text: String): Boolean =
        text.matches(ipv4) || (text.contains(':') && text.all { it.isLetterOrDigit() || it == ':' || it == '.' || it == '%' })
}

/** The one web client everything shares, so the picked DNS (and one connection pool) covers all of it. */
object AppHttp {
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder().dns(AppDns)
            .addInterceptor { chain -> com.abn3li.telemusic.data.settings.OfflineMode.check(); chain.proceed(chain.request()) }
            .build()
    }
}

