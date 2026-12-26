package dev.parallax.desk

import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import kotlin.system.exitProcess

private val home: Path = Path.of(System.getProperty("user.home"))
val dataFolder: Path = (System.getenv("XDG_DATA_HOME")?.takeIf(String::isNotBlank)?.let(Path::of) ?: home.resolve(".local/share")).resolve("parallax")
val keyFile: Path = (System.getenv("XDG_CONFIG_HOME")?.takeIf(String::isNotBlank)?.let(Path::of) ?: home.resolve(".config")).resolve("parallax/retrieval.env")

fun main(args: Array<String>) {
    when (args.firstOrNull()) {
        "probe" -> {
            if (args.size != 3) usage()
            val links = Files.readAllLines(Path.of(args[1])).map(String::trim).filter { it.isNotEmpty() && !it.startsWith("#") }
            Store(dataFolder.resolve("desk.db")).use { ledger -> runBlocking { probe(links, Path.of(args[2]), ledger) } }
            exitProcess(0)
        }
        else -> usage()
    }
}

private fun usage(): Nothing {
    System.err.println("Usage: parallax-desk probe LINKS_FILE NEW_RESULTS_FOLDER")
    exitProcess(2)
}
