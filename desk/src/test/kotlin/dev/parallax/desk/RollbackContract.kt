package dev.parallax.desk

import java.nio.file.Path

/** Open only the disposable TypeScript restore supplied by the reference test. No scheduler or credentials. */
object RollbackContract {
    @JvmStatic fun main(args: Array<String>) {
        Store(Path.of(args.single())).use { store ->
            val story = checkNotNull(store.get("quarry"))
            check(story.asked.single { it.text == "Does this survive rollback?" }.waiting)
            check(store.job(story.id) == Job(story.id, Step.READ_MORE, 1800000000123L, 2))
            check(store.settings().searches == 123)
            check(store.count(Usage.AI, 0) == 2)
            check(store.get("removed") == null)
            store.change(story.id) { it.copy(seenAt = 1800000000456L) }
            store.add(Usage.AI, 1800000000456L)
        }
    }
}
