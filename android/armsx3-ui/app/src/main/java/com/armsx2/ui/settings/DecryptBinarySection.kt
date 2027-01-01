package com.armsx2.ui.settings

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.armsx2.i18n.I18n
import com.armsx2.i18n.str
import com.armsx2.runtime.MainActivityRuntime
import com.armsx2.ui.xmb.LocalXmbCollector
import com.armsx2.ui.xmb.XmbCollected
import com.armsx2.ui.xmb.XmbDialogs
import com.armsx2.ui.xmb.XmbNode
import com.armsx3.core.ARMSX3
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Core result code to message key; null means decrypted. Keep in step
 *  with android/src/decrypt_binary.h. */
internal object DecryptBinaryResult {
    fun messageKey(code: Int): String? = when (code) {
        0 -> null
        1 -> "decrypt.notSelf"
        2 -> "decrypt.failed"
        3 -> "decrypt.writeFailed"
        4 -> "decrypt.inputUnreadable"
        else -> "decrypt.unsupported"
    }

    /** EBOOT.BIN -> EBOOT.elf, as desktop RPCS3 names the output. */
    fun outputName(inputName: String): String {
        val base = inputName.substringBeforeLast('.', inputName)
            .filter { it.isLetterOrDigit() || it == '_' || it == '-' }
        return (base.ifBlank { "decrypted" }) + ".elf"
    }
}

/**
 * Decrypt one executable from the user's own copy, like RPCS3's
 * Utilities > Decrypt PS3 Binaries.
 *
 * The picker hands back a content URI and the core opens paths, so the
 * picked file is copied into the cache first and decrypted there. Only
 * on success is the user asked where to save the ELF; cancelling that
 * keeps the decrypted file in the cache and says where it is, rather
 * than throwing the work away. A failure names its reason and leaves
 * no output, which the core side guarantees.
 */
@Composable
fun DecryptBinarySection() {
    val context = LocalContext.current
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(false) }
    var decrypted by remember { mutableStateOf<File?>(null) }

    fun show(text: String, error: Boolean) {
        message = text
        messageIsError = error
    }

    val savePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        val file = decrypted ?: return@rememberLauncherForActivityResult
        if (uri == null) {
            show(I18n.get("decrypt.kept").format(file.absolutePath), error = false)
            return@rememberLauncherForActivityResult
        }
        busy = true
        MainActivityRuntime.invoke {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        file.inputStream().use { it.copyTo(out) }
                    } ?: error("no output stream")
                }.isSuccess
            }
            busy = false
            if (saved) {
                show(I18n.get("decrypt.saved").format(file.name), error = false)
            } else {
                show(I18n.get("decrypt.kept").format(file.absolutePath), error = true)
            }
        }
    }

    val decrypt: (Uri) -> Unit = { uri ->
        busy = true
        message = null
        MainActivityRuntime.invoke {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = File(context.cacheDir, "decrypt").apply { mkdirs() }
                    val inputName = displayName(context, uri) ?: "EBOOT.BIN"
                    val input = File(dir, "input.bin")
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        input.outputStream().use { stream.copyTo(it) }
                    } ?: error("no input stream")
                    val output = File(dir, DecryptBinaryResult.outputName(inputName))
                    val code = ARMSX3.instance.decryptBinary(input.absolutePath, output.absolutePath)
                    code to output
                }
            }
            busy = false
            result.onSuccess { (code, output) ->
                val key = DecryptBinaryResult.messageKey(code)
                if (key == null) {
                    decrypted = output
                    savePicker.launch(output.name)
                } else {
                    show(I18n.get(key), error = true)
                }
            }.onFailure {
                show(I18n.get("decrypt.copyFailed"), error = true)
            }
        }
    }

    // */* rather than a MIME type: Android has no type for a PS3
    // executable, and a filtered picker would grey the file out.
    val pickPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let(decrypt) }

    LocalXmbCollector.current?.let { c ->
        val ok = str("action.ok")
        LaunchedEffect(message) {
            val text = message ?: return@LaunchedEffect
            XmbDialogs.target()?.tell(text, ok, error = messageIsError)
            message = null
        }
        XmbCollected(
            c,
            XmbNode.Action(
                "xmb.decryptBinary",
                str("decrypt.title"),
                c.icon,
                if (busy) str("decrypt.working") else str("decrypt.desc"),
            ) {
                if (!busy) runCatching { pickPicker.launch(arrayOf("*/*")) }
            },
        )
        return
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.46f)),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(str("decrypt.title"), style = MaterialTheme.typography.titleMedium)
            Text(
                str("decrypt.desc"),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            message?.let {
                Spacer(Modifier.height(8.dp))
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (messageIsError) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.height(8.dp))
            if (busy) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(Modifier.size(20.dp))
                    Text(
                        str("decrypt.working"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                val pick = { pickPicker.launch(arrayOf("*/*")) }
                OutlinedButton(
                    onClick = pick,
                    modifier = Modifier.controllerFocusable(
                        "app.decryptBinary",
                        RoundedCornerShape(13.dp),
                        onConfirm = pick,
                    ),
                ) {
                    Text(str("decrypt.pick"))
                }
            }
        }
    }
}

private fun displayName(context: android.content.Context, uri: Uri): String? =
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }.getOrNull()
