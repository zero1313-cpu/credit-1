package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.remote.ForgotPasswordResult
import com.example.security.GoogleSignInHelper
import com.example.ui.theme.GoldAccent
import com.example.ui.theme.NavyCard
import com.example.ui.theme.NavyDeep
import com.example.ui.theme.OverdueRed
import com.example.ui.theme.PurpleGlow
import com.example.ui.viewmodel.MainUiState

private enum class AuthMode { LOGIN, REGISTER }

/**
 * Premium account gate. It is shown once after onboarding when no account is
 * signed in, and can always be reopened from Settings → Account. Local-only
 * mode remains a first-class option, so nobody is locked out of their ledger.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuthScreen(
    state: MainUiState,
    onLogin: (String, String, Boolean) -> Unit,
    onRegister: (String, String, String, Boolean) -> Unit,
    onGoogleSignIn: (Boolean) -> Unit,
    onRequestPasswordReset: (String, (ForgotPasswordResult?) -> Unit) -> Unit,
    onResetPassword: (String, String, String, (Boolean) -> Unit) -> Unit,
    onContinueOffline: () -> Unit
) {
    var mode by remember { mutableStateOf(AuthMode.LOGIN) }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var includeLocalData by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }
    var showForgotDialog by remember { mutableStateOf(false) }

    val busy = state.isBusy
    val hasLocalData = state.persons.isNotEmpty() ||
        state.credits.isNotEmpty() ||
        state.payments.isNotEmpty()
    val canUseGoogle = GoogleSignInHelper.isConfigured
    val online = state.account.isOnline

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        NavyDeep,
                        NavyCard,
                        MaterialTheme.colorScheme.background
                    )
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .background(
                        Brush.linearGradient(listOf(PurpleGlow, GoldAccent)),
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.AccountCircle,
                    contentDescription = null,
                    tint = NavyDeep,
                    modifier = Modifier.size(42.dp)
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                "CREDIT LOGGER",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                "Your ledger, protected and in sync.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(18.dp))
            if (!online) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            MaterialTheme.colorScheme.errorContainer,
                            RoundedCornerShape(12.dp)
                        )
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.CloudOff, contentDescription = null, tint = OverdueRed)
                    Text(
                        "You are offline. Sign in when a connection is available, or keep using local-only mode.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Spacer(Modifier.height(12.dp))
            }

            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AuthTab(
                            label = "Sign in",
                            selected = mode == AuthMode.LOGIN,
                            onClick = {
                                mode = AuthMode.LOGIN
                                localError = null
                            },
                            modifier = Modifier.weight(1f)
                        )
                        AuthTab(
                            label = "Create account",
                            selected = mode == AuthMode.REGISTER,
                            onClick = {
                                mode = AuthMode.REGISTER
                                localError = null
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (mode == AuthMode.REGISTER) {
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text("Full name") },
                            leadingIcon = {
                                Icon(Icons.Default.Person, contentDescription = null)
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it.trim() },
                        label = { Text("Email") },
                        leadingIcon = {
                            Icon(Icons.Default.Email, contentDescription = null)
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Email,
                            imeAction = ImeAction.Next
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Password") },
                        leadingIcon = {
                            Icon(Icons.Default.Lock, contentDescription = null)
                        },
                        trailingIcon = {
                            IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                Icon(
                                    if (passwordVisible) Icons.Default.VisibilityOff
                                    else Icons.Default.Visibility,
                                    contentDescription = if (passwordVisible) {
                                        "Hide password"
                                    } else {
                                        "Show password"
                                    }
                                )
                            }
                        },
                        visualTransformation = if (passwordVisible) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = if (mode == AuthMode.REGISTER) {
                                ImeAction.Next
                            } else {
                                ImeAction.Done
                            }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (mode == AuthMode.REGISTER) {
                        OutlinedTextField(
                            value = confirmPassword,
                            onValueChange = { confirmPassword = it },
                            label = { Text("Confirm password") },
                            leadingIcon = {
                                Icon(Icons.Default.Lock, contentDescription = null)
                            },
                            visualTransformation = if (passwordVisible) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Done
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            "Use at least 8 characters with a letter and a number.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (hasLocalData) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Checkbox(
                                checked = includeLocalData,
                                onCheckedChange = { includeLocalData = it }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "Link this device's local ledger",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Text(
                                    "${state.persons.size} profiles • ${state.credits.size} credits • " +
                                        "${state.payments.size} payments",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Text(
                            "The local copy stays on this device as a backup, even after linking.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (localError != null) {
                        Text(
                            localError!!,
                            color = OverdueRed,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }

                    Button(
                        onClick = {
                            localError = when {
                                email.isBlank() -> "Enter your email address"
                                !email.contains("@") -> "Enter a valid email address"
                                password.length < 8 -> "Password must be at least 8 characters"
                                mode == AuthMode.REGISTER && name.isBlank() -> "Enter your name"
                                mode == AuthMode.REGISTER && password != confirmPassword ->
                                    "Passwords do not match"
                                else -> null
                            }
                            if (localError == null) {
                                if (mode == AuthMode.LOGIN) {
                                    onLogin(email, password, includeLocalData)
                                } else {
                                    onRegister(name, email, password, includeLocalData)
                                }
                            }
                        },
                        enabled = !busy && online,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(Modifier.size(10.dp))
                        }
                        Text(if (mode == AuthMode.LOGIN) "Sign in securely" else "Create my account")
                    }

                    if (mode == AuthMode.LOGIN) {
                        TextButton(
                            onClick = { showForgotDialog = true },
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        ) {
                            Text("Forgot password?")
                        }
                    }

                    if (canUseGoogle) {
                        HorizontalDivider()
                        OutlinedButton(
                            onClick = { onGoogleSignIn(includeLocalData) },
                            enabled = !busy && online,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Continue with Google")
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            TextButton(onClick = onContinueOffline, enabled = !busy) {
                Text(
                    if (state.account.guestMode) "Back to local ledger" else "Continue without an account",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                "Local-only mode stores everything on this device. Sign in to back up and " +
                    "sync through an encrypted account service. Database credentials are " +
                    "never present in the app.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 8.dp)
            )
        }
    }

    if (showForgotDialog) {
        ForgotPasswordDialog(
            initialEmail = email,
            onDismiss = { showForgotDialog = false },
            onRequestReset = onRequestPasswordReset,
            onResetPassword = onResetPassword
        )
    }
}

@Composable
private fun AuthTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        colors = if (selected) {
            androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            )
        } else {
            androidx.compose.material3.ButtonDefaults.outlinedButtonColors()
        }
    ) {
        Text(label, maxLines = 1)
    }
}

@Composable
private fun ForgotPasswordDialog(
    initialEmail: String,
    onDismiss: () -> Unit,
    onRequestReset: (String, (ForgotPasswordResult?) -> Unit) -> Unit,
    onResetPassword: (String, String, String, (Boolean) -> Unit) -> Unit
) {
    var email by remember { mutableStateOf(initialEmail) }
    var code by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var stage by remember { mutableStateOf(1) }
    var message by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }

    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Reset password") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (stage == 1) {
                    Text(
                        "Enter the email on your account. If it exists, a 6-digit reset code " +
                            "will be sent.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it.trim() },
                        label = { Text("Email") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email)
                    )
                } else {
                    Text(
                        message ?: "Enter the code from your email and choose a new password.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = code,
                        onValueChange = { code = it.trim().take(6) },
                        label = { Text("Reset code") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                    OutlinedTextField(
                        value = newPassword,
                        onValueChange = { newPassword = it },
                        label = { Text("New password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                    )
                    OutlinedTextField(
                        value = confirmPassword,
                        onValueChange = { confirmPassword = it },
                        label = { Text("Confirm new password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                    )
                }
                if (error != null) {
                    Text(error!!, color = OverdueRed, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !working,
                onClick = {
                    error = null
                    if (stage == 1) {
                        if (email.isBlank() || !email.contains("@")) {
                            error = "Enter a valid email address"
                            return@Button
                        }
                        working = true
                        onRequestReset(email) { result ->
                            working = false
                            if (result == null) {
                                error = "Could not request a reset code. Try again."
                            } else {
                                message = if (result.devCode != null) {
                                    "Development code: ${result.devCode}. Enter it below."
                                } else {
                                    result.message
                                }
                                stage = 2
                            }
                        }
                    } else {
                        when {
                            code.length < 4 -> error = "Enter the reset code"
                            newPassword.length < 8 ->
                                error = "Password must be at least 8 characters"
                            newPassword != confirmPassword -> error = "Passwords do not match"
                            else -> {
                                working = true
                                onResetPassword(email, code, newPassword) { ok ->
                                    working = false
                                    if (ok) onDismiss() else {
                                        error = "The reset code is invalid or expired."
                                    }
                                }
                            }
                        }
                    }
                }
            ) {
                if (working) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.size(8.dp))
                }
                Text(if (stage == 1) "Send code" else "Reset password")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun AccountLoadingScreen() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = PurpleGlow)
            Spacer(Modifier.height(12.dp))
            Text(
                "Opening your secure ledger…",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
