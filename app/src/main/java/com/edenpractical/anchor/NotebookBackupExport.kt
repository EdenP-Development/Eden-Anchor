package com.edenpractical.anchor

import org.json.JSONObject
import java.io.OutputStream

/** One-way export. The caller hands ownership of the passphrase to this worker. */
internal object NotebookBackupExport {
    const val FILE_NAME="Eden-Anchor-notebook.eabk"
    fun valid(passphrase:CharArray):Boolean =
        passphrase.size in 16..256 && passphrase.all { it in ' '..'~' } && passphrase.any { it!=' ' }
    fun write(snapshot:JSONObject,passphrase:CharArray,destination:()->OutputStream) {
        try {
            require(valid(passphrase))
            val archive=PortableSnapshot.seal(snapshot,passphrase)
            try {
                // Do not open/truncate a destination until validation and encryption succeeded.
                destination().use { it.write(archive);it.flush() }
            } finally { archive.fill(0) }
        } finally { passphrase.fill('\u0000') }
    }
}
