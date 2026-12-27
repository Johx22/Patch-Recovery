package com.patchrecovery.app.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.patchrecovery.app.domain.PatchResult

@Composable
fun ResultGuideCard(
    result: PatchResult,
    vbmetaExportMessage: String?,
    onExportVbmeta: () -> Unit
) {
    val context = LocalContext.current

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.CheckCircle, contentDescription = null)
                Text(
                    text = "Patched Successfully!",
                    style = MaterialTheme.typography.titleMedium
                )
            }

            Text(
                text = "Type: ${result.detectedType.displayName} • Patches applied: ${result.replacementCount} • AVB signed: ${if (result.avbSigned) "Yes (SHA256_RSA4096)" else "Skipped"}",
                style = MaterialTheme.typography.bodySmall
            )

            Text(
                text = "Saved to:\n• ${result.outputTarMd5Path}\n• ${result.outputImgPath}",
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (result.outputTarMd5Uri != null) {
                    OutlinedButton(
                        onClick = {
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "application/x-tar"
                                putExtra(Intent.EXTRA_STREAM, result.outputTarMd5Uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(share, "Share Odin .tar.md5"))
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null)
                        Spacer(modifier = Modifier.padding(3.dp))
                        Text("Share .tar.md5")
                    }
                }

                OutlinedButton(
                    onClick = onExportVbmeta,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Save vbmeta_disabled")
                }
            }

            if (vbmetaExportMessage != null) {
                Text(
                    text = vbmetaExportMessage,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            Text(
                text = "How to Flash with Odin (PC)",
                style = MaterialTheme.typography.titleSmall
            )
            Text(
                text = """
                    1. Unlock your Samsung bootloader in Developer Options → OEM Unlocking.
                    2. Copy the saved .tar.md5 (and vbmeta_disabled_R.tar if needed) to your PC.
                    3. Boot your phone into Download Mode and open Odin.
                    4. Load the patched .tar.md5 into the AP slot (and vbmeta_disabled_R.tar into USERDATA if your device requires disabled vbmeta).
                    5. Flash, then reboot to Recovery → Enter Fastboot to access fastbootd!
                """.trimIndent(),
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}
