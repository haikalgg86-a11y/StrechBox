package com.stretchbox.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.stretchbox.app.core.WatchdogState
import com.stretchbox.app.ui.theme.MonoStyle
import com.stretchbox.app.ui.theme.StretchColors

@Composable
fun WatchdogDialog(
    state: WatchdogState.PendingConfirmation,
    onConfirm: () -> Unit,
    onRevert: () -> Unit,
) {
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = StretchColors.Surface,
                border = BorderStroke(1.5.dp, StretchColors.WatchdogAmber),
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "WATCHDOG KONFIRMASI",
                        style = MonoStyle.copy(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = StretchColors.WatchdogAmber,
                            letterSpacing = 1.sp,
                        ),
                    )
                    Text(
                        text = "${state.remainingSeconds}s",
                        style = MonoStyle.copy(
                            fontSize = 52.sp,
                            fontWeight = FontWeight.Bold,
                            color = StretchColors.WatchdogAmber,
                        ),
                    )
                    Text(
                        text = "${state.target.width} x ${state.target.height}  @  ${state.target.densityDpi} DPI",
                        style = MonoStyle.copy(
                            fontSize = 16.sp,
                            color = StretchColors.TextPrimary,
                        ),
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = "Jika tampilan rusak atau tidak bisa disentuh, biarkan hitung mundur selesai untuk reset otomatis ke resolusi native.",
                        fontSize = 13.sp,
                        color = StretchColors.TextSecondary,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = onRevert,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, StretchColors.ErrorRed),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = StretchColors.ErrorRed,
                            ),
                        ) {
                            Text("Reset Sekarang", fontWeight = FontWeight.SemiBold)
                        }
                        Button(
                            onClick = onConfirm,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = StretchColors.ActiveGreen,
                                contentColor = StretchColors.Background,
                            ),
                        ) {
                            Text("Pertahankan", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}
