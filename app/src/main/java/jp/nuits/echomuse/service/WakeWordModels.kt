package jp.nuits.echomuse.service

import android.content.Context
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Copy packaged models into private storage for the native file-based loader. */
internal object WakeWordModels {
    @Synchronized
    fun file(context: Context, name: String): File {
        require(name == "seia.pte" || name == "alexa.pte")
        val dir = File(context.filesDir, "wakeword")
        check(dir.isDirectory || dir.mkdirs())
        val out = File(dir, name)
        val bytes = context.assets.open("wakeword/$name").use { it.readBytes() }
        require(bytes.isNotEmpty())
        if (!out.isFile || !out.readBytes().contentEquals(bytes)) {
            val temp = File(dir, "$name.tmp")
            temp.writeBytes(bytes)
            Files.move(temp.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        return out
    }
}
