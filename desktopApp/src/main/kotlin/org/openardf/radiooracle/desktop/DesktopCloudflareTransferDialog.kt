/* MIT License - Copyright (c) 2026 OpenARDF contributors */
package org.openardf.radiooracle.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.Button
import androidx.compose.material.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.openardf.radiooracle.shared.publicresults.CloudflareSettingsTransfer

@Composable
internal fun DesktopCloudflareTransferDialog(settings: DesktopCloudflarePagesPublishSettings, onClose: () -> Unit) {
    val addresses = remember {
        runCatching { discoverDesktopEventFileTransferAddresses() }.getOrDefault(emptyList())
            .filter { CloudflareSettingsTransfer.localHost(it.host) }
    }
    var selected by remember { mutableStateOf(addresses.firstOrNull()) }
    DesktopAlertDialog(
        onDismissRequest = onClose,
        title = { Text("Transfer Cloudflare Settings") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val address = selected
                if (address == null) {
                    Text("Connect both devices to the same private network and try again.")
                } else {
                    Text("On Android, open Cloudflare Settings and choose Scan desktop QR code. Keep this code private. Anyone who scans it can receive the API token.")
                    if (addresses.size > 1) {
                        EnumPicker(address, addresses, { it.label }, { selected = it }, Modifier.fillMaxWidth())
                    }
                    key(address, settings) { TransferCode(address.host, settings) }
                }
            }
        },
        confirmButton = { Button(onClick = onClose) { Text("Close") } }
    )
}

@Composable
private fun TransferCode(host: String, settings: DesktopCloudflarePagesPublishSettings) {
    var server by remember { mutableStateOf<DesktopCloudflareTransfer?>(null) }
    // A switch of interface or closing the settings panel invalidates the previous code.
    DisposableEffect(Unit) {
        val listener = runCatching { DesktopCloudflareTransfer(settings, host) }.getOrNull()
        server = listener
        onDispose { listener?.close() }
    }
    val listener = server
    if (listener == null) {
        Text("Unable to start the transfer. Check the network connection.")
        return
    }
    var remaining by remember(listener) { mutableStateOf(listener.expiresAt - System.currentTimeMillis()) }
    LaunchedEffect(listener) {
        while (listener.isRunning && remaining > 0) {
            delay(500)
            remaining = listener.expiresAt - System.currentTimeMillis()
        }
        remaining = 0
    }
    if (remaining > 0 && listener.isRunning) {
        val bitmap = remember(listener) {
            runCatching { desktopEventFileTransferQrCode(listener.qr).toComposeImageBitmap() }.getOrNull()
        }
        if (bitmap != null) {
            Image(bitmap, "Private one-time transfer code", Modifier.size(300.dp))
            Text("Expires in ${(remaining + 999) / 1000} seconds")
        } else Text("Cannot display the transfer code.")
    } else Text("Code used or expired. Check Android for confirmation or close and start again.")
}
