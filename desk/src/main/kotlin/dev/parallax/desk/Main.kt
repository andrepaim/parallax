package dev.parallax.desk

import kotlinx.coroutines.*
import java.net.BindException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import kotlin.concurrent.thread
import kotlin.system.exitProcess

private val home: Path = Path.of(System.getProperty("user.home"))
val dataFolder: Path = (System.getenv("XDG_DATA_HOME")?.takeIf(String::isNotBlank)?.let(Path::of) ?: home.resolve(".local/share")).resolve("parallax")
val keyFile: Path = (System.getenv("XDG_CONFIG_HOME")?.takeIf(String::isNotBlank)?.let(Path::of) ?: home.resolve(".config")).resolve("parallax/retrieval.env")

fun main(args: Array<String>) {
    when (args.firstOrNull()) {
        "phase0" -> {
            val snapshot = args.contentEquals(arrayOf("phase0", "snapshot"))
            if (!snapshot && !onlyOne()) error("Stop Parallax before running Phase 0.")
            Store(dataFolder.resolve("desk.db"), readOnly = snapshot).use { ledger ->
                runBlocking { phaseZero(args.drop(1), ledger) }
            }
            exitProcess(0)
        }
        "probe" -> {
            if (args.size != 3) usage()
            val links = Files.readAllLines(Path.of(args[1])).map(String::trim).filter { it.isNotEmpty() && !it.startsWith("#") }
            if (!onlyOne()) { System.err.println("Parallax is running. Stop it first, because both count towards the same limits."); exitProcess(1) }
            Store(dataFolder.resolve("desk.db")).use { ledger -> runBlocking { probe(links, Path.of(args[2]), ledger) } }
            exitProcess(0)
        }
        null, "serve" -> serve(args.getOrNull(1)?.let { it.toIntOrNull()?.takeIf { port -> port in 1024..65535 } ?: usage() } ?: 4747)
        else -> usage()
    }
}

/** Held for as long as the program runs. Without a reference the JVM would close the file and give the lock away. */
private lateinit var running: FileChannel
private val lockFile get() = dataFolder.resolve("desk.lock")

/** Two processes would run every job twice and count their calls past each other. */
private fun onlyOne(): Boolean {
    Files.createDirectories(dataFolder)
    running = FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE)
    return running.tryLock() != null
}

private fun serve(port: Int) {
    val access = WebAccess.load(keyFile.parent)
    val address = access.google?.origin ?: "http://127.0.0.1:$port"
    if (!onlyOne()) { println("Parallax is already running. Open ${Files.readString(lockFile).ifBlank { "the address it printed when it started" }}"); exitProcess(0) }
    val store = Store(dataFolder.resolve("desk.db"))
    store.purge(System.currentTimeMillis() - 7 * DAY)
    val usage = Usage(store, store::settings)
    val monid = Monid({ Monid.keyFrom(keyFile) }, usage)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    lateinit var engine: Engine
    val server = try { Server(store, { engine }, usage, monid, port, access) } catch (_: BindException) {
        System.err.println("Port $port is in use. Choose another: parallax-desk serve 4748"); exitProcess(1)
    }
    engine = Engine(store, Readers(monid), monid, Codex(usage), scope, changed = server::changed)
    engine.start(); server.start()
    running.truncate(0).write(ByteBuffer.wrap(address.toByteArray()), 0)
    if (!monid.available) println("No Monid key in $keyFile, so Parallax can’t search for reporting.")
    println("Parallax is running at $address\nPress Ctrl+C to stop. Unfinished stories continue next time.")
    Runtime.getRuntime().addShutdownHook(thread(start = false) { server.close(); runBlocking { withTimeoutOrNull(3000) { scope.coroutineContext.job.cancelAndJoin() } }; store.close() })
}
private fun usage(): Nothing {
    System.err.println("Usage: parallax-desk [serve [PORT]]\n       parallax-desk probe LINKS_FILE NEW_RESULTS_FOLDER\n       parallax-desk phase0 check|usage|snapshot|search|ai|web|read LINKS|load LINKS RUN_NAME")
    exitProcess(2)
}
