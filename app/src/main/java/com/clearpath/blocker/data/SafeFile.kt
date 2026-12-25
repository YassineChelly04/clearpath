package com.clearpath.blocker.data

import java.io.File
import java.io.FileOutputStream
import java.io.IOException

sealed interface Loaded<out T> {
    data class Ok<T>(val value: T, val fromBackup: Boolean) : Loaded<T>
    data object Missing : Loaded<Nothing>
    data object Corrupt : Loaded<Nothing>
}

/** Atomic text file with one previous good copy. Plain java.io, so it is tested on the JVM. */
class SafeFile(private val dir: File, private val name: String) {
    private val main = File(dir, name)
    private val bak = File(dir, "$name.bak")
    private val tmp = File(dir, "$name.tmp")

    @Throws(IOException::class)
    fun write(text: String) {
        FileOutputStream(tmp).use {
            it.write(text.toByteArray())
            it.flush()
            it.fd.sync()
        }
        if (main.exists() && !main.renameTo(bak)) {
            bak.delete()
            main.renameTo(bak)
        }
        if (!tmp.renameTo(main)) throw IOException("rename failed: $name")
    }

    /** First file that parses wins. The tmp file is never read: it may be half written. */
    fun <T> read(parse: (String) -> T): Loaded<T> {
        for (f in listOf(main, bak)) {
            if (!f.exists()) continue
            runCatching { parse(f.readText()) }.onSuccess { return Loaded.Ok(it, fromBackup = f == bak) }
        }
        return if (main.exists() || bak.exists()) Loaded.Corrupt else Loaded.Missing
    }

    fun keepBadCopy() {
        runCatching { main.copyTo(File(dir, "$name.bad"), overwrite = true) }
    }
}
