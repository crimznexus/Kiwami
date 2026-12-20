package ani.dantotsu.connections.anilist

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Serialize definition changes from the manager, settings and the membership sheet. */
object CustomListStore {
    private val writes = Mutex()

    fun names(anime: Boolean): List<String> =
        (if (anime) Anilist.animeCustomLists else Anilist.mangaCustomLists).orEmpty()

    private fun publish(anime: Boolean, names: List<String>) {
        if (anime) Anilist.animeCustomLists = names else Anilist.mangaCustomLists = names
    }

    fun valid(names: List<String>): Boolean =
        names.none { it.isBlank() } && names.distinctBy { it.trim().lowercase() }.size == names.size

    suspend fun create(anime: Boolean, name: String): Boolean {
        val before = names(anime)
        val after = before + name.trim()
        return if (anime) save(before, after, null, null) else save(null, null, before, after)
    }

    suspend fun save(
        beforeAnime: List<String>?, anime: List<String>?,
        beforeManga: List<String>?, manga: List<String>?
    ): Boolean {
        val user = Anilist.userid ?: return false
        return writes.withLock {
            if (user != Anilist.userid ||
                (anime != null && (beforeAnime != names(true) || !valid(anime))) ||
                (manga != null && (beforeManga != names(false) || !valid(manga)))
            ) return@withLock false
            val ok = withContext(Dispatchers.IO) {
                Anilist.mutation.updateCustomLists(anime, manga)
            }
            if (!ok || Anilist.userid != user) return@withLock false
            anime?.let { publish(true, it) }
            manga?.let { publish(false, it) }
            true
        }
    }

    suspend fun delete(anime: Boolean, name: String): Boolean {
        val user = Anilist.userid ?: return false
        return writes.withLock {
            if (user != Anilist.userid || name !in names(anime)) return@withLock false
            val ok = withContext(Dispatchers.IO) {
                Anilist.mutation.deleteCustomList(name, if (anime) "ANIME" else "MANGA")
            }
            if (!ok || Anilist.userid != user) return@withLock false
            publish(anime, names(anime) - name)
            true
        }
    }
}
