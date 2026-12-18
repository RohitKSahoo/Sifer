package com.rohit.sifer.ui

import android.Manifest
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

@Composable
fun PermissionSetupDialog(
    viewModel: SiferViewModel,
    onDismiss: () -> Unit,
    onAllGranted: () -> Unit = onDismiss
) {
    val context = LocalContext.current
    val hasLocation by viewModel.hasLocationPermission
    val hasBgLocation by viewModel.hasBackgroundLocationPermission
    val hasDnd by viewModel.hasDndPermission
    val hasPostNotif by viewModel.hasPostNotificationsPermission

    var requestedLocationOnce by remember { mutableStateOf(false) }
    var requestedNotifOnce by remember { mutableStateOf(false) }

    val foregroundLocationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        viewModel.refreshPermissionStates()
        val fineGranted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true
        if (!fineGranted) {
            Toast.makeText(context, "Precise location is needed for Havens.", Toast.LENGTH_SHORT).show()
            if (requestedLocationOnce) {
                viewModel.openLocationSettings()
            }
        }
        requestedLocationOnce = true
    }

    val backgroundLocationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.refreshPermissionStates()
        if (!granted) {
            Toast.makeText(context, "Allow 'All the time' in Settings for background protection.", Toast.LENGTH_LONG).show()
        }
    }

    val postNotificationsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.refreshPermissionStates()
        if (!granted) {
            Toast.makeText(context, "Notifications let Sifer alert you on Haven changes.", Toast.LENGTH_SHORT).show()
            if (requestedNotifOnce) {
                viewModel.openLocationSettings()
            }
        }
        requestedNotifOnce = true
    }

    val locationReady = hasLocation && hasBgLocation
    val totalSteps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) 3 else 2
    val readyCount = (if (locationReady) 1 else 0) +
        (if (hasDnd) 1 else 0) +
        (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && hasPostNotif) 1 else 0)

    LaunchedEffect(locationReady, hasDnd, hasPostNotif) {
        if (locationReady && hasDnd && hasPostNotif) {
            onAllGranted()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(modifier = Modifier.padding(16.dp)) {
            NeoBrutalCard(
                backgroundColor = SiferColors.White,
                shadowOffset = 8.dp,
                padding = 0.dp
            ) {
                Column {
                    // Header Bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(SiferColors.Black)
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "PROTECT THIS HAVEN",
                            color = SiferColors.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.8.sp
                        )
                        SiferBadge(
                            text = "$readyCount/$totalSteps READY",
                            backgroundColor = if (readyCount == totalSteps) SiferColors.Green else SiferColors.Yellow,
                            textColor = SiferColors.Black
                        )
                    }

                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Grant these permissions so Sifer can silence your phone automatically in the background.",
                            fontSize = 11.sp,
                            color = SiferColors.TextSecondary,
                            lineHeight = 16.sp
                        )

                        // 1. Combined Location (Precise + Always Allow)
                        CompactPermissionRow(
                            icon = Icons.Default.LocationOn,
                            title = if (!hasLocation) "PRECISE LOCATION" else "BACKGROUND LOCATION",
                            subtitle = when {
                                !hasLocation -> "Step 1/2: Detect your Haven boundaries."
                                !hasBgLocation -> "Step 2/2: Tap & choose 'Allow all the time'."
                                else -> "Always-on boundary detection active."
                            },
                            isGranted = locationReady,
                            onClick = {
                                if (!hasLocation) {
                                    foregroundLocationLauncher.launch(
                                        arrayOf(
                                            Manifest.permission.ACCESS_FINE_LOCATION,
                                            Manifest.permission.ACCESS_COARSE_LOCATION
                                        )
                                    )
                                } else if (!hasBgLocation) {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                        Toast.makeText(context, "Select 'Allow all the time' in Location settings.", Toast.LENGTH_LONG).show()
                                        viewModel.openLocationSettings()
                                    } else if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) {
                                        backgroundLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                                    }
                                }
                            }
                        )

                        // 2. DND Access
                        CompactPermissionRow(
                            icon = Icons.Default.DoNotDisturbOn,
                            title = "DO NOT DISTURB ACCESS",
                            subtitle = if (hasDnd) "Sifer can toggle Silent / DND." else "Allows auto-muting when entering a Haven.",
                            isGranted = hasDnd,
                            onClick = { if (!hasDnd) viewModel.openDndSettings() }
                        )

                        // 3. Notifications (API 33+)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            CompactPermissionRow(
                                icon = Icons.Default.Notifications,
                                title = "NOTIFICATIONS",
                                subtitle = if (hasPostNotif) "Status & transition alerts enabled." else "Keeps protection live & alerts on entry.",
                                isGranted = hasPostNotif,
                                onClick = {
                                    if (!hasPostNotif) {
                                        postNotificationsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                }
                            )
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        SiferButton(
                            text = if (readyCount == totalSteps) "DONE" else "LATER",
                            backgroundColor = if (readyCount == totalSteps) SiferColors.Green else SiferColors.White,
                            textColor = SiferColors.Black,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = onDismiss
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactPermissionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    isGranted: Boolean,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isGranted) SiferColors.Green.copy(alpha = 0.18f) else SiferColors.Grey)
            .border(2.dp, SiferColors.Black)
            .clickable(interactionSource = interactionSource, indication = null) { onClick() }
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .border(1.5.dp, SiferColors.Black)
                .background(SiferColors.White),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = SiferColors.Black, modifier = Modifier.size(18.dp))
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 12.sp,
                fontWeight = FontWeight.Black,
                color = SiferColors.Black
            )
            Text(
                text = subtitle,
                fontSize = 10.sp,
                color = SiferColors.TextSecondary,
                lineHeight = 13.sp
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Icon(
            imageVector = if (isGranted) Icons.Default.CheckCircle else Icons.Default.ArrowForward,
            contentDescription = null,
            tint = if (isGranted) SiferColors.Green else SiferColors.Black,
            modifier = Modifier.size(18.dp)
        )
    }
}
