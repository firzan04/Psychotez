package id.psychotez.crash

/**
 * What happened when the app stopped, for the person who repairs it. Messages of errors are left out on purpose: some of them repeat the text
 * that could not be read, and that may be a question or an answer.
 */
fun crashText(error: Throwable, facts: List<Pair<String, String>>): String = buildString {
    for ((name, value) in facts) append(name).append(": ").append(value).append('\n')
    val seen = HashSet<Throwable>(); var now: Throwable? = error; var lines = 0
    while (now != null && seen.add(now) && seen.size <= 8) {
        append('\n').append(if (seen.size == 1) "" else "Caused by: ").append(now.javaClass.name).append('\n')
        for (place in now.stackTrace) { if (++lines > 300) return@buildString; append("  at ").append(place.className).append('.').append(place.methodName).append(" (").append(place.fileName ?: "?").append(':').append(place.lineNumber).append(")\n") }
        now = now.cause
    }
}
