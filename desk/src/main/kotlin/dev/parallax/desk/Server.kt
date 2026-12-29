package dev.parallax.desk

import com.google.gson.Gson
import com.google.gson.JsonParser
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

private class Refused(val code: Int, message: String) : Exception(message)

private const val SESSION = "__Host-parallax"
private const val STATE = "__Host-parallax-state"

private fun HttpExchange.cookie(name: String) = requestHeaders["Cookie"].orEmpty()
    .flatMap { it.split(';') }.map { it.trim() }.filter { it.startsWith("$name=") }
    .singleOrNull()?.substringAfter('=')

private fun HttpExchange.parameter(name: String) = requestURI.rawQuery.orEmpty().split('&')
    .filter { it.startsWith("$name=") }.singleOrNull()?.let { URLDecoder.decode(it.substringAfter('='), Charsets.UTF_8) }

/** Local by default. An HTTPS origin requires Google sign-in even on the internal Docker network. */
internal class Server(private val store: Store, private val engine: () -> Engine, private val usage: Usage, private val monid: Monid,
    port: Int, access: WebAccess = WebAccess()) : AutoCloseable {
    private val google = access.google
    private val gson = Gson()
    private val http = HttpServer.create(InetSocketAddress(InetAddress.getByName(access.bind), port), 50)
    private val pool = Executors.newCachedThreadPool { java.lang.Thread(it).apply { isDaemon = true } }
    private val listeners = CopyOnWriteArraySet<LinkedBlockingQueue<String>>()
    val port: Int get() = http.address.port
    private val hosts by lazy { setOf("127.0.0.1:${this.port}", "localhost:${this.port}") }

    fun start() { http.executor = pool; http.createContext("/") { it.use(::handle) }; http.start() }
    override fun close() { http.stop(0); pool.shutdownNow() }
    fun changed(id: String) { for (queue in listeners) if (queue.size < 100 && id !in queue) queue.add(id) }

    private fun handle(exchange: HttpExchange) {
        try {
            val host = exchange.requestHeaders["Host"]?.singleOrNull()?.lowercase()
            val origins = exchange.requestHeaders["Origin"]
            val origin = origins?.singleOrNull()
            if (google != null) {
                if (host != google.origin.removePrefix("https://")) throw Refused(403, "Wrong host.")
                if ((origins != null || exchange.requestMethod == "POST") && origin != google.origin)
                    throw Refused(403, "This request did not come from Parallax.")
                if (authenticate(exchange, google)) return
            } else {
                if (host !in hosts) throw Refused(403, "Open Parallax at http://127.0.0.1:$port.")
                if (exchange.requestMethod == "POST" && (origin == null || !origin.startsWith("http://") || origin.removePrefix("http://") !in hosts))
                    throw Refused(403, "This request did not come from Parallax.")
            }
            when (exchange.requestMethod) {
                "GET" -> get(exchange)
                "POST" -> {
                    if (exchange.requestHeaders.getFirst("Content-Type")?.substringBefore(';')?.trim() != "application/json") throw Refused(415, "Send JSON.")
                    post(exchange)
                }
                else -> throw Refused(405, "Not allowed.")
            }
        } catch (error: Refused) { reply(exchange, error.code, mapOf("error" to error.message))
        } catch (error: IOException) { runCatching { reply(exchange, 400, mapOf("error" to (error.message ?: "That did not work."))) }
        } catch (error: Exception) {
            System.err.println("Request failed: ${error.javaClass.simpleName}")
            runCatching { reply(exchange, 500, mapOf("error" to "Something went wrong. Try again.")) }
        }
    }

    /** Only static assets and the two OAuth GETs are public. All other requests need a live session. */
    private fun authenticate(exchange: HttpExchange, auth: GoogleAuth): Boolean {
        val path = exchange.requestURI.path
        if (exchange.requestMethod == "GET") {
            when (path) {
                LOGIN -> {
                    val target = auth.start()
                    exchange.responseHeaders.add("Set-Cookie", "$STATE=${target.queryParameter("state")}; Path=/; Max-Age=$STATE_SECONDS; HttpOnly; Secure; SameSite=Lax")
                    redirect(exchange, target.toString())
                    return true
                }
                CALLBACK -> {
                    val token = auth.finish(exchange.cookie(STATE), exchange.parameter("state"), exchange.parameter("code"))
                    exchange.responseHeaders.add("Set-Cookie", "$STATE=; Path=/; Max-Age=0; HttpOnly; Secure; SameSite=Lax")
                    if (token != null) sessionCookie(exchange, token, SESSION_SECONDS)
                    redirect(exchange, if (token != null) "/" else "/sign-in.html#denied")
                    return true
                }
                in files -> return false
            }
        }
        if (!auth.valid(exchange.cookie(SESSION))) throw Refused(401, "Sign in with Google.")
        return false
    }

    private fun sessionCookie(exchange: HttpExchange, value: String, seconds: Int) {
        exchange.responseHeaders.add("Set-Cookie", "$SESSION=$value; Path=/; Max-Age=$seconds; HttpOnly; Secure; SameSite=Strict")
    }

    private fun redirect(exchange: HttpExchange, url: String) {
        headers(exchange, "text/plain")
        exchange.responseHeaders.set("Location", url)
        exchange.sendResponseHeaders(303, -1)
    }

    private fun get(exchange: HttpExchange) {
        val path = exchange.requestURI.path
        when {
            path in files -> {
                val (name, type) = files.getValue(path)
                send(exchange, 200, type, Server::class.java.getResourceAsStream("/web/$name")!!.use { it.readBytes() })
            }
            path == "/api/desk" -> {
                val jobs = store.jobs().associateBy { it.story }
                reply(exchange, 200, mapOf("rows" to store.stories().map { it.row(jobs[it.id], engine().busy(it.id)) }.ordered(), "search" to monid.available))
            }
            path == "/api/settings" -> reply(exchange, 200, settings())
            path == "/api/events" -> events(exchange)
            path.startsWith("/api/story/") -> reply(exchange, 200, view(path.removePrefix("/api/story/")))
            else -> throw Refused(404, "Nothing here.")
        }
    }
    private fun view(id: String): StoryView = System.currentTimeMillis().let { at -> store.get(id)?.view(store.job(id), engine().busy(id), at) } ?: throw Refused(404, "This story is no longer on the desk.")
    private fun settings() = mapOf("limits" to store.settings(), "used" to mapOf("searches" to usage.today(Usage.SEARCH), "aiRequests" to usage.today(Usage.AI),
        "social" to usage.today(Usage.SOCIAL)), "search" to monid.available, "googleSignIn" to (google != null))

    private fun post(exchange: HttpExchange) {
        val raw = exchange.requestBody.readNBytes(200_001)
        if (raw.size > 200_000) throw Refused(413, "That text is too long.")
        val body = try { JsonParser.parseString(raw.decodeToString()).asJsonObject } catch (_: RuntimeException) { throw Refused(400, "Send JSON.") }
        val path = exchange.requestURI.path
        if (path == LOGOUT && google != null) {
            google.logout(checkNotNull(exchange.cookie(SESSION)))
            sessionCookie(exchange, "", 0)
            return reply(exchange, 200, emptyMap<String, Any>())
        }
        if (path == "/api/save") return reply(exchange, 200, mapOf("saved" to engine().save(body.text("text")).map { (story, new) -> mapOf("id" to story.id, "new" to new) }))
        if (path == "/api/settings") {
            fun limit(key: String) = body.text(key).takeIf { Regex("""\d{1,4}""").matches(it) }?.toInt()?.takeIf { it <= 2000 } ?: throw Refused(400, "Use a whole number from 0 to 2000.")
            store.save(Settings(limit("searches")))
            return reply(exchange, 200, settings())
        }
        val parts = path.removePrefix("/api/story/").split('/')
        if (!path.startsWith("/api/story/") || parts.size != 2) throw Refused(404, "Nothing here.")
        val (id, action) = parts
        if (action == "restore") { engine().restore(id); return reply(exchange, 200, view(id)) }
        if (store.get(id) == null) throw Refused(404, "This story is no longer on the desk.")
        when (action) {
            "seen" -> engine().seen(id, body.get("at")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asLong ?: throw Refused(400, "Say which version was seen."))
            "refresh" -> engine().refresh(id)
            "follow" -> engine().follow(id, body.get("on")?.asBoolean ?: true)
            "move" -> engine().move(id, body.number("saying"), body.number("position"))
            "text" -> runBlocking { engine().paste(id, body.number("source").takeIf { it > 0 }, body.text("text")) }
            "ask" -> engine().ask(id, body.text("question"))
            "again" -> engine().askAgain(id, body.number("question"))
            "forget" -> engine().forget(id, body.number("question"))
            "delete" -> { runBlocking { engine().delete(id) }; return reply(exchange, 200, emptyMap<String, Any>()) }
            else -> throw Refused(404, "Nothing here.")
        }
        reply(exchange, 200, view(id))
    }

    /** Tells the page which story changed. The page then asks for it, so nothing is lost if the connection drops. */
    private fun events(exchange: HttpExchange) {
        val session = exchange.cookie(SESSION)
        val queue = LinkedBlockingQueue<String>()
        headers(exchange, "text/event-stream")
        exchange.sendResponseHeaders(200, 0)
        listeners.add(queue)
        try {
            val out = exchange.responseBody
            out.write("retry: 2000\n\ndata: \n\n".toByteArray()); out.flush()
            while (true) {
                val id = queue.poll(20, TimeUnit.SECONDS)
                if (google != null && !google.valid(session)) break
                out.write((if (id == null) ": still here\n\n" else "data: $id\n\n").toByteArray()); out.flush()
            }
        } catch (_: IOException) { } catch (_: InterruptedException) { } finally { listeners.remove(queue) }
    }

    private fun headers(exchange: HttpExchange, type: String) = exchange.responseHeaders.run {
        set("Content-Type", type); set("Cache-Control", "no-store"); set("X-Content-Type-Options", "nosniff"); set("Referrer-Policy", "no-referrer")
        set("Cross-Origin-Resource-Policy", "same-origin"); set("X-Frame-Options", "DENY")
        set("Content-Security-Policy", "default-src 'none'; script-src 'self'; connect-src 'self'; style-src 'self' https://fonts.googleapis.com; font-src https://fonts.gstatic.com; img-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'")
    }
    private fun send(exchange: HttpExchange, code: Int, type: String, bytes: ByteArray) {
        headers(exchange, type)
        exchange.sendResponseHeaders(code, bytes.size.toLong())
        exchange.responseBody.write(bytes)
    }
    private fun reply(exchange: HttpExchange, code: Int, value: Any) = send(exchange, code, "application/json; charset=utf-8", gson.toJson(value).toByteArray())

    companion object {
        private val files = mapOf("/" to ("index.html" to "text/html; charset=utf-8"), "/desk.css" to ("desk.css" to "text/css; charset=utf-8"),
            "/sign-in.html" to ("sign-in.html" to "text/html; charset=utf-8"),
            "/story.webp" to ("story.webp" to "image/webp"),
            "/desk.js" to ("desk.js" to "text/javascript; charset=utf-8"), "/icon.svg" to ("icon.svg" to "image/svg+xml"))
    }
}
