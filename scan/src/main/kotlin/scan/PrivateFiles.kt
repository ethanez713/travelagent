package scan

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermissions

/** Mail, bookings and tokens are written owner-only, from the moment the file exists. */
object PrivateFiles {

    /** Replaces [path] in one step, so a crash leaves the old file or the new one. */
    fun write(path: Path, bytes: ByteArray) {
        val folder = path.toAbsolutePath().parent
        Files.createDirectories(folder)
        // Created owner-only wherever the filesystem has permissions, and the move keeps that.
        val temp = Files.createTempFile(folder, ".", ".tmp")
        try {
            Files.write(temp, bytes)
            Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temp)
        }
    }

    fun append(path: Path, text: String) {
        if (!Files.exists(path)) write(path, ByteArray(0))
        // Not Files.writeString: Android below 15 does not have it.
        Files.write(path, text.toByteArray(), StandardOpenOption.APPEND)
    }

    fun directory(path: Path) {
        Files.createDirectories(path)
        runCatching { Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rwx------")) }
    }
}
