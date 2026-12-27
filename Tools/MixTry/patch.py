# For a try: the app plays the made-up songs from the phone's /data/local/tmp/mixtry, as if YouTube had them.
base = 'android/app/src/main/java/com/onda/seaglass/'
def edit(path, old, new):
    text = open(base + path).read()
    assert text.count(old) == 1, (path, old)
    open(base + path, 'w').write(text.replace(old, new))
edit('playback/AudioSources.kt', '''        val source = when {
            dataSpec.uri.scheme == "content" -> wire(phone)
''', '''        if (videoId?.startsWith("mixtry") == true) {
            val folder = java.io.File("/data/local/tmp/mixtry")
            runCatching { java.io.File(folder, "delay").readText().trim().toLong() }.getOrNull()?.let { Thread.sleep(it) }
            val file = androidx.media3.datasource.FileDataSource()
            current = file
            return file.open(dataSpec.withUri(Uri.fromFile(java.io.File(folder, "$videoId.webm"))))
        }
        val source = when {
            dataSpec.uri.scheme == "content" -> wire(phone)
''')
edit('data/Streams.kt', '''    fun loudness(videoId: String): Double? = ''', '''    fun loudness(videoId: String): Double? = if (videoId.startsWith("mixtry")) 0.0 else ''')
edit('ui/AppRoot.kt', '''        "automix" -> {
''', '''        "mixtry" -> {
            com.onda.seaglass.data.Prefs.transition.set(
                if (request.query == "crossfade") com.onda.seaglass.data.SongTransition.CROSSFADE else com.onda.seaglass.data.SongTransition.AUTOMIX,
            )
            PlayerController.play((1..4).map { com.onda.seaglass.model.Track("mixtrysong$it", "Brano $it", listOf("Prova $it"), duration = 60.0) })
            delay(2_000)
            PlayerController.seek(12_000)
            app.openPlayer()
        }
        "automix" -> {
''')
