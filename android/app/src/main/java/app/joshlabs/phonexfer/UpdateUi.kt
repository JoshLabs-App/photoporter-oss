package app.joshlabs.phonexfer

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

/** Checks once per launch and shows whatever step of the update the user is on. */
@Composable
fun UpdateHost() {
    if (!Updater.enabled) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { Updater.check(context, scope, manual = false) }

    when (val s = Updater.state) {
        Updater.State.Idle, Updater.State.Checking -> Unit
        Updater.State.UpToDate -> LaunchedEffect(s) {
            Toast.makeText(context, R.string.update_latest, Toast.LENGTH_SHORT).show()
            Updater.dismiss(context)
        }
        is Updater.State.Available -> UpdateDialog(
            release = s.release,
            confirm = stringResource(R.string.update_download),
            onConfirm = { Updater.download(context, scope, s.release) },
        )
        is Updater.State.Downloading -> UpdateDialog(
            release = s.release,
            progress = s.progress,
        )
        is Updater.State.Ready -> UpdateDialog(
            release = s.release,
            confirm = stringResource(R.string.update_install),
            onConfirm = { Updater.install(context, s.apk) },
        )
        is Updater.State.Failed -> if (s.release == null) {
            LaunchedEffect(s) {
                Toast.makeText(context, R.string.update_check_failed, Toast.LENGTH_SHORT).show()
                Updater.dismiss(context)
            }
        } else {
            UpdateDialog(
                release = s.release,
                message = stringResource(R.string.update_download_failed),
                confirm = stringResource(R.string.update_retry),
                onConfirm = { Updater.download(context, scope, s.release) },
            )
        }
    }
}

@Composable
private fun UpdateDialog(
    release: Updater.Release,
    confirm: String? = null,
    onConfirm: () -> Unit = {},
    progress: Float? = null,
    message: String? = null,
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = { if (progress == null) Updater.dismiss(context) },
        title = { Text(stringResource(R.string.update_title, release.versionName)) },
        text = {
            Column {
                Text(message ?: release.notes.ifBlank { stringResource(R.string.update_body) })
                if (progress != null) {
                    Spacer(Modifier.height(16.dp))
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(R.string.update_downloading, (progress * 100).toInt()),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            if (confirm != null) TextButton(onClick = onConfirm) { Text(confirm) }
        },
        dismissButton = {
            TextButton(onClick = { Updater.dismiss(context) }) { Text(stringResource(R.string.update_later)) }
        },
    )
}
