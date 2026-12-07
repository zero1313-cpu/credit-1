package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.data.export.ExportScope
import com.example.data.export.ImportMode
import com.example.data.export.ImportPreview
import com.example.domain.model.AppLanguage
import com.example.domain.model.AppSettings
import com.example.domain.model.AppThemeMode
import com.example.security.BiometricHelper
import com.example.ui.theme.GoldAccent
import com.example.ui.theme.LocalAppStrings
import com.example.ui.theme.OverdueRed
import com.example.ui.theme.PaidGreen
import com.example.ui.viewmodel.MainUiState
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: MainUiState,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onOpenReports: () -> Unit,
    onOpenReminders: () -> Unit,
    onSetPin: (String) -> Unit,
    onDisablePin: (String, (Boolean) -> Unit) -> Unit,
    onSetAutoLockSeconds: (Long) -> Unit,
    onSetBiometricEnabled: (Boolean) -> Unit,
    onLockNow: () -> Unit,
    onSyncNow: () -> Unit,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onChangePassword: (String, String, (Boolean) -> Unit) -> Unit,
    onDeleteAccount: (String, () -> Unit) -> Unit,
    onExportJson: (ExportScope) -> Unit,
    onTriggerImportJson: () -> Unit,
    pendingImportPreview: ImportPreview?,
    onDismissImportPreview: () -> Unit,
    onConfirmImport: (ImportPreview, ImportMode) -> Unit
) {
    val strings = LocalAppStrings.current
    val context = LocalContext.current
    val settings = state.settings
    val security = state.securityState
    val account = state.account
    val biometricSupported = remember(context) { BiometricHelper.isBiometricAvailable(context) }

    var showSetPinDialog by remember { mutableStateOf(false) }
    var showDisablePinDialog by remember { mutableStateOf(false) }
    var showConventionsDialog by remember { mutableStateOf(false) }
    var showAuditLogDialog by remember { mutableStateOf(false) }
    var showChangePasswordDialog by remember { mutableStateOf(false) }
    var showDeleteAccountDialog by remember { mutableStateOf(false) }

    Scaffold(topBar = { TopAppBar(title = { Text(strings.navSettings) }) }) { innerPadding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier.widthIn(max = 840.dp).fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    SettingsSectionCard(title = "Account", icon = Icons.Default.Badge) {
                        AccountSummary(
                            state = state,
                            onSignIn = onSignIn,
                            onSyncNow = onSyncNow,
                            onSignOut = onSignOut,
                            onChangePassword = { showChangePasswordDialog = true },
                            onDeleteAccount = { showDeleteAccountDialog = true }
                        )
                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                        Text(
                            "Your data",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        val sizeKb = state.dbSizeBytes / 1024
                        DetailRow(
                            "Local ledger",
                            "${state.persons.size} profiles • ${state.credits.size} credits • ${state.payments.size} payments • ${sizeKb} KB"
                        )
                        val lastBackup = if (settings.lastBackupTimestamp > 0L) {
                            DateFormat.getDateTimeInstance().format(Date(settings.lastBackupTimestamp))
                        } else "Never"
                        DetailRow("Last backup", lastBackup)
                        Button(
                            onClick = { onExportJson(ExportScope.ALL_DATA) },
                            modifier = Modifier.fillMaxWidth().testTag("settings_export_all_json")
                        ) {
                            Icon(Icons.Default.Backup, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(8.dp))
                            Text(strings.exportAllJson)
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedButton(
                                onClick = { onExportJson(ExportScope.TRANSACTIONS_ONLY) },
                                modifier = Modifier.weight(1f)
                            ) { Text(strings.exportTransactionsJson, maxLines = 1) }
                            OutlinedButton(
                                onClick = onTriggerImportJson,
                                modifier = Modifier.weight(1f).testTag("settings_import_json")
                            ) {
                                Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.size(4.dp))
                                Text(strings.importJson, maxLines = 1)
                            }
                        }
                        TextButton(onClick = { showAuditLogDialog = true }) {
                            Text("View audit log (${state.auditLogs.size})")
                        }
                    }
                }

                item {
                    SettingsSectionCard(title = "Appearance", icon = Icons.Default.Palette) {
                        Text("Theme", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                AppThemeMode.SYSTEM to strings.themeSystem,
                                AppThemeMode.LIGHT to strings.themeLight,
                                AppThemeMode.DARK to strings.themeDark
                            ).forEach { (mode, label) ->
                                FilterChip(
                                    selected = settings.theme == mode,
                                    onClick = { onUpdateSettings { it.copy(theme = mode) } },
                                    label = { Text(label) }
                                )
                            }
                        }
                        Text("Amount display", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = settings.displayDecimals == 2,
                                onClick = { onUpdateSettings { it.copy(displayDecimals = 2) } },
                                label = { Text("₹1,000.50") }
                            )
                            FilterChip(
                                selected = settings.displayDecimals == 0,
                                onClick = { onUpdateSettings { it.copy(displayDecimals = 0) } },
                                label = { Text("₹1,001") }
                            )
                        }
                        DetailRow("Currency", "INR (₹ — Indian formatting)")
                    }
                }

                item {
                    SettingsSectionCard(title = "Language", icon = Icons.Default.Translate) {
                        Text("App language / ऐप भाषा", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = settings.language == AppLanguage.HINDI,
                                onClick = { onUpdateSettings { it.copy(language = AppLanguage.HINDI) } },
                                label = { Text(strings.hindiLabel) },
                                modifier = Modifier.testTag("settings_lang_hindi")
                            )
                            FilterChip(
                                selected = settings.language == AppLanguage.ENGLISH,
                                onClick = { onUpdateSettings { it.copy(language = AppLanguage.ENGLISH) } },
                                label = { Text(strings.englishLabel) },
                                modifier = Modifier.testTag("settings_lang_english")
                            )
                        }
                    }
                }

                item {
                    SettingsSectionCard(title = "Notifications", icon = Icons.Default.Notifications) {
                        SettingsSwitchRow(
                            title = "Reminder notifications",
                            subtitle = "Alert me about scheduled payment reminders",
                            checked = settings.notificationsEnabled,
                            onCheckedChange = { value ->
                                onUpdateSettings { it.copy(notificationsEnabled = value) }
                            }
                        )
                        SettingsSwitchRow(
                            title = "Overdue alerts",
                            subtitle = "Highlight credits past their due date",
                            checked = settings.overdueAlertsEnabled,
                            onCheckedChange = { value ->
                                onUpdateSettings { it.copy(overdueAlertsEnabled = value) }
                            }
                        )
                        SettingsSwitchRow(
                            title = "Backup reminders",
                            subtitle = "Periodically remind me to export a backup",
                            checked = settings.backupReminderEnabled,
                            onCheckedChange = { value ->
                                onUpdateSettings { it.copy(backupReminderEnabled = value) }
                            }
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = onOpenReports, modifier = Modifier.weight(1f)) {
                                Text(strings.reportsAndAnalytics)
                            }
                            OutlinedButton(onClick = onOpenReminders, modifier = Modifier.weight(1f)) {
                                Text(strings.remindersTitle)
                            }
                        }
                    }
                }

                item {
                    SettingsSectionCard(title = "Security", icon = Icons.Default.Security) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("4-digit app PIN", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    if (security.hasPin) "Enabled — asked when the app opens" else "Not enabled",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            OutlinedButton(onClick = { showSetPinDialog = true }) {
                                Text(if (security.hasPin) "Change" else "Set PIN")
                            }
                        }
                        if (security.hasPin) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = onLockNow,
                                    modifier = Modifier.weight(1f).testTag("settings_lock_now_btn")
                                ) {
                                    Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.size(6.dp))
                                    Text(strings.lockNow)
                                }
                                OutlinedButton(
                                    onClick = { showDisablePinDialog = true },
                                    modifier = Modifier.weight(1f)
                                ) { Text(strings.disablePin) }
                            }
                            Text("Auto-lock", style = MaterialTheme.typography.labelMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(
                                    0L to "Now",
                                    30L to "30s",
                                    60L to "1m",
                                    300L to "5m",
                                    -1L to "Off"
                                ).forEach { (seconds, label) ->
                                    FilterChip(
                                        selected = security.autoLockSeconds == seconds,
                                        onClick = { onSetAutoLockSeconds(seconds) },
                                        label = { Text(label) }
                                    )
                                }
                            }
                            if (biometricSupported) {
                                SettingsSwitchRow(
                                    title = strings.unlockWithBiometric,
                                    subtitle = "Unlock with your device biometric",
                                    checked = security.biometricEnabled,
                                    onCheckedChange = onSetBiometricEnabled
                                )
                            }
                        }
                    }
                }

                item {
                    SettingsSectionCard(title = "About", icon = Icons.Default.Info) {
                        DetailRow("App", "Credit Logger")
                        DetailRow("Version", BuildConfig.VERSION_NAME)
                        DetailRow(
                            "Cloud sync",
                            when {
                                !state.account.isSignedIn -> "Not signed in"
                                !state.account.isOnline -> "Offline — queued"
                                else -> "Connected securely"
                            }
                        )
                        Text(
                            "Credit Logger keeps your ledger usable offline. When you sign in, " +
                                "records synchronize through an encrypted HTTPS account service; the " +
                                "app never contacts the database directly. Tokens are sealed with the " +
                                "Android Keystore and PIN secrets use PBKDF2-SHA256.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(onClick = { showConventionsDialog = true }) {
                            Text("Calculation conventions")
                        }
                    }
                }

                item { Spacer(Modifier.height(72.dp)) }
            }
        }
    }

    if (showSetPinDialog) {
        var pin1 by remember { mutableStateOf("") }
        var pin2 by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showSetPinDialog = false },
            title = { Text(strings.setPin) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = pin1,
                        onValueChange = { if (it.length <= 4 && it.all(Char::isDigit)) pin1 = it },
                        label = { Text("4-digit PIN") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("set_pin_input")
                    )
                    OutlinedTextField(
                        value = pin2,
                        onValueChange = { if (it.length <= 4 && it.all(Char::isDigit)) pin2 = it },
                        label = { Text("Confirm PIN") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("confirm_pin_input")
                    )
                    if (error != null) Text(error!!, color = OverdueRed, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        when {
                            pin1.length != 4 -> error = "PIN must be 4 digits"
                            pin1 != pin2 -> error = "PINs do not match"
                            else -> {
                                onSetPin(pin1)
                                showSetPinDialog = false
                            }
                        }
                    },
                    modifier = Modifier.testTag("save_pin_confirm_btn")
                ) { Text(strings.save) }
            },
            dismissButton = {
                TextButton(onClick = { showSetPinDialog = false }) { Text(strings.cancel) }
            }
        )
    }

    if (showDisablePinDialog) {
        var currentPin by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showDisablePinDialog = false },
            title = { Text(strings.disablePin) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = currentPin,
                        onValueChange = { if (it.length <= 4 && it.all(Char::isDigit)) currentPin = it },
                        label = { Text("Enter current PIN") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (error != null) Text(error!!, color = OverdueRed, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(onClick = {
                    onDisablePin(currentPin) { ok ->
                        if (ok) showDisablePinDialog = false else error = "Incorrect PIN"
                    }
                }) { Text(strings.confirm) }
            },
            dismissButton = {
                TextButton(onClick = { showDisablePinDialog = false }) { Text(strings.cancel) }
            }
        )
    }

    if (showChangePasswordDialog) {
        var currentPassword by remember { mutableStateOf("") }
        var newPassword by remember { mutableStateOf("") }
        var confirmPassword by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showChangePasswordDialog = false },
            title = { Text("Change password") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = currentPassword,
                        onValueChange = { currentPassword = it },
                        label = { Text("Current password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newPassword,
                        onValueChange = { newPassword = it },
                        label = { Text("New password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = confirmPassword,
                        onValueChange = { confirmPassword = it },
                        label = { Text("Confirm new password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "At least 8 characters with a letter and a number.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (error != null) Text(error!!, color = OverdueRed, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(onClick = {
                    when {
                        newPassword.length < 8 -> error = "Password must be at least 8 characters"
                        newPassword != confirmPassword -> error = "Passwords do not match"
                        else -> onChangePassword(currentPassword, newPassword) { ok ->
                            if (ok) showChangePasswordDialog = false else error = "Could not update password"
                        }
                    }
                }) { Text("Update") }
            },
            dismissButton = {
                TextButton(onClick = { showChangePasswordDialog = false }) { Text(strings.cancel) }
            }
        )
    }

    if (showDeleteAccountDialog) {
        var password by remember { mutableStateOf("") }
        var confirmation by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showDeleteAccountDialog = false },
            title = { Text("Delete account?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "This permanently removes the cloud copy of this account's ledger and signs " +
                            "this device out. Export a backup first if you need a copy."
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Account password (if set)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = confirmation,
                        onValueChange = { confirmation = it },
                        label = { Text("Type DELETE to confirm") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteAccount(password) { showDeleteAccountDialog = false }
                    },
                    enabled = confirmation == "DELETE",
                    colors = ButtonDefaults.buttonColors(containerColor = OverdueRed)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteAccountDialog = false }) { Text(strings.cancel) }
            }
        )
    }

    if (pendingImportPreview != null) {
        val preview = pendingImportPreview
        AlertDialog(
            onDismissRequest = onDismissImportPreview,
            title = { Text("Import preview") },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    Text("Schema version: v${preview.bundle.schemaVersion}")
                    Text("Profiles: ${preview.bundle.persons.size} (duplicates: ${preview.duplicatePersonIds})")
                    Text("Credits: ${preview.bundle.credits.size} (duplicates: ${preview.duplicateCreditIds})")
                    Text("Payments: ${preview.bundle.payments.size} (duplicates: ${preview.duplicatePaymentIds})")
                    Text("Events: ${preview.bundle.events.size} (duplicates: ${preview.duplicateEventIds})")
                    if (preview.sampleNames.isNotEmpty()) {
                        Text(
                            "Profiles: ${preview.sampleNames.joinToString(", ")}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (preview.missingReferenceWarnings.isNotEmpty()) {
                        HorizontalDivider()
                        Text("Warnings", color = OverdueRed, fontWeight = FontWeight.Bold)
                        preview.missingReferenceWarnings.take(5).forEach { warning ->
                            Text("• $warning", style = MaterialTheme.typography.labelSmall, color = OverdueRed)
                        }
                    }
                }
            },
            confirmButton = {
                val transactionsOnly = preview.bundle.exportScope == ExportScope.TRANSACTIONS_ONLY.name
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = !transactionsOnly,
                        onClick = { onConfirmImport(preview, ImportMode.REPLACE_ALL) },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = OverdueRed)
                    ) { Text(strings.replaceAll) }
                    Button(onClick = { onConfirmImport(preview, ImportMode.SAFE_MERGE) }) {
                        Text(strings.safeMerge)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissImportPreview) { Text(strings.cancel) }
            }
        )
    }

    if (showConventionsDialog) {
        AlertDialog(
            onDismissRequest = { showConventionsDialog = false },
            title = { Text("Calculation conventions") },
            text = {
                Text(
                    "1. Exact integer paise and BigDecimal arithmetic — no floating-point drift.\n\n" +
                        "2. Calendar anniversary rule: completed months run anniversary-to-anniversary. " +
                        "If a month lacks the start day, that month's final day is used.\n\n" +
                        "3. Partial periods: monthly rates prorate each day by 1 divided by the actual " +
                        "days in that calendar month; yearly rates use the actual days in the year.\n\n" +
                        "4. Ordered event replay: a payment or adjustment only affects periods from its " +
                        "effective date onward."
                )
            },
            confirmButton = { Button(onClick = { showConventionsDialog = false }) { Text("OK") } }
        )
    }

    if (showAuditLogDialog) {
        AlertDialog(
            onDismissRequest = { showAuditLogDialog = false },
            title = { Text("Audit log (${state.auditLogs.size})") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (state.auditLogs.isEmpty()) {
                        Text("No changes recorded yet.", style = MaterialTheme.typography.bodySmall)
                    }
                    state.auditLogs.take(40).forEach { log ->
                        Text(
                            "${log.entityType} • ${log.action}\n${log.newData.ifBlank { log.oldData }}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        HorizontalDivider()
                    }
                }
            },
            confirmButton = {
                Button(onClick = { showAuditLogDialog = false }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun AccountSummary(
    state: MainUiState,
    onSignIn: () -> Unit,
    onSyncNow: () -> Unit,
    onSignOut: () -> Unit,
    onChangePassword: () -> Unit,
    onDeleteAccount: () -> Unit
) {
    val account = state.account
    val session = account.session
    if (session == null) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Default.CloudOff, contentDescription = null, tint = GoldAccent)
                    Column {
                        Text("Local-only mode", fontWeight = FontWeight.Bold)
                        Text(
                            if (account.backendConfigured) {
                                "Everything works offline. Sign in to back up and sync across devices."
                            } else {
                                "Everything works offline. Account sync is not configured in this build."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (account.backendConfigured) {
                    Button(onClick = onSignIn, modifier = Modifier.fillMaxWidth()) {
                        Icon(
                            Icons.AutoMirrored.Filled.Login,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.size(8.dp))
                        Text("Sign in or create an account")
                    }
                }
            }
        }
        return
    }

    val user = session.user
    val initial = user.name.trim().firstOrNull()?.uppercase()
        ?: user.email.firstOrNull()?.uppercase()?.toString()
        ?: "?"
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .background(GoldAccent, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(initial, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSecondary)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(user.name.ifBlank { "Credit Logger user" }, fontWeight = FontWeight.Bold)
            Text(user.email, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                if (user.provider == "google") "Signed in with Google" else "Email account",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            if (account.isOnline) Icons.Default.CloudDone else Icons.Default.CloudOff,
            contentDescription = null,
            tint = if (account.isOnline) PaidGreen else OverdueRed
        )
    }

    SurfaceStatus(
        isOnline = account.isOnline,
        isSyncing = account.isSyncing,
        lastSyncAt = account.lastSyncAt,
        status = account.lastSyncStatus,
        error = account.lastError
    )

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        Button(
            onClick = onSyncNow,
            enabled = !account.isSyncing,
            modifier = Modifier.weight(1f)
        ) {
            Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.size(6.dp))
            Text(if (account.isSyncing) "Syncing…" else "Sync now")
        }
        OutlinedButton(onClick = onSignOut, modifier = Modifier.weight(1f)) {
            Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.size(6.dp))
            Text("Sign out")
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onChangePassword) { Text("Change password") }
        TextButton(
            onClick = onDeleteAccount,
            colors = ButtonDefaults.textButtonColors(contentColor = OverdueRed)
        ) {
            Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(14.dp))
            Spacer(Modifier.size(4.dp))
            Text("Delete account")
        }
    }
}

@Composable
private fun SurfaceStatus(
    isOnline: Boolean,
    isSyncing: Boolean,
    lastSyncAt: Long,
    status: String,
    error: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            when {
                isSyncing -> "Syncing your ledger…"
                !isOnline -> "Offline — changes are saved locally and queued"
                status.isBlank() -> "Ready to sync"
                else -> status
            },
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = if (!isOnline) OverdueRed else MaterialTheme.colorScheme.onSurface
        )
        if (lastSyncAt > 0L) {
            Text(
                "Last sync: ${DateFormat.getDateTimeInstance().format(Date(lastSyncAt))}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (error.isNotBlank()) {
            Text(error, style = MaterialTheme.typography.labelSmall, color = OverdueRed)
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    icon: ImageVector,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    Card(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(icon, contentDescription = title, tint = GoldAccent, modifier = Modifier.size(20.dp))
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                )
            }
            content()
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1.2f)
        )
    }
}
