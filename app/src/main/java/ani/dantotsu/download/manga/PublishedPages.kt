package ani.dantotsu.download.manga

private val imageExtensions = setOf("jpg", "jpeg", "webp", "png", "avif", "gif")

internal fun isPublishedPage(name: String): Boolean =
    !name.startsWith(".") && name.substringAfterLast('.', "").lowercase() in imageExtensions

internal val pageNameOrder = compareBy<String>(
    { it.substringBeforeLast('.').toIntOrNull() ?: Int.MAX_VALUE },
    { it }
)
