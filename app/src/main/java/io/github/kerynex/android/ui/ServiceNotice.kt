package io.github.kerynex.android.ui

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.kerynex.android.R

val LocalServiceFeatures = compositionLocalOf { io.github.kerynex.android.core.ServiceFeatures() }

@Composable
fun ServiceNotice() {
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true }) { Text(stringResource(R.string.service_notice)) }
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(stringResource(R.string.service_notice)) },
            text = {
                Text(
                    stringResource(R.string.service_privacy) + "\n\n" +
                        stringResource(R.string.service_policy) + "\n\n" +
                        stringResource(R.string.qr_privacy),
                    modifier = Modifier.verticalScroll(rememberScrollState())
                )
            },
            confirmButton = {
                TextButton(onClick = { open = false }) { Text(stringResource(android.R.string.ok)) }
            }
        )
    }
}
